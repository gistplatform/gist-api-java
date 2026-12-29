package com.getgist.api;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.anyRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.anyUrl;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.patch;
import static com.github.tomakehurst.wiremock.client.WireMock.patchRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.urlMatching;
import static com.github.tomakehurst.wiremock.stubbing.Scenario.STARTED;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.verification.LoggedRequest;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import java.util.regex.Pattern;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.function.Executable;

/** Ideas reads, writes and caller-approved status changes, cases RES-363 through RES-374. */
@ExtendWith(ExecutedCaseTracker.class)
class IdeasTest {
  private static final String IDEA =
      "{\"id\":42,\"title\":\"Export reports as CSV\","
          + "\"description\":\"Download the filtered report.\",\"status\":\"open\","
          + "\"created_at\":\"2026-12-01T09:00:00.000Z\","
          + "\"updated_at\":\"2026-12-01T09:00:00.000Z\"}";
  private static final String PREVIEW =
      "{\"topic_id\":42,\"idea\":\"open\",\"next_idea\":\"in_progress\","
          + "\"post\":\"planned\",\"next_post\":\"planned\",\"state\":\"published\","
          + "\"live_title\":\"Export reports as CSV\",\"can_update_both\":true,"
          + "\"notification\":\"none\",\"review\":\"review-token-42\","
          + "\"stops_release\":false,\"shared_release\":false}";
  private static final String READ_ONLY = "sk-gist-read-only";
  private static final String INVALID_RECORD =
      "{\"errors\":[{\"code\":\"invalid_record\","
          + "\"message\":\"Invalid Feedback parameters\"}]}";
  private static final String CONFLICT =
      "{\"errors\":[{\"code\":\"not_valid\",\"field\":\"post\",\"value\":null,"
          + "\"message\":\"Feedback changed or already exists\"}]}";
  private static WireMockServer server;

  @BeforeAll
  static void startServer() {
    server = TestSupport.startServer();
  }

  @AfterAll
  static void stopServer() {
    if (server != null) {
      server.stop();
    }
  }

  @BeforeEach
  void reset() {
    server.resetAll();
  }

  private static GistClient client(String token, int maxRetries, TestSupport.RecordingPause pause) {
    return GistClient.builder()
        .accessToken(token)
        .baseUrl(server.baseUrl())
        .openTimeout(Duration.ofSeconds(2))
        .readTimeout(Duration.ofSeconds(2))
        .maxRetries(maxRetries)
        .hooks(TestSupport.hooks(pause))
        .build();
  }

  private static GistClient client() {
    return client(TestSupport.TOKEN, 0, new TestSupport.RecordingPause());
  }

  private static JsonNode await(CompletableFuture<JsonNode> future) throws Exception {
    return future.get(5, TimeUnit.SECONDS);
  }

  private static Page awaitPage(CompletableFuture<Page> future) throws Exception {
    return future.get(5, TimeUnit.SECONDS);
  }

  private static Page nextPage(Page page, boolean async) throws Exception {
    return async ? page.nextPageAsync().get(5, TimeUnit.SECONDS) : page.nextPage();
  }

  private static Throwable asyncFailure(CompletableFuture<?> future) throws Exception {
    try {
      future.get(5, TimeUnit.SECONDS);
      throw new AssertionError("Expected async failure");
    } catch (ExecutionException e) {
      return e.getCause();
    }
  }

  private static Throwable callFailure(
      boolean async, Executable syncCall, Supplier<? extends CompletableFuture<?>> asyncCall)
      throws Exception {
    if (!async) {
      return assertThrows(Error.class, syncCall);
    }
    return asyncFailure(asyncCall.get());
  }

  private static void assertLocalFailure(
      boolean async,
      Executable syncCall,
      Supplier<? extends CompletableFuture<?>> asyncCall,
      String message) throws Exception {
    if (!async) {
      IllegalArgumentException error = assertThrows(IllegalArgumentException.class, syncCall);
      assertEquals(message, error.getMessage());
    } else {
      Throwable failure = asyncFailure(asyncCall.get());
      IllegalArgumentException error =
          assertInstanceOf(IllegalArgumentException.class, failure);
      assertEquals(message, error.getMessage());
    }
  }

  private static void assertJson(String expected, JsonNode actual) throws Exception {
    assertEquals(Json.parse(expected), actual);
  }

  private static void assertNoQuery(String path) {
    server.verify(0, anyRequestedFor(urlMatching(Pattern.quote(path) + "\\?.*")));
  }

  private static void assertGetRequests(String path, int expectedCount) {
    List<LoggedRequest> requests = server.findAll(getRequestedFor(urlEqualTo(path)));
    assertEquals(expectedCount, requests.size());
    for (LoggedRequest request : requests) {
      assertEquals("Bearer tok", request.getHeader("Authorization"));
      assertEquals("application/json", request.getHeader("Accept"));
      assertFalse(request.containsHeader("Content-Type"));
    }
  }

  private static void assertNoPostsRequests() {
    server.verify(0, anyRequestedFor(urlMatching("/posts.*")));
  }

  private static void assertPlainConflict(Throwable failure) throws Exception {
    assertEquals(ApiError.class, failure.getClass());
    ApiError error = (ApiError) failure;
    assertEquals(Integer.valueOf(409), error.getStatus());
    assertEquals("not_valid", error.getCode());
    assertEquals("Feedback changed or already exists", error.getMessage());
    assertEquals(1, error.getErrors().size());
    assertEquals("post", error.getErrors().get(0).get("field").asText());
    assertTrue(error.getErrors().get(0).get("value").isNull());
    assertEquals(CONFLICT, error.getBody());
  }

  @Test
  @Tag("RES-363")
  void listRequestsFiltersAndReturnsIdeasPage() throws Exception {
    String path = "/ideas?q=export+report&status=open&page=2&per_page=20";
    String url = "https://api.getgist.com" + path;
    server.stubFor(get(urlEqualTo(path))
        .willReturn(aResponse().withStatus(200).withBody(
            "{\"ideas\":[" + IDEA + "],\"total_count\":1,"
                + "\"pages\":{\"first\":\"" + url + "\",\"last\":\"" + url + "\"}}")));
    Map<String, Object> query = TestSupport.map(
        "q", "export report", "status", "open", "page", 2, "per_page", 20);
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        Page page = async
            ? awaitPage(client.ideas().listAsync(query))
            : client.ideas().list(query);
        assertInstanceOf(Page.class, page);
        assertEquals(1, page.size());
        assertFalse(page.isEmpty());
        assertJson(IDEA, page.get(0));
        assertEquals(url, page.pages().get("first").asText());
        assertEquals(url, page.pages().get("last").asText());
        assertEquals(2, page.pages().size());
        assertFalse(page.hasNextPage());
        assertNull(nextPage(page, async));
      }
    }
    List<LoggedRequest> requests = server.findAll(getRequestedFor(urlEqualTo(path)));
    assertEquals(2, requests.size());
    for (LoggedRequest request : requests) {
      assertEquals("Bearer tok", request.getHeader("Authorization"));
      assertEquals("application/json", request.getHeader("Accept"));
      assertFalse(request.containsHeader("Content-Type"));
    }
    assertNoPostsRequests();
  }

  @Test
  @Tag("RES-364")
  void listRetainsFiltersAcrossPagesAndStopsAtBlankIdeasPage() throws Exception {
    String firstPath = "/ideas?q=export+report&status=open&page=1&per_page=1";
    String nextPath = "/ideas?q=export+report&status=open&page=2&per_page=1";
    String nextUrl = "https://api.getgist.com" + nextPath;
    server.stubFor(get(urlEqualTo(firstPath))
        .willReturn(aResponse().withStatus(200).withBody(
            "{\"ideas\":[" + IDEA + "],\"total_count\":1,"
                + "\"pages\":{\"first\":\"https://api.getgist.com" + firstPath
                + "\",\"next\":\"" + nextUrl + "\"}}")));
    server.stubFor(get(urlEqualTo(nextPath))
        .willReturn(aResponse().withStatus(200).withBody(
            "{\"ideas\":[],\"total_count\":1,\"pages\":{}}")));
    Map<String, Object> query = TestSupport.map(
        "q", "export report", "status", "open", "page", 1, "per_page", 1);
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        int nextRequestsBefore = server.findAll(getRequestedFor(urlEqualTo(nextPath))).size();
        Page first = async
            ? awaitPage(client.ideas().listAsync(query))
            : client.ideas().list(query);
        assertEquals(1, first.size());
        assertJson(IDEA, first.get(0));
        assertEquals(nextUrl, first.pages().get("next").asText());
        assertTrue(first.hasNextPage());
        assertEquals(
            nextRequestsBefore, server.findAll(getRequestedFor(urlEqualTo(nextPath))).size());

        Page blank = nextPage(first, async);
        assertNotNull(blank);
        assertTrue(blank.isEmpty());
        assertEquals(0, blank.size());
        assertTrue(blank.records().isEmpty());
        assertTrue(blank.pages().isEmpty());
        assertFalse(blank.hasNextPage());
        assertNull(nextPage(blank, async));
      }
    }
    assertGetRequests(firstPath, 2);
    assertGetRequests(nextPath, 2);
    assertNoPostsRequests();
  }

  @Test
  void listWithoutFiltersOmitsQuestionMarkAndHandlesEmptyResponse() throws Exception {
    server.stubFor(get(urlEqualTo("/ideas"))
        .willReturn(aResponse().withStatus(200).withBody("{\"ideas\":[]}")));
    Map<String, Object> omittedQuery = new LinkedHashMap<>();
    omittedQuery.put("status", null);
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        Page first = async
            ? awaitPage(client.ideas().listAsync())
            : client.ideas().list();
        assertTrue(first.isEmpty());
        assertTrue(first.pages().isEmpty());
        assertFalse(first.hasNextPage());
        Page second = async
            ? awaitPage(client.ideas().listAsync(omittedQuery))
            : client.ideas().list(omittedQuery);
        assertTrue(second.isEmpty());
        assertFalse(second.hasNextPage());
      }
    }
    assertGetRequests("/ideas", 4);
    assertNoPostsRequests();
  }

  @Test
  @Tag("RES-365")
  void findFetchesIdeaAndUnwrapsEnvelope() throws Exception {
    server.stubFor(get(urlEqualTo("/ideas/42"))
        .willReturn(aResponse().withStatus(200).withBody(
            "{\"idea\":" + IDEA + ",\"extra\":\"ignored\"}")));
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        JsonNode idea = async
            ? await(client.ideas().findAsync(42))
            : client.ideas().find(42);
        assertJson(IDEA, idea);
        assertEquals(6, idea.size());
        assertNull(idea.get("idea"));
        assertNull(idea.get("extra"));
        assertEquals("open", idea.get("status").asText());
      }
    }
    assertGetRequests("/ideas/42", 2);
    assertNoPostsRequests();
  }

  @Test
  @Tag("RES-366")
  void findKeepsIdeaId42SeparateFromLinkedPostId7() throws Exception {
    String missing = "{\"errors\":[{\"code\":\"not_found\",\"field\":\"id\","
        + "\"value\":\"7\",\"message\":\"Couldn't find Idea\"}]}";
    server.stubFor(get(urlEqualTo("/ideas/42"))
        .willReturn(aResponse().withStatus(200).withBody("{\"idea\":" + IDEA + "}")));
    server.stubFor(get(urlEqualTo("/ideas/7"))
        .willReturn(aResponse().withStatus(404).withBody(missing)));
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        JsonNode found = async
            ? await(client.ideas().findAsync(42))
            : client.ideas().find(42);
        assertJson(IDEA, found);

        Throwable failure = callFailure(
            async,
            () -> client.ideas().find(7),
            () -> client.ideas().findAsync(7));
        NotFoundError error = assertInstanceOf(NotFoundError.class, failure);
        assertEquals(Integer.valueOf(404), error.getStatus());
        assertEquals("not_found", error.getCode());
        assertEquals("Couldn't find Idea", error.getMessage());
        assertEquals(1, error.getErrors().size());
        assertEquals("id", error.getErrors().get(0).get("field").asText());
        assertEquals("7", error.getErrors().get(0).get("value").asText());
        assertEquals(missing, error.getBody());
      }
    }
    assertGetRequests("/ideas/42", 2);
    assertGetRequests("/ideas/7", 2);
    assertNoPostsRequests();
  }

  @Test
  @Tag("RES-367")
  void createPostsFlatIdeaAttributesAndUnwrapsIdeaEnvelope() throws Exception {
    String payload =
        "{\"title\":\"Export reports as CSV\","
            + "\"description\":\"Download the filtered report.\"}";
    server.stubFor(post(urlEqualTo("/ideas"))
        .withRequestBody(equalTo(payload))
        .willReturn(aResponse().withStatus(200).withBody("{\"idea\":" + IDEA + "}")));
    Map<String, Object> attrs = TestSupport.map(
        "title", "Export reports as CSV",
        "description", "Download the filtered report.");
    Map<String, Object> snapshot = new LinkedHashMap<>(attrs);
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        JsonNode idea = async
            ? await(client.ideas().createAsync(attrs))
            : client.ideas().create(attrs);
        assertJson(IDEA, idea);
        assertNull(idea.get("idea"));
        assertEquals(42, idea.get("id").asInt());
      }
    }
    assertEquals(snapshot, attrs);
    server.verify(2, postRequestedFor(urlEqualTo("/ideas"))
        .withRequestBody(equalTo(payload))
        .withHeader("Content-Type", equalTo("application/json"))
        .withHeader("Authorization", equalTo("Bearer tok")));
    assertNoQuery("/ideas");
    assertNoPostsRequests();
  }

  @Test
  @Tag("RES-368")
  void createSurfacesHiddenWorkspace404() throws Exception {
    String payload = "{\"title\":\"Roadmap\"}";
    String hidden = "{\"errors\":[{\"code\":\"not_found\",\"field\":null,"
        + "\"value\":null,\"message\":\"Couldn't find Idea\"}]}";
    server.stubFor(post(urlEqualTo("/ideas"))
        .withRequestBody(equalTo(payload))
        .willReturn(aResponse().withStatus(404).withBody(hidden)));
    Map<String, Object> attrs = TestSupport.map("title", "Roadmap");
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        Throwable failure = callFailure(
            async,
            () -> client.ideas().create(attrs),
            () -> client.ideas().createAsync(attrs));
        NotFoundError error = assertInstanceOf(NotFoundError.class, failure);
        assertEquals(Integer.valueOf(404), error.getStatus());
        assertEquals("not_found", error.getCode());
        assertEquals("Couldn't find Idea", error.getMessage());
        assertEquals(hidden, error.getBody());
        assertTrue(error.getErrors().get(0).get("field").isNull());
        assertTrue(error.getErrors().get(0).get("value").isNull());
      }
    }
    server.verify(2, postRequestedFor(urlEqualTo("/ideas"))
        .withRequestBody(equalTo(payload))
        .withHeader("Content-Type", equalTo("application/json")));
    server.verify(2, anyRequestedFor(anyUrl()));
    assertNoQuery("/ideas");
  }

  @Test
  @Tag("RES-369")
  void updatePatchesFlatIdeaAttributesAndUnwrapsIdeaEnvelope() throws Exception {
    String payload =
        "{\"title\":\"Export filtered reports as CSV\","
            + "\"description\":\"Download the selected rows.\"}";
    String updated = IDEA
        .replace("Export reports as CSV", "Export filtered reports as CSV")
        .replace("Download the filtered report.", "Download the selected rows.");
    server.stubFor(patch(urlEqualTo("/ideas/42"))
        .withRequestBody(equalTo(payload))
        .willReturn(aResponse().withStatus(200).withBody("{\"idea\":" + updated + "}")));
    Map<String, Object> attrs = TestSupport.map(
        "title", "Export filtered reports as CSV",
        "description", "Download the selected rows.");
    Map<String, Object> snapshot = new LinkedHashMap<>(attrs);
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        JsonNode idea = async
            ? await(client.ideas().updateAsync(42, attrs))
            : client.ideas().update(42, attrs);
        assertJson(updated, idea);
        assertNull(idea.get("idea"));
        assertNull(idea.get("version"));
        assertEquals("Export filtered reports as CSV", idea.get("title").asText());
        assertEquals("Download the selected rows.", idea.get("description").asText());
      }
    }
    assertEquals(snapshot, attrs);
    server.verify(2, patchRequestedFor(urlEqualTo("/ideas/42"))
        .withRequestBody(equalTo(payload))
        .withHeader("Content-Type", equalTo("application/json"))
        .withHeader("Authorization", equalTo("Bearer tok")));
    assertNoQuery("/ideas/42");
    assertNoPostsRequests();
  }

  @Test
  @Tag("RES-370")
  void updateClearsDescriptionWithNullAndPreservesWhenOmitted() throws Exception {
    String nullPayload = "{\"description\":null}";
    String omittedPayload = "{\"title\":\"Export filtered reports as CSV\"}";
    String withoutDescription = IDEA.replace(
        "\"description\":\"Download the filtered report.\"", "\"description\":null");
    String renamed = IDEA.replace(
        "Export reports as CSV", "Export filtered reports as CSV");
    server.stubFor(patch(urlEqualTo("/ideas/42"))
        .withRequestBody(equalTo(nullPayload))
        .willReturn(aResponse().withStatus(200).withBody(
            "{\"idea\":" + withoutDescription + "}")));
    server.stubFor(patch(urlEqualTo("/ideas/42"))
        .withRequestBody(equalTo(omittedPayload))
        .willReturn(aResponse().withStatus(200).withBody("{\"idea\":" + renamed + "}")));
    Map<String, Object> nullAttrs = new LinkedHashMap<>();
    nullAttrs.put("description", null);
    Map<String, Object> omittedAttrs = TestSupport.map(
        "title", "Export filtered reports as CSV");
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        JsonNode cleared = async
            ? await(client.ideas().updateAsync(42, nullAttrs))
            : client.ideas().update(42, nullAttrs);
        assertTrue(cleared.get("description").isNull());
        assertNull(cleared.get("version"));
        assertTrue(nullAttrs.containsKey("description"));
        assertNull(nullAttrs.get("description"));
        assertEquals(1, nullAttrs.size());

        JsonNode preserved = async
            ? await(client.ideas().updateAsync(42, omittedAttrs))
            : client.ideas().update(42, omittedAttrs);
        assertEquals(
            "Download the filtered report.", preserved.get("description").asText());
        assertNull(preserved.get("version"));
        assertEquals(1, omittedAttrs.size());
        assertFalse(omittedAttrs.containsKey("description"));
      }
    }
    server.verify(2, patchRequestedFor(urlEqualTo("/ideas/42"))
        .withRequestBody(equalTo(nullPayload))
        .withHeader("Content-Type", equalTo("application/json")));
    server.verify(2, patchRequestedFor(urlEqualTo("/ideas/42"))
        .withRequestBody(equalTo(omittedPayload))
        .withHeader("Content-Type", equalTo("application/json")));
    server.verify(4, patchRequestedFor(urlEqualTo("/ideas/42")));
    assertNoPostsRequests();
  }

  @Test
  @Tag("RES-371")
  void statusPreviewPostsStatusAndUnwrapsReviewPreview() throws Exception {
    String path = "/ideas/42/status_preview";
    String payload = "{\"status\":\"in_progress\"}";
    server.stubFor(post(urlEqualTo(path))
        .withRequestBody(equalTo(payload))
        .willReturn(aResponse().withStatus(200).withBody("{\"preview\":" + PREVIEW + "}")));
    Map<String, Object> attrs = TestSupport.map("status", "in_progress");
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        JsonNode preview = async
            ? await(client.ideas().statusPreviewAsync(42, attrs))
            : client.ideas().statusPreview(42, attrs);
        assertJson(PREVIEW, preview);
        assertEquals("review-token-42", preview.get("review").asText());
        assertEquals("in_progress", preview.get("next_idea").asText());
        assertEquals(42, preview.get("topic_id").asInt());
        assertNull(preview.get("preview"));
        assertNull(preview.get("version"));
        assertNull(preview.get("review_token"));
      }
    }
    server.verify(2, postRequestedFor(urlEqualTo(path))
        .withRequestBody(equalTo(payload))
        .withHeader("Content-Type", equalTo("application/json"))
        .withHeader("Authorization", equalTo("Bearer tok")));
    server.verify(0, postRequestedFor(urlEqualTo("/ideas/42/change_status")));
    server.verify(2, anyRequestedFor(anyUrl()));
    assertNoQuery(path);
  }

  @Test
  @Tag("RES-372")
  void statusPreviewPreservesExplicitFalseUpdateBothWithoutWriting() throws Exception {
    String path = "/ideas/42/status_preview";
    String payload = "{\"status\":\"in_progress\",\"update_both\":false}";
    server.stubFor(post(urlEqualTo(path))
        .withRequestBody(equalTo(payload))
        .willReturn(aResponse().withStatus(200).withBody("{\"preview\":" + PREVIEW + "}")));
    Map<String, Object> attrs = TestSupport.map(
        "status", "in_progress", "update_both", false);
    Map<String, Object> snapshot = new LinkedHashMap<>(attrs);
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        JsonNode preview = async
            ? await(client.ideas().statusPreviewAsync(42, attrs))
            : client.ideas().statusPreview(42, attrs);
        assertJson(PREVIEW, preview);
        assertEquals("review-token-42", preview.get("review").asText());
        assertTrue(preview.get("can_update_both").asBoolean());
        assertNull(preview.get("version"));
        assertEquals(snapshot, attrs);
        assertFalse((Boolean) attrs.get("update_both"));
      }
    }
    List<LoggedRequest> requests = server.findAll(postRequestedFor(urlEqualTo(path)));
    assertEquals(2, requests.size());
    for (LoggedRequest request : requests) {
      assertEquals(payload, request.getBodyAsString());
      assertEquals("application/json", request.getHeader("Content-Type"));
      assertEquals("Bearer tok", request.getHeader("Authorization"));
      JsonNode body = Json.parse(request.getBodyAsString());
      assertEquals(2, body.size());
      assertEquals("in_progress", body.get("status").asText());
      assertFalse(body.get("update_both").asBoolean());
      assertFalse(body.has("review"));
      assertFalse(body.has("version"));
      assertFalse(body.has("post"));
    }
    server.verify(0, postRequestedFor(urlEqualTo("/ideas/42/change_status")));
    server.verify(2, anyRequestedFor(anyUrl()));
    assertNoPostsRequests();
    assertNoQuery(path);
  }

  @Test
  @Tag("RES-373")
  void changeStatusAppliesCallerApprovedReviewAndUnwrapsIdea() throws Exception {
    String path = "/ideas/42/change_status";
    String payload =
        "{\"status\":\"in_progress\",\"review\":\"review-token-42\"}";
    String updated = IDEA
        .replace("\"status\":\"open\"", "\"status\":\"in_progress\"")
        .replace(
            "\"updated_at\":\"2026-12-01T09:00:00.000Z\"",
            "\"updated_at\":\"2026-12-29T12:00:00.000Z\"");
    server.stubFor(post(urlEqualTo(path))
        .withRequestBody(equalTo(payload))
        .willReturn(aResponse().withStatus(200).withBody(
            "{\"idea\":" + updated + ",\"extra\":\"ignored\"}")));
    Map<String, Object> attrs = TestSupport.map(
        "status", "in_progress", "review", "review-token-42");
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        JsonNode idea = async
            ? await(client.ideas().changeStatusAsync(42, attrs))
            : client.ideas().changeStatus(42, attrs);
        assertJson(updated, idea);
        assertEquals("in_progress", idea.get("status").asText());
        assertEquals("2026-12-29T12:00:00.000Z", idea.get("updated_at").asText());
        assertNull(idea.get("idea"));
        assertNull(idea.get("extra"));
        assertNull(idea.get("version"));
      }
    }
    server.verify(2, postRequestedFor(urlEqualTo(path))
        .withRequestBody(equalTo(payload))
        .withHeader("Content-Type", equalTo("application/json"))
        .withHeader("Authorization", equalTo("Bearer tok")));
    server.verify(0, postRequestedFor(urlEqualTo("/ideas/42/status_preview")));
    server.verify(0, getRequestedFor(urlMatching("/ideas/42.*")));
    server.verify(2, anyRequestedFor(anyUrl()));
    assertNoQuery(path);
  }

  @Test
  @Tag("RES-374")
  void changeStatusRejectsStaleReviewWith409AndNeverRefreshesOrResubmits() throws Exception {
    String path = "/ideas/42/change_status";
    String payload =
        "{\"status\":\"in_progress\",\"review\":\"stale-review-token\"}";
    server.stubFor(post(urlEqualTo(path))
        .withRequestBody(equalTo(payload))
        .willReturn(aResponse().withStatus(409).withBody(CONFLICT)));
    Map<String, Object> attrs = TestSupport.map(
        "status", "in_progress", "review", "stale-review-token");
    TestSupport.RecordingPause pause = new TestSupport.RecordingPause();
    try (GistClient client = client(TestSupport.TOKEN, 2, pause)) {
      for (boolean async : new boolean[] {false, true}) {
        Throwable failure = callFailure(
            async,
            () -> client.ideas().changeStatus(42, attrs),
            () -> client.ideas().changeStatusAsync(42, attrs));
        assertPlainConflict(failure);
      }
    }
    assertTrue(pause.delays.isEmpty());
    server.verify(2, postRequestedFor(urlEqualTo(path))
        .withRequestBody(equalTo(payload))
        .withHeader("Content-Type", equalTo("application/json")));
    server.verify(0, postRequestedFor(urlEqualTo("/ideas/42/status_preview")));
    server.verify(0, getRequestedFor(urlMatching("/ideas/42.*")));
    server.verify(2, anyRequestedFor(anyUrl()));
    assertNoQuery(path);
  }

  @Test
  void exposesStableIdeasResourceWithoutLeakingCredentials() {
    try (GistClient client = GistClient.builder()
        .accessToken("secret-token-value")
        .build()) {
      Ideas ideas = client.ideas();
      assertInstanceOf(Ideas.class, ideas);
      assertSame(ideas, client.ideas());
      assertFalse(client.toString().contains("secret-token-value"));
      assertFalse(ideas.toString().contains("secret-token-value"));
    }
    server.verify(0, anyRequestedFor(anyUrl()));
  }

  @Test
  void rejectsInvalidIdeaIdsBeforeIoForBothModes() throws Exception {
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        for (Object invalid : new Object[] {null, "", " "}) {
          String message = "id is required";
          assertLocalFailure(
              async,
              () -> client.ideas().find(invalid),
              () -> client.ideas().findAsync(invalid),
              message);
          assertLocalFailure(
              async,
              () -> client.ideas().update(invalid, TestSupport.map("title", "Changed")),
              () -> client.ideas().updateAsync(invalid, TestSupport.map("title", "Changed")),
              message);
          assertLocalFailure(
              async,
              () -> client.ideas().statusPreview(
                  invalid, TestSupport.map("status", "planned")),
              () -> client.ideas().statusPreviewAsync(
                  invalid, TestSupport.map("status", "planned")),
              message);
          assertLocalFailure(
              async,
              () -> client.ideas().changeStatus(
                  invalid, TestSupport.map("status", "planned", "review", "review")),
              () -> client.ideas().changeStatusAsync(
                  invalid, TestSupport.map("status", "planned", "review", "review")),
              message);
        }
        for (String invalid : new String[] {".", ".."}) {
          String message = "id is invalid";
          assertLocalFailure(
              async,
              () -> client.ideas().find(invalid),
              () -> client.ideas().findAsync(invalid),
              message);
          assertLocalFailure(
              async,
              () -> client.ideas().update(invalid, TestSupport.map("title", "Changed")),
              () -> client.ideas().updateAsync(invalid, TestSupport.map("title", "Changed")),
              message);
          assertLocalFailure(
              async,
              () -> client.ideas().statusPreview(
                  invalid, TestSupport.map("status", "planned")),
              () -> client.ideas().statusPreviewAsync(
                  invalid, TestSupport.map("status", "planned")),
              message);
          assertLocalFailure(
              async,
              () -> client.ideas().changeStatus(
                  invalid, TestSupport.map("status", "planned", "review", "review")),
              () -> client.ideas().changeStatusAsync(
                  invalid, TestSupport.map("status", "planned", "review", "review")),
              message);
        }
      }
    }
    server.verify(0, anyRequestedFor(anyUrl()));
  }

  @Test
  void encodesIdeaIdsAndAcceptsStringAndIntegerIds() throws Exception {
    server.stubFor(get(urlEqualTo("/ideas/a%2Fb%2Ec"))
        .willReturn(aResponse().withStatus(200).withBody(
            "{\"idea\":{\"id\":\"a/b.c\"}}")));
    server.stubFor(get(urlEqualTo("/ideas/7"))
        .willReturn(aResponse().withStatus(200).withBody("{\"idea\":{\"id\":7}}")));
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        JsonNode encoded = async
            ? await(client.ideas().findAsync("a/b.c"))
            : client.ideas().find("a/b.c");
        assertEquals("a/b.c", encoded.get("id").asText());
        JsonNode numeric = async
            ? await(client.ideas().findAsync(7))
            : client.ideas().find(7);
        assertEquals(7, numeric.get("id").asInt());
      }
    }
    assertGetRequests("/ideas/a%2Fb%2Ec", 2);
    assertGetRequests("/ideas/7", 2);
    assertNoPostsRequests();
  }

  @Test
  void mapsAuthenticationHiddenWorkspaceScopeAndValidationErrors() throws Exception {
    String authPath = "/ideas?q=private";
    String hiddenPath = "/ideas?q=hidden";
    String invalidStatusPath = "/ideas?status=unknown";
    String permission = "{\"errors\":[{\"code\":\"action_forbidden\","
        + "\"message\":\"Feedback access denied\"}]}";
    String readOnly =
        "{\"errors\":[{\"code\":\"action_forbidden\","
            + "\"message\":\"This API key is read only\"}]}";
    String auth =
        "{\"errors\":[{\"code\":\"authentication_failed\","
            + "\"message\":\"Access token is missing in the request\"}]}";
    String hidden =
        "{\"errors\":[{\"code\":\"not_found\",\"field\":null,\"value\":null,"
            + "\"message\":\"Couldn't find Idea\"}]}";
    String hiddenPost =
        "{\"errors\":[{\"code\":\"not_found\",\"field\":null,\"value\":null,"
            + "\"message\":\"Couldn't find Post\"}]}";
    server.stubFor(get(urlEqualTo(authPath))
        .willReturn(aResponse().withStatus(401).withBody(auth)));
    server.stubFor(get(urlEqualTo(hiddenPath))
        .willReturn(aResponse().withStatus(404).withBody(hidden)));
    server.stubFor(get(urlEqualTo(invalidStatusPath))
        .willReturn(aResponse().withStatus(422).withBody(INVALID_RECORD)));
    server.stubFor(post(urlEqualTo("/ideas"))
        .withRequestBody(equalTo("{\"title\":\"\"}"))
        .willReturn(aResponse().withStatus(422).withBody(INVALID_RECORD)));
    server.stubFor(post(urlEqualTo("/ideas"))
        .withRequestBody(equalTo("{\"title\":\"Denied\"}"))
        .willReturn(aResponse().withStatus(403).withBody(permission)));
    server.stubFor(patch(urlEqualTo("/ideas/42"))
        .withRequestBody(equalTo("{\"title\":\"Denied\"}"))
        .willReturn(aResponse().withStatus(403).withBody(permission)));
    server.stubFor(patch(urlEqualTo("/ideas/42"))
        .withRequestBody(equalTo("{\"title\":\"Changed\",\"status\":\"shipped\"}"))
        .willReturn(aResponse().withStatus(422).withBody(INVALID_RECORD)));
    server.stubFor(post(urlEqualTo("/ideas/42/status_preview"))
        .withRequestBody(equalTo("{\"status\":\"planned\"}"))
        .willReturn(aResponse().withStatus(403).withBody(permission)));
    server.stubFor(post(urlEqualTo("/ideas/42/status_preview"))
        .withRequestBody(equalTo("{\"status\":\"planned\",\"update_both\":true}"))
        .willReturn(aResponse().withStatus(409).withBody(CONFLICT)));
    server.stubFor(post(urlEqualTo("/ideas/42/change_status"))
        .withRequestBody(equalTo("{\"status\":\"planned\"}"))
        .willReturn(aResponse().withStatus(422).withBody(INVALID_RECORD)));
    server.stubFor(get(urlEqualTo("/ideas/99"))
        .willReturn(aResponse().withStatus(404).withBody(hidden)));
    server.stubFor(post(urlEqualTo("/ideas/43/status_preview"))
        .withRequestBody(equalTo("{\"status\":\"planned\"}"))
        .willReturn(aResponse().withStatus(404).withBody(hiddenPost)));

    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        Map<String, Object> privateQuery = TestSupport.map("q", "private");
        Throwable authFailure = callFailure(
            async,
            () -> client.ideas().list(privateQuery),
            () -> client.ideas().listAsync(privateQuery));
        AuthenticationError authError =
            assertInstanceOf(AuthenticationError.class, authFailure);
        assertEquals(Integer.valueOf(401), authError.getStatus());
        assertEquals("authentication_failed", authError.getCode());
        assertEquals("Access token is missing in the request", authError.getMessage());

        Map<String, Object> hiddenQuery = TestSupport.map("q", "hidden");
        Throwable hiddenFailure = callFailure(
            async,
            () -> client.ideas().list(hiddenQuery),
            () -> client.ideas().listAsync(hiddenQuery));
        NotFoundError hiddenError = assertInstanceOf(NotFoundError.class, hiddenFailure);
        assertEquals(Integer.valueOf(404), hiddenError.getStatus());
        assertEquals("not_found", hiddenError.getCode());
        assertEquals("Couldn't find Idea", hiddenError.getMessage());

        Map<String, Object> blankTitle = TestSupport.map("title", "");
        Throwable validationFailure = callFailure(
            async,
            () -> client.ideas().create(blankTitle),
            () -> client.ideas().createAsync(blankTitle));
        UnprocessableEntityError validationError =
            assertInstanceOf(UnprocessableEntityError.class, validationFailure);
        assertEquals(Integer.valueOf(422), validationError.getStatus());
        assertEquals("invalid_record", validationError.getCode());
        assertEquals("Invalid Feedback parameters", validationError.getMessage());

        Map<String, Object> deniedCreate = TestSupport.map("title", "Denied");
        Throwable createScopeFailure = callFailure(
            async,
            () -> client.ideas().create(deniedCreate),
            () -> client.ideas().createAsync(deniedCreate));
        PermissionError createScope =
            assertInstanceOf(PermissionError.class, createScopeFailure);
        assertEquals(Integer.valueOf(403), createScope.getStatus());
        assertEquals("action_forbidden", createScope.getCode());
        assertEquals("Feedback access denied", createScope.getMessage());

        Throwable updateScopeFailure = callFailure(
            async,
            () -> client.ideas().update(42, deniedCreate),
            () -> client.ideas().updateAsync(42, deniedCreate));
        PermissionError updateScope =
            assertInstanceOf(PermissionError.class, updateScopeFailure);
        assertEquals(Integer.valueOf(403), updateScope.getStatus());
        assertEquals("action_forbidden", updateScope.getCode());
        assertEquals("Feedback access denied", updateScope.getMessage());

        Map<String, Object> unknownStatus = TestSupport.map("status", "unknown");
        Throwable listFilterFailure = callFailure(
            async,
            () -> client.ideas().list(unknownStatus),
            () -> client.ideas().listAsync(unknownStatus));
        UnprocessableEntityError listFilter =
            assertInstanceOf(UnprocessableEntityError.class, listFilterFailure);
        assertEquals(Integer.valueOf(422), listFilter.getStatus());
        assertEquals("invalid_record", listFilter.getCode());
        assertEquals("Invalid Feedback parameters", listFilter.getMessage());

        Map<String, Object> planned = TestSupport.map("status", "planned");
        Throwable previewScopeFailure = callFailure(
            async,
            () -> client.ideas().statusPreview(42, planned),
            () -> client.ideas().statusPreviewAsync(42, planned));
        PermissionError previewScope =
            assertInstanceOf(PermissionError.class, previewScopeFailure);
        assertEquals(Integer.valueOf(403), previewScope.getStatus());
        assertEquals("action_forbidden", previewScope.getCode());
        assertEquals("Feedback access denied", previewScope.getMessage());

        Throwable missingReviewFailure = callFailure(
            async,
            () -> client.ideas().changeStatus(42, planned),
            () -> client.ideas().changeStatusAsync(42, planned));
        UnprocessableEntityError missingReview =
            assertInstanceOf(UnprocessableEntityError.class, missingReviewFailure);
        assertEquals(Integer.valueOf(422), missingReview.getStatus());
        assertEquals("invalid_record", missingReview.getCode());
        assertEquals("Invalid Feedback parameters", missingReview.getMessage());

        Throwable missingIdeaFailure = callFailure(
            async,
            () -> client.ideas().find(99),
            () -> client.ideas().findAsync(99));
        NotFoundError missingIdea = assertInstanceOf(NotFoundError.class, missingIdeaFailure);
        assertEquals(Integer.valueOf(404), missingIdea.getStatus());
        assertEquals("not_found", missingIdea.getCode());
        assertEquals("Couldn't find Idea", missingIdea.getMessage());

        Map<String, Object> conflictPreview = TestSupport.map(
            "status", "planned", "update_both", true);
        Throwable conflictFailure = callFailure(
            async,
            () -> client.ideas().statusPreview(42, conflictPreview),
            () -> client.ideas().statusPreviewAsync(42, conflictPreview));
        assertPlainConflict(conflictFailure);

        Throwable missingPostFailure = callFailure(
            async,
            () -> client.ideas().statusPreview(43, planned),
            () -> client.ideas().statusPreviewAsync(43, planned));
        NotFoundError missingPost = assertInstanceOf(NotFoundError.class, missingPostFailure);
        assertEquals(Integer.valueOf(404), missingPost.getStatus());
        assertEquals("not_found", missingPost.getCode());
        assertEquals("Couldn't find Post", missingPost.getMessage());
        assertEquals(hiddenPost, missingPost.getBody());

        Map<String, Object> statusField = TestSupport.map(
            "title", "Changed", "status", "shipped");
        Throwable updateStatusFailure = callFailure(
            async,
            () -> client.ideas().update(42, statusField),
            () -> client.ideas().updateAsync(42, statusField));
        UnprocessableEntityError updateStatus =
            assertInstanceOf(UnprocessableEntityError.class, updateStatusFailure);
        assertEquals(Integer.valueOf(422), updateStatus.getStatus());
        assertEquals("invalid_record", updateStatus.getCode());
        assertEquals("Invalid Feedback parameters", updateStatus.getMessage());
      }
    }
    server.verify(2, getRequestedFor(urlEqualTo(authPath)));
    server.verify(2, getRequestedFor(urlEqualTo(hiddenPath)));
    server.verify(2, getRequestedFor(urlEqualTo(invalidStatusPath)));
    server.verify(2, postRequestedFor(urlEqualTo("/ideas"))
        .withRequestBody(equalTo("{\"title\":\"\"}")));
    server.verify(2, postRequestedFor(urlEqualTo("/ideas"))
        .withRequestBody(equalTo("{\"title\":\"Denied\"}")));
    server.verify(2, patchRequestedFor(urlEqualTo("/ideas/42"))
        .withRequestBody(equalTo("{\"title\":\"Denied\"}")));
    server.verify(2, patchRequestedFor(urlEqualTo("/ideas/42"))
        .withRequestBody(equalTo("{\"title\":\"Changed\",\"status\":\"shipped\"}")));
    server.verify(2, postRequestedFor(urlEqualTo("/ideas/42/status_preview"))
        .withRequestBody(equalTo("{\"status\":\"planned\"}")));
    server.verify(2, postRequestedFor(urlEqualTo("/ideas/42/status_preview"))
        .withRequestBody(equalTo("{\"status\":\"planned\",\"update_both\":true}")));
    server.verify(2, postRequestedFor(urlEqualTo("/ideas/42/change_status"))
        .withRequestBody(equalTo("{\"status\":\"planned\"}")));
    server.verify(2, getRequestedFor(urlEqualTo("/ideas/99")));
    server.verify(2, postRequestedFor(urlEqualTo("/ideas/43/status_preview"))
        .withRequestBody(equalTo("{\"status\":\"planned\"}")));
    assertNoPostsRequests();
  }

  @Test
  void readOnlyKeyCanListAndFindButCannotWrite() throws Exception {
    String readOnly =
        "{\"errors\":[{\"code\":\"action_forbidden\","
            + "\"message\":\"This API key is read only\"}]}";
    server.stubFor(get(urlEqualTo("/ideas"))
        .willReturn(aResponse().withStatus(200).withBody(
            "{\"ideas\":[" + IDEA + "],\"total_count\":1,\"pages\":{}}")));
    server.stubFor(get(urlEqualTo("/ideas/42"))
        .willReturn(aResponse().withStatus(200).withBody("{\"idea\":" + IDEA + "}")));
    server.stubFor(post(urlEqualTo("/ideas"))
        .withRequestBody(equalTo("{\"title\":\"Denied\"}"))
        .willReturn(aResponse().withStatus(403).withBody(readOnly)));
    server.stubFor(patch(urlEqualTo("/ideas/42"))
        .withRequestBody(equalTo("{\"title\":\"Denied\"}"))
        .willReturn(aResponse().withStatus(403).withBody(readOnly)));
    server.stubFor(post(urlEqualTo("/ideas/42/status_preview"))
        .withRequestBody(equalTo("{\"status\":\"planned\"}"))
        .willReturn(aResponse().withStatus(403).withBody(readOnly)));
    server.stubFor(post(urlEqualTo("/ideas/42/change_status"))
        .withRequestBody(equalTo(
            "{\"status\":\"planned\",\"review\":\"review-token-42\"}"))
        .willReturn(aResponse().withStatus(403).withBody(readOnly)));
    Map<String, Object> denied = TestSupport.map("title", "Denied");
    Map<String, Object> planned = TestSupport.map("status", "planned");
    Map<String, Object> changed = TestSupport.map(
        "status", "planned", "review", "review-token-42");
    try (GistClient client = client(
        READ_ONLY, 0, new TestSupport.RecordingPause())) {
      for (boolean async : new boolean[] {false, true}) {
        Page page = async
            ? awaitPage(client.ideas().listAsync())
            : client.ideas().list();
        assertEquals(1, page.size());
        assertJson(IDEA, page.get(0));
        JsonNode idea = async
            ? await(client.ideas().findAsync(42))
            : client.ideas().find(42);
        assertJson(IDEA, idea);

        Throwable createFailure = callFailure(
            async,
            () -> client.ideas().create(denied),
            () -> client.ideas().createAsync(denied));
        Throwable updateFailure = callFailure(
            async,
            () -> client.ideas().update(42, denied),
            () -> client.ideas().updateAsync(42, denied));
        Throwable previewFailure = callFailure(
            async,
            () -> client.ideas().statusPreview(42, planned),
            () -> client.ideas().statusPreviewAsync(42, planned));
        Throwable changeFailure = callFailure(
            async,
            () -> client.ideas().changeStatus(42, changed),
            () -> client.ideas().changeStatusAsync(42, changed));
        for (Throwable failure : new Throwable[] {
            createFailure, updateFailure, previewFailure, changeFailure}) {
          PermissionError error = assertInstanceOf(PermissionError.class, failure);
          assertEquals(Integer.valueOf(403), error.getStatus());
          assertEquals("action_forbidden", error.getCode());
          assertEquals("This API key is read only", error.getMessage());
          assertEquals(readOnly, error.getBody());
        }
      }
    }
    server.verify(2, getRequestedFor(urlEqualTo("/ideas"))
        .withHeader("Authorization", equalTo("Bearer " + READ_ONLY)));
    server.verify(2, getRequestedFor(urlEqualTo("/ideas/42"))
        .withHeader("Authorization", equalTo("Bearer " + READ_ONLY)));
    server.verify(2, postRequestedFor(urlEqualTo("/ideas"))
        .withRequestBody(equalTo("{\"title\":\"Denied\"}"))
        .withHeader("Authorization", equalTo("Bearer " + READ_ONLY)));
    server.verify(2, patchRequestedFor(urlEqualTo("/ideas/42"))
        .withRequestBody(equalTo("{\"title\":\"Denied\"}"))
        .withHeader("Authorization", equalTo("Bearer " + READ_ONLY)));
    server.verify(2, postRequestedFor(urlEqualTo("/ideas/42/status_preview"))
        .withRequestBody(equalTo("{\"status\":\"planned\"}"))
        .withHeader("Authorization", equalTo("Bearer " + READ_ONLY)));
    server.verify(2, postRequestedFor(urlEqualTo("/ideas/42/change_status"))
        .withRequestBody(equalTo(
            "{\"status\":\"planned\",\"review\":\"review-token-42\"}"))
        .withHeader("Authorization", equalTo("Bearer " + READ_ONLY)));
    server.verify(12, anyRequestedFor(anyUrl()));
    assertNoPostsRequests();
  }

  @Test
  void requiresExplicitCallerApprovalBetweenPreviewAndChange() throws Exception {
    String previewPath = "/ideas/42/status_preview";
    String changePath = "/ideas/42/change_status";
    String updatePath = "/ideas/42";
    String plannedPreview = PREVIEW
        .replace("\"next_idea\":\"in_progress\"", "\"next_idea\":\"planned\"");
    String plannedIdea = IDEA.replace("\"status\":\"open\"", "\"status\":\"planned\"");
    server.stubFor(post(urlEqualTo(previewPath))
        .withRequestBody(equalTo("{\"status\":\"planned\"}"))
        .willReturn(aResponse().withStatus(200).withBody(
            "{\"preview\":" + plannedPreview + "}")));
    server.stubFor(post(urlEqualTo(previewPath))
        .withRequestBody(equalTo("{\"status\":\"planned\",\"update_both\":true}"))
        .willReturn(aResponse().withStatus(409).withBody(CONFLICT)));
    server.stubFor(post(urlEqualTo(previewPath))
        .withRequestBody(equalTo("{\"status\":\"planned\",\"update_both\":false}"))
        .willReturn(aResponse().withStatus(200).withBody(
            "{\"preview\":" + plannedPreview + "}")));
    server.stubFor(post(urlEqualTo(changePath))
        .withRequestBody(equalTo("{\"status\":\"planned\"}"))
        .willReturn(aResponse().withStatus(422).withBody(INVALID_RECORD)));
    server.stubFor(post(urlEqualTo(changePath))
        .withRequestBody(equalTo(
            "{\"status\":\"planned\",\"review\":\"review-token-42\"}"))
        .willReturn(aResponse().withStatus(200).withBody(
            "{\"idea\":" + plannedIdea + "}")));
    server.stubFor(post(urlEqualTo(changePath))
        .withRequestBody(equalTo(
            "{\"status\":\"planned\",\"update_both\":false,"
                + "\"review\":\"review-token-42\"}"))
        .willReturn(aResponse().withStatus(200).withBody(
            "{\"idea\":" + plannedIdea + "}")));
    server.stubFor(patch(urlEqualTo(updatePath))
        .withRequestBody(equalTo("{\"title\":\"Changed\",\"status\":\"shipped\"}"))
        .willReturn(aResponse().withStatus(422).withBody(INVALID_RECORD)));
    Map<String, Object> planned = TestSupport.map("status", "planned");
    Map<String, Object> updateBothTrue = TestSupport.map(
        "status", "planned", "update_both", true);
    Map<String, Object> updateBothFalse = TestSupport.map(
        "status", "planned", "update_both", false);
    Map<String, Object> statusField = TestSupport.map(
        "title", "Changed", "status", "shipped");
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        JsonNode reviewed = async
            ? await(client.ideas().statusPreviewAsync(42, planned))
            : client.ideas().statusPreview(42, planned);
        assertEquals("review-token-42", reviewed.get("review").asText());
        assertNull(reviewed.get("version"));

        Throwable missingReviewFailure = callFailure(
            async,
            () -> client.ideas().changeStatus(42, planned),
            () -> client.ideas().changeStatusAsync(42, planned));
        UnprocessableEntityError missingReview =
            assertInstanceOf(UnprocessableEntityError.class, missingReviewFailure);
        assertEquals(Integer.valueOf(422), missingReview.getStatus());
        assertEquals("invalid_record", missingReview.getCode());
        assertEquals("Invalid Feedback parameters", missingReview.getMessage());

        Throwable previewConflictFailure = callFailure(
            async,
            () -> client.ideas().statusPreview(42, updateBothTrue),
            () -> client.ideas().statusPreviewAsync(42, updateBothTrue));
        assertPlainConflict(previewConflictFailure);

        JsonNode reviewedFalse = async
            ? await(client.ideas().statusPreviewAsync(42, updateBothFalse))
            : client.ideas().statusPreview(42, updateBothFalse);
        Map<String, Object> approvedFalse = TestSupport.map(
            "status", "planned",
            "update_both", false,
            "review", reviewedFalse.get("review").asText());
        JsonNode changedFalse = async
            ? await(client.ideas().changeStatusAsync(42, approvedFalse))
            : client.ideas().changeStatus(42, approvedFalse);
        assertEquals("planned", changedFalse.get("status").asText());

        Map<String, Object> approved = TestSupport.map(
            "status", "planned", "review", reviewed.get("review").asText());
        JsonNode changed = async
            ? await(client.ideas().changeStatusAsync(42, approved))
            : client.ideas().changeStatus(42, approved);
        assertEquals("planned", changed.get("status").asText());

        Throwable statusFieldFailure = callFailure(
            async,
            () -> client.ideas().update(42, statusField),
            () -> client.ideas().updateAsync(42, statusField));
        UnprocessableEntityError statusFieldError =
            assertInstanceOf(UnprocessableEntityError.class, statusFieldFailure);
        assertEquals(Integer.valueOf(422), statusFieldError.getStatus());
        assertEquals("invalid_record", statusFieldError.getCode());
        assertEquals("Invalid Feedback parameters", statusFieldError.getMessage());
      }
    }
    server.verify(2, postRequestedFor(urlEqualTo(previewPath))
        .withRequestBody(equalTo("{\"status\":\"planned\"}")));
    server.verify(2, postRequestedFor(urlEqualTo(previewPath))
        .withRequestBody(equalTo("{\"status\":\"planned\",\"update_both\":true}")));
    server.verify(2, postRequestedFor(urlEqualTo(previewPath))
        .withRequestBody(equalTo("{\"status\":\"planned\",\"update_both\":false}")));
    server.verify(2, postRequestedFor(urlEqualTo(changePath))
        .withRequestBody(equalTo("{\"status\":\"planned\"}")));
    server.verify(2, postRequestedFor(urlEqualTo(changePath))
        .withRequestBody(equalTo(
            "{\"status\":\"planned\",\"review\":\"review-token-42\"}")));
    server.verify(2, postRequestedFor(urlEqualTo(changePath))
        .withRequestBody(equalTo(
            "{\"status\":\"planned\",\"update_both\":false,"
                + "\"review\":\"review-token-42\"}")));
    server.verify(2, patchRequestedFor(urlEqualTo(updatePath))
        .withRequestBody(equalTo("{\"title\":\"Changed\",\"status\":\"shipped\"}")));
    server.verify(14, anyRequestedFor(anyUrl()));
    assertNoPostsRequests();
  }

  @Test
  void listRetriesTransient503WithBudget() throws Exception {
    String path = "/ideas?q=retry";
    for (boolean async : new boolean[] {false, true}) {
      server.resetAll();
      TestSupport.RecordingPause pause = new TestSupport.RecordingPause();
      String scenario = "ideas-list-503-" + async;
      server.stubFor(get(urlEqualTo(path))
          .inScenario(scenario)
          .whenScenarioStateIs(STARTED)
          .willSetStateTo("done")
          .willReturn(aResponse().withStatus(503).withBody(
              "{\"status\":\"error\",\"errors\":\"Unavailable\"}")));
      server.stubFor(get(urlEqualTo(path))
          .inScenario(scenario)
          .whenScenarioStateIs("done")
          .willReturn(aResponse().withStatus(200).withBody(
              "{\"ideas\":[],\"total_count\":0,\"pages\":{}}")));
      try (GistClient client = client(TestSupport.TOKEN, 2, pause)) {
        Map<String, Object> query = TestSupport.map("q", "retry");
        Page page = async
            ? awaitPage(client.ideas().listAsync(query))
            : client.ideas().list(query);
        assertTrue(page.isEmpty());
        assertTrue(page.pages().isEmpty());
      }
      assertEquals(1, pause.delays.size());
      assertEquals(Duration.ofMillis(500), pause.delays.get(0));
      server.verify(2, getRequestedFor(urlEqualTo(path)));
    }
  }

  @Test
  void writesRetry429WithSameRequest() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      for (String method : new String[] {
          "create", "update", "statusPreview", "changeStatus"}) {
        server.resetAll();
        TestSupport.RecordingPause pause = new TestSupport.RecordingPause();
        String scenario = "ideas-429-" + method + "-" + async;
        String path;
        String payload;
        String response;
        if ("create".equals(method)) {
          path = "/ideas";
          payload = "{\"title\":\"Retry\"}";
          response = "{\"idea\":" + IDEA + "}";
          server.stubFor(post(urlEqualTo(path))
              .withRequestBody(equalTo(payload))
              .inScenario(scenario)
              .whenScenarioStateIs(STARTED)
              .willSetStateTo("done")
              .willReturn(aResponse().withStatus(429).withBody(
                  "{\"message\":\"Too many requests\"}")));
          server.stubFor(post(urlEqualTo(path))
              .withRequestBody(equalTo(payload))
              .inScenario(scenario)
              .whenScenarioStateIs("done")
              .willReturn(aResponse().withStatus(200).withBody(response)));
          try (GistClient client = client(TestSupport.TOKEN, 2, pause)) {
            Map<String, Object> attrs = TestSupport.map("title", "Retry");
            JsonNode idea = async
                ? await(client.ideas().createAsync(attrs))
                : client.ideas().create(attrs);
            assertJson(IDEA, idea);
          }
          server.verify(2, postRequestedFor(urlEqualTo(path))
              .withRequestBody(equalTo(payload))
              .withHeader("Content-Type", equalTo("application/json")));
        } else if ("update".equals(method)) {
          path = "/ideas/42";
          payload = "{\"title\":\"Retry update\"}";
          String updated = IDEA.replace("Export reports as CSV", "Retry update");
          response = "{\"idea\":" + updated + "}";
          server.stubFor(patch(urlEqualTo(path))
              .withRequestBody(equalTo(payload))
              .inScenario(scenario)
              .whenScenarioStateIs(STARTED)
              .willSetStateTo("done")
              .willReturn(aResponse().withStatus(429).withBody(
                  "{\"message\":\"Too many requests\"}")));
          server.stubFor(patch(urlEqualTo(path))
              .withRequestBody(equalTo(payload))
              .inScenario(scenario)
              .whenScenarioStateIs("done")
              .willReturn(aResponse().withStatus(200).withBody(response)));
          try (GistClient client = client(TestSupport.TOKEN, 2, pause)) {
            Map<String, Object> attrs = TestSupport.map("title", "Retry update");
            JsonNode idea = async
                ? await(client.ideas().updateAsync(42, attrs))
                : client.ideas().update(42, attrs);
            assertEquals("Retry update", idea.get("title").asText());
          }
          server.verify(2, patchRequestedFor(urlEqualTo(path))
              .withRequestBody(equalTo(payload))
              .withHeader("Content-Type", equalTo("application/json")));
        } else if ("statusPreview".equals(method)) {
          path = "/ideas/42/status_preview";
          payload = "{\"status\":\"in_progress\"}";
          response = "{\"preview\":" + PREVIEW + "}";
          server.stubFor(post(urlEqualTo(path))
              .withRequestBody(equalTo(payload))
              .inScenario(scenario)
              .whenScenarioStateIs(STARTED)
              .willSetStateTo("done")
              .willReturn(aResponse().withStatus(429).withBody(
                  "{\"message\":\"Too many requests\"}")));
          server.stubFor(post(urlEqualTo(path))
              .withRequestBody(equalTo(payload))
              .inScenario(scenario)
              .whenScenarioStateIs("done")
              .willReturn(aResponse().withStatus(200).withBody(response)));
          try (GistClient client = client(TestSupport.TOKEN, 2, pause)) {
            Map<String, Object> attrs = TestSupport.map("status", "in_progress");
            JsonNode preview = async
                ? await(client.ideas().statusPreviewAsync(42, attrs))
                : client.ideas().statusPreview(42, attrs);
            assertEquals("review-token-42", preview.get("review").asText());
          }
          server.verify(2, postRequestedFor(urlEqualTo(path))
              .withRequestBody(equalTo(payload))
              .withHeader("Content-Type", equalTo("application/json")));
        } else {
          path = "/ideas/42/change_status";
          payload = "{\"status\":\"in_progress\",\"review\":\"review-token-42\"}";
          String updated = IDEA.replace("\"status\":\"open\"", "\"status\":\"in_progress\"");
          response = "{\"idea\":" + updated + "}";
          server.stubFor(post(urlEqualTo(path))
              .withRequestBody(equalTo(payload))
              .inScenario(scenario)
              .whenScenarioStateIs(STARTED)
              .willSetStateTo("done")
              .willReturn(aResponse().withStatus(429).withBody(
                  "{\"message\":\"Too many requests\"}")));
          server.stubFor(post(urlEqualTo(path))
              .withRequestBody(equalTo(payload))
              .inScenario(scenario)
              .whenScenarioStateIs("done")
              .willReturn(aResponse().withStatus(200).withBody(response)));
          try (GistClient client = client(TestSupport.TOKEN, 2, pause)) {
            Map<String, Object> attrs = TestSupport.map(
                "status", "in_progress", "review", "review-token-42");
            JsonNode idea = async
                ? await(client.ideas().changeStatusAsync(42, attrs))
                : client.ideas().changeStatus(42, attrs);
            assertEquals("in_progress", idea.get("status").asText());
          }
          server.verify(2, postRequestedFor(urlEqualTo(path))
              .withRequestBody(equalTo(payload))
              .withHeader("Content-Type", equalTo("application/json")));
        }
        assertEquals(1, pause.delays.size());
        assertEquals(Duration.ofSeconds(1), pause.delays.get(0));
      }
    }
  }

  @Test
  void writesDoNotRetry503WithRetriesEnabled() throws Exception {
    String unavailable = "{\"status\":\"error\",\"errors\":\"Unavailable\"}";
    String createPayload = "{\"title\":\"Unavailable\"}";
    String updatePayload = "{\"title\":\"Unavailable\"}";
    String previewPayload = "{\"status\":\"planned\"}";
    String changePayload = "{\"status\":\"planned\",\"review\":\"review-token-42\"}";
    server.stubFor(post(urlEqualTo("/ideas"))
        .withRequestBody(equalTo(createPayload))
        .willReturn(aResponse().withStatus(503).withBody(unavailable)));
    server.stubFor(patch(urlEqualTo("/ideas/42"))
        .withRequestBody(equalTo(updatePayload))
        .willReturn(aResponse().withStatus(503).withBody(unavailable)));
    server.stubFor(post(urlEqualTo("/ideas/42/status_preview"))
        .withRequestBody(equalTo(previewPayload))
        .willReturn(aResponse().withStatus(503).withBody(unavailable)));
    server.stubFor(post(urlEqualTo("/ideas/42/change_status"))
        .withRequestBody(equalTo(changePayload))
        .willReturn(aResponse().withStatus(503).withBody(unavailable)));
    Map<String, Object> createAttrs = TestSupport.map("title", "Unavailable");
    Map<String, Object> updateAttrs = TestSupport.map("title", "Unavailable");
    Map<String, Object> previewAttrs = TestSupport.map("status", "planned");
    Map<String, Object> changeAttrs = TestSupport.map(
        "status", "planned", "review", "review-token-42");
    for (boolean async : new boolean[] {false, true}) {
      TestSupport.RecordingPause pause = new TestSupport.RecordingPause();
      try (GistClient client = client(TestSupport.TOKEN, 2, pause)) {
        Throwable createFailure = callFailure(
            async,
            () -> client.ideas().create(createAttrs),
            () -> client.ideas().createAsync(createAttrs));
        ServerError createError = assertInstanceOf(ServerError.class, createFailure);
        assertEquals(Integer.valueOf(503), createError.getStatus());
        assertEquals("Unavailable", createError.getMessage());

        Throwable updateFailure = callFailure(
            async,
            () -> client.ideas().update(42, updateAttrs),
            () -> client.ideas().updateAsync(42, updateAttrs));
        ServerError updateError = assertInstanceOf(ServerError.class, updateFailure);
        assertEquals(Integer.valueOf(503), updateError.getStatus());
        assertEquals("Unavailable", updateError.getMessage());

        Throwable previewFailure = callFailure(
            async,
            () -> client.ideas().statusPreview(42, previewAttrs),
            () -> client.ideas().statusPreviewAsync(42, previewAttrs));
        ServerError previewError = assertInstanceOf(ServerError.class, previewFailure);
        assertEquals(Integer.valueOf(503), previewError.getStatus());
        assertEquals("Unavailable", previewError.getMessage());

        Throwable changeFailure = callFailure(
            async,
            () -> client.ideas().changeStatus(42, changeAttrs),
            () -> client.ideas().changeStatusAsync(42, changeAttrs));
        ServerError changeError = assertInstanceOf(ServerError.class, changeFailure);
        assertEquals(Integer.valueOf(503), changeError.getStatus());
        assertEquals("Unavailable", changeError.getMessage());
        assertTrue(pause.delays.isEmpty());
      }
    }
    server.verify(2, postRequestedFor(urlEqualTo("/ideas"))
        .withRequestBody(equalTo(createPayload)));
    server.verify(2, patchRequestedFor(urlEqualTo("/ideas/42"))
        .withRequestBody(equalTo(updatePayload)));
    server.verify(2, postRequestedFor(urlEqualTo("/ideas/42/status_preview"))
        .withRequestBody(equalTo(previewPayload)));
    server.verify(2, postRequestedFor(urlEqualTo("/ideas/42/change_status"))
        .withRequestBody(equalTo(changePayload)));
    assertNoPostsRequests();
  }

  @Test
  void lostWriteResponsesMakeOneAttemptWithRetriesEnabled() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      for (String method : new String[] {
          "create", "update", "statusPreview", "changeStatus"}) {
        TestSupport.RecordingPause pause = new TestSupport.RecordingPause();
        try (LocalHttpFixture fixture = LocalHttpFixture.closeWithoutResponse()) {
          try (GistClient client =
              TestSupport.clientBuilder(fixture.baseUrl(), 2, pause).build()) {
            Throwable failure;
            String expectedPrefix;
            if ("create".equals(method)) {
              Map<String, Object> attrs = TestSupport.map("title", "Lost");
              failure = callFailure(
                  async,
                  () -> client.ideas().create(attrs),
                  () -> client.ideas().createAsync(attrs));
              expectedPrefix = "POST /ideas ";
            } else if ("update".equals(method)) {
              Map<String, Object> attrs = TestSupport.map("title", "Lost");
              failure = callFailure(
                  async,
                  () -> client.ideas().update(42, attrs),
                  () -> client.ideas().updateAsync(42, attrs));
              expectedPrefix = "PATCH /ideas/42 ";
            } else if ("statusPreview".equals(method)) {
              Map<String, Object> attrs = TestSupport.map("status", "planned");
              failure = callFailure(
                  async,
                  () -> client.ideas().statusPreview(42, attrs),
                  () -> client.ideas().statusPreviewAsync(42, attrs));
              expectedPrefix = "POST /ideas/42/status_preview ";
            } else {
              Map<String, Object> attrs = TestSupport.map(
                  "status", "planned", "review", "review-token-42");
              failure = callFailure(
                  async,
                  () -> client.ideas().changeStatus(42, attrs),
                  () -> client.ideas().changeStatusAsync(42, attrs));
              expectedPrefix = "POST /ideas/42/change_status ";
            }
            ConnectionError error = assertInstanceOf(ConnectionError.class, failure);
            assertNotNull(error.getCause());
            assertEquals(
                1, fixture.connectionCount(), method + " replayed after a lost response");
            assertEquals(1, fixture.requests().size(), method + " request count");
            assertTrue(fixture.requests().get(0).startsWith(expectedPrefix));
            assertTrue(pause.delays.isEmpty());
          }
        }
      }
    }
  }
}
