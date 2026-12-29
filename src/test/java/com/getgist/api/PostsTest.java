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
import java.net.SocketTimeoutException;
import java.time.Duration;
import java.util.ArrayList;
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

/** Private Feedback posts listing, retrieval and draft editing, RES-409 to RES-416. */
@ExtendWith(ExecutedCaseTracker.class)
class PostsTest {
  private static final String DRAFT_POST =
      "{\"id\":7,\"idea_id\":42,\"state\":\"draft\",\"version\":2,"
          + "\"status\":\"planned\","
          + "\"draft\":{\"title\":\"Export filtered report\","
          + "\"body_html\":\"<p>Download the selected rows.</p>\","
          + "\"board_id\":3,\"assignee_id\":5},"
          + "\"live\":null,\"votes\":12}";
  private static final String SECOND_DRAFT_POST =
      "{\"id\":9,\"idea_id\":58,\"state\":\"draft\",\"version\":2,"
          + "\"status\":\"planned\","
          + "\"draft\":{\"title\":\"Scheduled exports\","
          + "\"body_html\":\"<p>Download the selected rows.</p>\","
          + "\"board_id\":3,\"assignee_id\":5},"
          + "\"live\":null,\"votes\":12}";
  private static final String LIVE_POST =
      "{\"id\":8,\"idea_id\":57,\"state\":\"published\",\"version\":4,"
          + "\"status\":\"in_progress\","
          + "\"draft\":{\"title\":\"Scheduled exports draft\","
          + "\"body_html\":\"<p>Draft scheduled exports.</p>\","
          + "\"board_id\":3,\"assignee_id\":null},"
          + "\"live\":{\"title\":\"Scheduled exports\","
          + "\"body_html\":\"<p>Run exports on a schedule.</p>\","
          + "\"board_id\":3,\"assignee_id\":null},"
          + "\"votes\":8}";
  private static final String RETRIED_LIVE_POST =
      LIVE_POST.replace("\"id\":8", "\"id\":9");
  private static final String UPDATED_DRAFT_POST =
      "{\"id\":7,\"idea_id\":42,\"state\":\"draft\",\"version\":3,"
          + "\"status\":\"planned\","
          + "\"draft\":{\"title\":\"Export filtered reports\","
          + "\"body_html\":\"<p>Download the selected rows.</p>\","
          + "\"board_id\":3,\"assignee_id\":5},"
          + "\"live\":null,\"votes\":12}";
  private static final String NULL_DRAFT_POST =
      "{\"id\":7,\"idea_id\":42,\"state\":\"draft\",\"version\":4,"
          + "\"status\":\"planned\","
          + "\"draft\":{\"title\":\"Export filtered reports\","
          + "\"body_html\":\"<p>Download the selected rows.</p>\","
          + "\"board_id\":null,\"assignee_id\":null},"
          + "\"live\":null,\"votes\":12}";
  private static final String PUBLISHED_POST =
      "{\"id\":7,\"idea_id\":42,\"state\":\"published\",\"version\":3,"
          + "\"status\":\"planned\","
          + "\"draft\":{\"title\":\"Export filtered report\","
          + "\"body_html\":\"<p>Download the selected rows.</p>\","
          + "\"board_id\":3,\"assignee_id\":5},"
          + "\"live\":{\"title\":\"Export filtered report\","
          + "\"body_html\":\"<p>Download the selected rows.</p>\","
          + "\"board_id\":3,\"assignee_id\":5},"
          + "\"votes\":12}";
  private static final String UNPUBLISHED_POST =
      "{\"id\":8,\"idea_id\":57,\"state\":\"unpublished\",\"version\":5,"
          + "\"status\":\"in_progress\","
          + "\"draft\":{\"title\":\"Scheduled exports\","
          + "\"body_html\":\"<p>Run exports on a schedule.</p>\","
          + "\"board_id\":3,\"assignee_id\":null},"
          + "\"live\":{\"title\":\"Scheduled exports\","
          + "\"body_html\":\"<p>Run exports on a schedule.</p>\","
          + "\"board_id\":3,\"assignee_id\":null},"
          + "\"votes\":8}";
  private static final String CHANGED_STATUS_POST =
      "{\"id\":8,\"idea_id\":57,\"state\":\"published\",\"version\":5,"
          + "\"status\":\"planned\","
          + "\"draft\":{\"title\":\"Scheduled exports\","
          + "\"body_html\":\"<p>Run exports on a schedule.</p>\","
          + "\"board_id\":3,\"assignee_id\":null},"
          + "\"live\":{\"title\":\"Scheduled exports\","
          + "\"body_html\":\"<p>Run exports on a schedule.</p>\","
          + "\"board_id\":3,\"assignee_id\":null},"
          + "\"votes\":8}";
  private static final String POST_PREVIEW =
      "{\"post\":" + DRAFT_POST
          + ",\"status\":\"planned\",\"idea_status\":\"open\","
          + "\"audience\":{\"news_center_id\":null,\"ideas_on\":true,\"roadmap_on\":true,"
          + "\"show_considering\":false,\"site_live\":false},"
          + "\"names\":[],\"image_alts\":[],\"links\":[],\"images\":0,"
          + "\"review\":\"post-review-token-7\"}";
  private static final String STATUS_PREVIEW =
      "{\"topic_id\":57,\"idea\":\"planned\",\"next_idea\":\"planned\","
          + "\"post\":\"in_progress\",\"next_post\":\"planned\","
          + "\"state\":\"published\",\"live_title\":\"Scheduled exports\","
          + "\"can_update_both\":true,\"notification\":\"followers\","
          + "\"review\":\"status-review-token-8\",\"stops_release\":false,"
          + "\"shared_release\":false}";
  private static final String READ_ONLY = "sk-gist-read-only";
  private static final String OAUTH_DENIED = "oauth-no-publish";
  private static final String MISSING_TOKEN = "missing-token";
  private static final String INVALID_RECORD =
      "{\"errors\":[{\"code\":\"invalid_record\","
          + "\"message\":\"Invalid Feedback parameters\"}]}";
  private static final String FORBIDDEN =
      "{\"errors\":[{\"code\":\"action_forbidden\","
          + "\"message\":\"Feedback access denied\"}]}";
  private static final String READ_ONLY_ERROR =
      "{\"errors\":[{\"code\":\"action_forbidden\","
          + "\"message\":\"This API key is read only\"}]}";
  private static final String CONFLICT =
      "{\"errors\":[{\"code\":\"not_valid\",\"field\":\"post\",\"value\":null,"
          + "\"message\":\"Feedback changed or already exists\"}]}";
  private static final String NOT_FOUND =
      "{\"errors\":[{\"code\":\"not_found\",\"field\":null,\"value\":null,"
          + "\"message\":\"Couldn't find Post\"}]}";
  private static final String AUTH_ERROR =
      "{\"errors\":[{\"code\":\"authentication_failed\","
          + "\"message\":\"Access token is missing in the request\"}]}";
  private static final String BAD_REQUEST =
      "{\"errors\":[{\"code\":\"invalid_parameters\","
          + "\"message\":\"page must be a positive integer\"}]}";
  private static final String ERRORS_200 =
      "{\"errors\":[\"Something went wrong. Please try again later.\"]}";
  private static final String UNAVAILABLE =
      "{\"status\":\"error\",\"errors\":\"Unavailable\"}";
  private static final String RATE_LIMITED = "{\"message\":\"Too many requests\"}";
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

  private static void assertGetRequests(String path, String token, int expectedCount) {
    List<LoggedRequest> requests = server.findAll(getRequestedFor(urlEqualTo(path)));
    assertEquals(expectedCount, requests.size());
    for (LoggedRequest request : requests) {
      assertEquals("Bearer " + token, request.getHeader("Authorization"));
      assertEquals("application/json", request.getHeader("Accept"));
      assertFalse(request.containsHeader("Content-Type"));
    }
  }

  private static void assertGetRequestsForToken(
      String path, String token, int expectedCount) {
    List<LoggedRequest> requests = server.findAll(getRequestedFor(urlEqualTo(path)));
    int matched = 0;
    for (LoggedRequest request : requests) {
      assertEquals("application/json", request.getHeader("Accept"));
      assertFalse(request.containsHeader("Content-Type"));
      if (("Bearer " + token).equals(request.getHeader("Authorization"))) {
        matched++;
      }
    }
    assertEquals(expectedCount, matched);
  }

  private static boolean hasCause(Throwable failure, Class<? extends Throwable> expected) {
    Throwable current = failure;
    while (current != null) {
      if (expected.isInstance(current)) {
        return true;
      }
      current = current.getCause();
    }
    return false;
  }

  private static void assertNoSecrets(String diagnostic, String... secrets) {
    assertNotNull(diagnostic);
    for (String secret : secrets) {
      assertFalse(diagnostic.contains(secret), "diagnostic contained sensitive data");
    }
  }

  private static void assertApiError(
      Throwable failure,
      Class<? extends ApiError> expectedClass,
      int status,
      String code,
      String message,
      String body) throws Exception {
    ApiError error = assertInstanceOf(expectedClass, failure);
    assertEquals(expectedClass, error.getClass());
    assertEquals(Integer.valueOf(status), error.getStatus());
    assertEquals(code, error.getCode());
    assertEquals(message, error.getMessage());
    assertEquals(body, error.getBody());
  }

  private static List<Integer> postIds(Iterable<JsonNode> records) {
    List<Integer> ids = new ArrayList<>();
    for (JsonNode record : records) {
      ids.add(record.get("id").asInt());
    }
    return ids;
  }

  private static void assertWriteRequest(
      boolean post, String path, String payload) {
    if (post) {
      server.verify(2, postRequestedFor(urlEqualTo(path))
          .withRequestBody(equalTo(payload))
          .withHeader("Authorization", equalTo("Bearer " + TestSupport.TOKEN))
          .withHeader("Content-Type", equalTo("application/json")));
    } else {
      server.verify(2, patchRequestedFor(urlEqualTo(path))
          .withRequestBody(equalTo(payload))
          .withHeader("Authorization", equalTo("Bearer " + TestSupport.TOKEN))
          .withHeader("Content-Type", equalTo("application/json")));
    }
  }

  private static void assertNoPublicationRequests() {
    server.verify(0, anyRequestedFor(urlMatching(
        ".*/(preview|publish|unpublish|status_preview|change_status)(/.*)?$")));
  }

  private static void assertPublicationOnly(String action, int expectedRequests) {
    server.verify(0, getRequestedFor(anyUrl()));
    server.verify(0, patchRequestedFor(anyUrl()));
    for (String other : List.of(
        "preview", "publish", "unpublish", "status_preview", "change_status")) {
      if (!other.equals(action)) {
        server.verify(0, postRequestedFor(urlMatching(".*/" + other + "$")));
      }
    }
    server.verify(0, anyRequestedFor(urlMatching(".*\\?.*")));
    server.verify(expectedRequests, postRequestedFor(anyUrl()));
    server.verify(expectedRequests, anyRequestedFor(anyUrl()));
  }

  @Test
  @Tag("RES-409")
  void listFiltersPrivatePostsByStateAndIdeaIdAndReturnsPostsPage() throws Exception {
    String path = "/posts?state=draft&idea_id=42&page=2&per_page=20";
    String url = "https://api.getgist.com" + path;
    Map<String, Object> pages = TestSupport.map("first", url, "last", url);
    server.stubFor(get(urlEqualTo(path))
        .willReturn(aResponse().withStatus(200).withBody(
            "{\"posts\":[" + DRAFT_POST + "],\"total_count\":1,"
                + "\"pages\":{\"first\":\"" + url + "\",\"last\":\"" + url + "\"}}")));
    Map<String, Object> query = TestSupport.map(
        "state", "draft", "idea_id", 42, "page", 2, "per_page", 20);
    Map<String, Object> snapshot = new LinkedHashMap<>(query);
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        Page page = async
            ? awaitPage(client.posts().listAsync(query))
            : client.posts().list(query);
        assertInstanceOf(Page.class, page);
        assertEquals(1, page.size());
        assertFalse(page.isEmpty());
        assertJson(DRAFT_POST, page.get(0));
        assertEquals(url, page.pages().get("first").asText());
        assertEquals(url, page.pages().get("last").asText());
        assertEquals(2, page.pages().size());
        assertFalse(page.pages().has("total_count"));
        assertFalse(page.hasNextPage());
        assertNull(nextPage(page, async));
      }
    }
    assertEquals(snapshot, query);
    assertGetRequests(path, TestSupport.TOKEN, 2);
    for (LoggedRequest request : server.findAll(getRequestedFor(urlEqualTo(path)))) {
      assertTrue(
          request.getHeader("User-Agent").startsWith("gist-api-java/1.0.0 java/"),
          request.getHeader("User-Agent"));
    }
    server.verify(0, postRequestedFor(anyUrl()));
    server.verify(0, patchRequestedFor(anyUrl()));
    assertNoPublicationRequests();
    server.verify(2, anyRequestedFor(anyUrl()));
  }

  @Test
  @Tag("RES-410")
  void listFollowsFilteredPagesDeniesReadOnlyAndOauthRejectsBadFiltersAndRetriesGet()
      throws Exception {
    String firstPath = "/posts?state=draft&idea_id=42&page=1&per_page=1";
    String nextPath = "/posts?state=draft&idea_id=42&page=2&per_page=1";
    String firstUrl = "https://api.getgist.com" + firstPath;
    String nextUrl = "https://api.getgist.com" + nextPath;
    String readonlyPath = "/posts?state=draft";
    String oauthPath = "/posts?idea_id=42";
    String statePath = "/posts?state=open";
    String filterPath = "/posts?q=export";
    String ideaPath = "/posts?idea_id=03";
    String pagePath = "/posts?page=02";
    String retryPath = "/posts?page=1";
    server.stubFor(get(urlEqualTo(firstPath))
        .willReturn(aResponse().withStatus(200).withBody(
            "{\"posts\":[" + DRAFT_POST + "],\"total_count\":2,"
                + "\"pages\":{\"first\":\"" + firstUrl + "\",\"next\":\"" + nextUrl + "\","
                + "\"last\":\"" + nextUrl + "\"}}")));
    server.stubFor(get(urlEqualTo(nextPath))
        .willReturn(aResponse().withStatus(200).withBody(
            "{\"posts\":[" + SECOND_DRAFT_POST + "],\"total_count\":2,\"pages\":{}}")));
    server.stubFor(get(urlEqualTo(readonlyPath))
        .withHeader("Authorization", equalTo("Bearer " + READ_ONLY))
        .willReturn(aResponse().withStatus(403).withBody(FORBIDDEN)));
    server.stubFor(get(urlEqualTo(oauthPath))
        .withHeader("Authorization", equalTo("Bearer " + OAUTH_DENIED))
        .willReturn(aResponse().withStatus(403).withBody(FORBIDDEN)));
    for (String path : List.of(statePath, filterPath, ideaPath, pagePath)) {
      server.stubFor(get(urlEqualTo(path))
          .willReturn(aResponse().withStatus(422).withBody(INVALID_RECORD)));
    }
    String retryScenario = "posts-list-retry";
    server.stubFor(get(urlEqualTo(retryPath))
        .inScenario(retryScenario)
        .whenScenarioStateIs(STARTED)
        .willSetStateTo("second-attempt")
        .willReturn(aResponse().withStatus(503).withBody(UNAVAILABLE)));
    server.stubFor(get(urlEqualTo(retryPath))
        .inScenario(retryScenario)
        .whenScenarioStateIs("second-attempt")
        .willSetStateTo("third-attempt")
        .willReturn(aResponse().withStatus(200).withBody(
            "{\"posts\":[" + DRAFT_POST + "],\"total_count\":1,\"pages\":{}}")));
    server.stubFor(get(urlEqualTo(retryPath))
        .inScenario(retryScenario)
        .whenScenarioStateIs("third-attempt")
        .willSetStateTo("fourth-attempt")
        .willReturn(aResponse().withStatus(503).withBody(UNAVAILABLE)));
    server.stubFor(get(urlEqualTo(retryPath))
        .inScenario(retryScenario)
        .whenScenarioStateIs("fourth-attempt")
        .willSetStateTo("done")
        .willReturn(aResponse().withStatus(200).withBody(
            "{\"posts\":[" + DRAFT_POST + "],\"total_count\":1,\"pages\":{}}")));
    TestSupport.RecordingPause pause = new TestSupport.RecordingPause();
    try (GistClient client = client();
        GistClient readOnly = client(READ_ONLY, 0, pause);
        GistClient oauth = client(OAUTH_DENIED, 0, pause);
        GistClient retrying = client(TestSupport.TOKEN, 2, pause)) {
      for (boolean async : new boolean[] {false, true}) {
        int nextBefore = server.findAll(getRequestedFor(urlEqualTo(nextPath))).size();
        Map<String, Object> firstQuery = TestSupport.map(
            "state", "draft", "idea_id", 42, "page", 1, "per_page", 1);
        Page first = async
            ? awaitPage(client.posts().listAsync(firstQuery))
            : client.posts().list(firstQuery);
        assertEquals(1, first.size());
        assertJson(DRAFT_POST, first.get(0));
        assertEquals(firstUrl, first.pages().get("first").asText());
        assertEquals(nextUrl, first.pages().get("next").asText());
        assertEquals(nextUrl, first.pages().get("last").asText());
        assertEquals(3, first.pages().size());
        assertFalse(first.pages().has("total_count"));
        assertTrue(first.hasNextPage());
        assertEquals(nextBefore, server.findAll(getRequestedFor(urlEqualTo(nextPath))).size());

        Page last = nextPage(first, async);
        assertNotNull(last);
        assertEquals(1, last.size());
        assertJson(SECOND_DRAFT_POST, last.get(0));
        assertTrue(last.pages().isEmpty());
        assertFalse(last.hasNextPage());
        assertNull(nextPage(last, async));

        Map<String, Object> readonlyQuery = TestSupport.map("state", "draft");
        Throwable readonlyFailure = callFailure(
            async,
            () -> readOnly.posts().list(readonlyQuery),
            () -> readOnly.posts().listAsync(readonlyQuery));
        assertApiError(
            readonlyFailure, PermissionError.class, 403, "action_forbidden",
            "Feedback access denied", FORBIDDEN);
        assertNoSecrets(readonlyFailure.getMessage(), READ_ONLY);

        Map<String, Object> oauthQuery = TestSupport.map("idea_id", 42);
        Throwable oauthFailure = callFailure(
            async,
            () -> oauth.posts().list(oauthQuery),
            () -> oauth.posts().listAsync(oauthQuery));
        assertApiError(
            oauthFailure, PermissionError.class, 403, "action_forbidden",
            "Feedback access denied", FORBIDDEN);
        assertNoSecrets(oauthFailure.getMessage(), OAUTH_DENIED);

        for (Map<String, Object> invalid : List.of(
            TestSupport.map("state", "open"),
            TestSupport.map("q", "export"),
            TestSupport.map("idea_id", "03"),
            TestSupport.map("page", "02"))) {
          Throwable invalidFailure = callFailure(
              async,
              () -> client.posts().list(invalid),
              () -> client.posts().listAsync(invalid));
          assertApiError(
              invalidFailure, UnprocessableEntityError.class, 422, "invalid_record",
              "Invalid Feedback parameters", INVALID_RECORD);
        }

        pause.clear();
        Map<String, Object> retryQuery = TestSupport.map("page", 1);
        Page retried = async
            ? awaitPage(retrying.posts().listAsync(retryQuery))
            : retrying.posts().list(retryQuery);
        assertEquals(1, retried.size());
        assertJson(DRAFT_POST, retried.get(0));
        assertEquals(1, pause.delays.size());
        assertEquals(Duration.ofMillis(500), pause.delays.get(0));
        pause.clear();
      }
      assertTrue(pause.delays.isEmpty());
    }
    assertGetRequests(firstPath, TestSupport.TOKEN, 2);
    assertGetRequests(nextPath, TestSupport.TOKEN, 2);
    assertGetRequests(readonlyPath, READ_ONLY, 2);
    assertGetRequests(oauthPath, OAUTH_DENIED, 2);
    assertGetRequests(statePath, TestSupport.TOKEN, 2);
    assertGetRequests(filterPath, TestSupport.TOKEN, 2);
    assertGetRequests(ideaPath, TestSupport.TOKEN, 2);
    assertGetRequests(pagePath, TestSupport.TOKEN, 2);
    assertGetRequests(retryPath, TestSupport.TOKEN, 4);
    server.verify(0, postRequestedFor(anyUrl()));
    server.verify(0, patchRequestedFor(anyUrl()));
    assertNoPublicationRequests();
    server.verify(20, anyRequestedFor(anyUrl()));
  }

  @Test
  @Tag("RES-411")
  void findFetchesDraftPostByIdAndUnwrapsPostEnvelope() throws Exception {
    server.stubFor(get(urlEqualTo("/posts/7"))
        .willReturn(aResponse().withStatus(200).withBody(
            "{\"post\":" + DRAFT_POST + ",\"extra\":\"ignored\"}")));
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        JsonNode post = async
            ? await(client.posts().findAsync(7))
            : client.posts().find(7);
        assertJson(DRAFT_POST, post);
        assertNull(post.get("post"));
        assertNull(post.get("extra"));
        assertEquals(7, post.get("id").asInt());
        assertEquals(42, post.get("idea_id").asInt());
        assertEquals("draft", post.get("state").asText());
        assertEquals(2, post.get("version").asInt());
        assertTrue(post.get("live").isNull());
        assertEquals("Export filtered report", post.get("draft").get("title").asText());
        assertEquals(
            "<p>Download the selected rows.</p>",
            post.get("draft").get("body_html").asText());
        assertEquals(3, post.get("draft").get("board_id").asInt());
        assertEquals(5, post.get("draft").get("assignee_id").asInt());
      }
    }
    assertGetRequests("/posts/7", TestSupport.TOKEN, 2);
    assertNoQuery("/posts/7");
    server.verify(0, postRequestedFor(anyUrl()));
    server.verify(0, patchRequestedFor(anyUrl()));
    assertNoPublicationRequests();
    server.verify(2, anyRequestedFor(anyUrl()));
  }

  @Test
  @Tag("RES-412")
  void findReturnsLivePayloadDeniesReadOnlyAndOauthAndCoversIdsEncodingAndRetries()
      throws Exception {
    String encodedPath = "/posts/p%2F1%20%2B%40%2Ev1";
    server.stubFor(get(urlEqualTo("/posts/8"))
        .willReturn(aResponse().withStatus(200).withBody("{\"post\":" + LIVE_POST + "}")));
    server.stubFor(get(urlEqualTo("/posts/7"))
        .withHeader("Authorization", equalTo("Bearer " + READ_ONLY))
        .willReturn(aResponse().withStatus(403).withBody(FORBIDDEN)));
    server.stubFor(get(urlEqualTo("/posts/7"))
        .withHeader("Authorization", equalTo("Bearer " + OAUTH_DENIED))
        .willReturn(aResponse().withStatus(403).withBody(FORBIDDEN)));
    server.stubFor(get(urlEqualTo("/posts/99"))
        .willReturn(aResponse().withStatus(404).withBody(NOT_FOUND)));
    server.stubFor(get(urlEqualTo(encodedPath))
        .willReturn(aResponse().withStatus(422).withBody(INVALID_RECORD)));
    String retryScenario = "posts-find-retry";
    server.stubFor(get(urlEqualTo("/posts/9"))
        .inScenario(retryScenario)
        .whenScenarioStateIs(STARTED)
        .willSetStateTo("second-attempt")
        .willReturn(aResponse().withStatus(503).withBody(UNAVAILABLE)));
    server.stubFor(get(urlEqualTo("/posts/9"))
        .inScenario(retryScenario)
        .whenScenarioStateIs("second-attempt")
        .willSetStateTo("third-attempt")
        .willReturn(aResponse().withStatus(200).withBody(
            "{\"post\":" + RETRIED_LIVE_POST + "}")));
    server.stubFor(get(urlEqualTo("/posts/9"))
        .inScenario(retryScenario)
        .whenScenarioStateIs("third-attempt")
        .willSetStateTo("fourth-attempt")
        .willReturn(aResponse().withStatus(503).withBody(UNAVAILABLE)));
    server.stubFor(get(urlEqualTo("/posts/9"))
        .inScenario(retryScenario)
        .whenScenarioStateIs("fourth-attempt")
        .willSetStateTo("done")
        .willReturn(aResponse().withStatus(200).withBody(
            "{\"post\":" + RETRIED_LIVE_POST + "}")));
    TestSupport.RecordingPause pause = new TestSupport.RecordingPause();
    try (GistClient client = client();
        GistClient readOnly = client(READ_ONLY, 0, pause);
        GistClient oauth = client(OAUTH_DENIED, 0, pause);
        GistClient retrying = client(TestSupport.TOKEN, 2, pause)) {
      for (boolean async : new boolean[] {false, true}) {
        for (Object invalid : new Object[] {null, "", " "}) {
          assertLocalFailure(
              async,
              () -> client.posts().find(invalid),
              () -> client.posts().findAsync(invalid),
              "id is required");
        }
        for (String invalid : new String[] {".", ".."}) {
          assertLocalFailure(
              async,
              () -> client.posts().find(invalid),
              () -> client.posts().findAsync(invalid),
              "id is invalid");
        }

        JsonNode live = async
            ? await(client.posts().findAsync(8))
            : client.posts().find(8);
        assertJson(LIVE_POST, live);
        assertEquals(8, live.get("id").asInt());
        assertEquals("published", live.get("state").asText());
        assertEquals(4, live.get("version").asInt());
        assertTrue(live.get("draft").isObject());
        assertTrue(live.get("live").isObject());
        assertEquals("Scheduled exports draft", live.get("draft").get("title").asText());
        assertEquals(
            "<p>Draft scheduled exports.</p>",
            live.get("draft").get("body_html").asText());
        assertEquals("Scheduled exports", live.get("live").get("title").asText());
        assertEquals(
            "<p>Run exports on a schedule.</p>",
            live.get("live").get("body_html").asText());
        assertTrue(live.get("draft").get("assignee_id").isNull());
        assertTrue(live.get("live").get("assignee_id").isNull());

        Throwable readonlyFailure = callFailure(
            async,
            () -> readOnly.posts().find(7),
            () -> readOnly.posts().findAsync(7));
        assertApiError(
            readonlyFailure, PermissionError.class, 403, "action_forbidden",
            "Feedback access denied", FORBIDDEN);
        assertNoSecrets(readonlyFailure.getMessage(), READ_ONLY);

        Throwable oauthFailure = callFailure(
            async,
            () -> oauth.posts().find(7),
            () -> oauth.posts().findAsync(7));
        assertApiError(
            oauthFailure, PermissionError.class, 403, "action_forbidden",
            "Feedback access denied", FORBIDDEN);
        assertNoSecrets(oauthFailure.getMessage(), OAUTH_DENIED);

        Throwable missing = callFailure(
            async,
            () -> client.posts().find(99),
            () -> client.posts().findAsync(99));
        NotFoundError notFound = assertInstanceOf(NotFoundError.class, missing);
        assertApiError(
            missing, NotFoundError.class, 404, "not_found",
            "Couldn't find Post", NOT_FOUND);
        assertTrue(notFound.getErrors().get(0).get("field").isNull());
        assertTrue(notFound.getErrors().get(0).get("value").isNull());
        assertNoSecrets(missing.getMessage(), TestSupport.TOKEN);

        Throwable encoded = callFailure(
            async,
            () -> client.posts().find("p/1 +@.v1"),
            () -> client.posts().findAsync("p/1 +@.v1"));
        assertApiError(
            encoded, UnprocessableEntityError.class, 422, "invalid_record",
            "Invalid Feedback parameters", INVALID_RECORD);

        pause.clear();
        JsonNode retried = async
            ? await(retrying.posts().findAsync(9))
            : retrying.posts().find(9);
        assertJson(RETRIED_LIVE_POST, retried);
        assertEquals(9, retried.get("id").asInt());
        assertEquals(1, pause.delays.size());
        assertEquals(Duration.ofMillis(500), pause.delays.get(0));
        pause.clear();
      }
      assertTrue(pause.delays.isEmpty());
      for (GistClient instance : List.of(client, readOnly, oauth, retrying)) {
        assertNoSecrets(instance.toString(), TestSupport.TOKEN, READ_ONLY, OAUTH_DENIED);
        assertNoSecrets(instance.posts().toString(), TestSupport.TOKEN, READ_ONLY, OAUTH_DENIED);
      }
    }
    assertGetRequests("/posts/8", TestSupport.TOKEN, 2);
    assertGetRequestsForToken("/posts/7", READ_ONLY, 2);
    assertGetRequestsForToken("/posts/7", OAUTH_DENIED, 2);
    assertGetRequests("/posts/99", TestSupport.TOKEN, 2);
    assertGetRequests(encodedPath, TestSupport.TOKEN, 2);
    assertGetRequests("/posts/9", TestSupport.TOKEN, 4);
    for (String path : List.of("/posts/8", "/posts/99", encodedPath, "/posts/9")) {
      assertNoQuery(path);
    }
    assertNoQuery("/posts/7");
    server.verify(0, postRequestedFor(anyUrl()));
    server.verify(0, patchRequestedFor(anyUrl()));
    assertNoPublicationRequests();
    server.verify(14, anyRequestedFor(anyUrl()));
  }

  @Test
  @Tag("RES-413")
  void createCreatesDraftFromIdeaIdAndUnwrapsPostEnvelope() throws Exception {
    String payload = "{\"idea_id\":42}";
    server.stubFor(post(urlEqualTo("/posts"))
        .withRequestBody(equalTo(payload))
        .willReturn(aResponse().withStatus(200).withBody("{\"post\":" + DRAFT_POST + "}")));
    Map<String, Object> attrs = TestSupport.map("idea_id", 42);
    Map<String, Object> snapshot = new LinkedHashMap<>(attrs);
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        JsonNode post = async
            ? await(client.posts().createAsync(attrs))
            : client.posts().create(attrs);
        assertJson(DRAFT_POST, post);
        assertNull(post.get("post"));
        assertEquals("draft", post.get("state").asText());
        assertEquals(7, post.get("id").asInt());
      }
    }
    assertEquals(snapshot, attrs);
    server.verify(2, postRequestedFor(urlEqualTo("/posts"))
        .withRequestBody(equalTo(payload))
        .withHeader("Authorization", equalTo("Bearer " + TestSupport.TOKEN))
        .withHeader("Content-Type", equalTo("application/json")));
    assertNoQuery("/posts");
    server.verify(0, getRequestedFor(anyUrl()));
    server.verify(0, patchRequestedFor(anyUrl()));
    assertNoPublicationRequests();
    server.verify(2, anyRequestedFor(anyUrl()));
  }

  @Test
  @Tag("RES-414")
  void createRejectsDuplicatesValidatesAttributesEnforcesPermissionsAndAppliesWriteRetries()
      throws Exception {
    String conflictPayload = "{\"idea_id\":42}";
    String createdPayload = "{\"idea_id\":57}";
    String createdPost =
        DRAFT_POST.replace("\"id\":7", "\"id\":10").replace("\"idea_id\":42", "\"idea_id\":57");
    server.stubFor(post(urlEqualTo("/posts"))
        .withRequestBody(equalTo(conflictPayload))
        .willReturn(aResponse().withStatus(409).withBody(CONFLICT)));
    for (String invalidPayload : List.of(
        "{}", "{\"idea_id\":\"03\"}", "{\"idea_id\":43,\"title\":\"New\"}")) {
      server.stubFor(post(urlEqualTo("/posts"))
          .withRequestBody(equalTo(invalidPayload))
          .willReturn(aResponse().withStatus(422).withBody(INVALID_RECORD)));
    }
    server.stubFor(post(urlEqualTo("/posts"))
        .withRequestBody(equalTo("{\"idea_id\":44}"))
        .withHeader("Authorization", equalTo("Bearer " + READ_ONLY))
        .willReturn(aResponse().withStatus(403).withBody(READ_ONLY_ERROR)));
    server.stubFor(post(urlEqualTo("/posts"))
        .withRequestBody(equalTo("{\"idea_id\":45}"))
        .withHeader("Authorization", equalTo("Bearer " + OAUTH_DENIED))
        .willReturn(aResponse().withStatus(403).withBody(FORBIDDEN)));
    String retryScenario = "posts-create-429";
    server.stubFor(post(urlEqualTo("/posts"))
        .withRequestBody(equalTo(createdPayload))
        .inScenario(retryScenario)
        .whenScenarioStateIs(STARTED)
        .willSetStateTo("sync-success")
        .willReturn(aResponse().withStatus(429).withBody(RATE_LIMITED)));
    server.stubFor(post(urlEqualTo("/posts"))
        .withRequestBody(equalTo(createdPayload))
        .inScenario(retryScenario)
        .whenScenarioStateIs("sync-success")
        .willSetStateTo("async-rate")
        .willReturn(aResponse().withStatus(200).withBody("{\"post\":" + createdPost + "}")));
    server.stubFor(post(urlEqualTo("/posts"))
        .withRequestBody(equalTo(createdPayload))
        .inScenario(retryScenario)
        .whenScenarioStateIs("async-rate")
        .willSetStateTo("async-success")
        .willReturn(aResponse().withStatus(429).withBody(RATE_LIMITED)));
    server.stubFor(post(urlEqualTo("/posts"))
        .withRequestBody(equalTo(createdPayload))
        .inScenario(retryScenario)
        .whenScenarioStateIs("async-success")
        .willReturn(aResponse().withStatus(200).withBody("{\"post\":" + createdPost + "}")));
    server.stubFor(post(urlEqualTo("/posts"))
        .withRequestBody(equalTo("{\"idea_id\":58}"))
        .willReturn(aResponse().withStatus(503).withBody(UNAVAILABLE)));
    TestSupport.RecordingPause pause = new TestSupport.RecordingPause();
    try (GistClient client = client();
        GistClient readOnly = client(READ_ONLY, 0, pause);
        GistClient oauth = client(OAUTH_DENIED, 0, pause);
        GistClient retrying = client(TestSupport.TOKEN, 2, pause)) {
      for (boolean async : new boolean[] {false, true}) {
        Map<String, Object> attrs = TestSupport.map("idea_id", 42);
        Map<String, Object> snapshot = new LinkedHashMap<>(attrs);
        Throwable conflictFailure = callFailure(
            async,
            () -> retrying.posts().create(attrs),
            () -> retrying.posts().createAsync(attrs));
        ApiError conflictError = assertInstanceOf(ApiError.class, conflictFailure);
        assertApiError(
            conflictFailure, ApiError.class, 409, "not_valid",
            "Feedback changed or already exists", CONFLICT);
        assertEquals(1, conflictError.getErrors().size());
        assertEquals("post", conflictError.getErrors().get(0).get("field").asText());
        assertTrue(conflictError.getErrors().get(0).get("value").isNull());
        assertEquals(snapshot, attrs);
        assertTrue(pause.delays.isEmpty());
        assertNoSecrets(conflictFailure.getMessage(), TestSupport.TOKEN);

        for (Map<String, Object> invalid : List.of(
            TestSupport.map(),
            TestSupport.map("idea_id", "03"),
            TestSupport.map("idea_id", 43, "title", "New"))) {
          Throwable invalidFailure = callFailure(
              async,
              () -> retrying.posts().create(invalid),
              () -> retrying.posts().createAsync(invalid));
          assertApiError(
              invalidFailure, UnprocessableEntityError.class, 422, "invalid_record",
              "Invalid Feedback parameters", INVALID_RECORD);
        }
        assertTrue(pause.delays.isEmpty());

        Map<String, Object> readonlyAttrs = TestSupport.map("idea_id", 44);
        Throwable readonlyFailure = callFailure(
            async,
            () -> readOnly.posts().create(readonlyAttrs),
            () -> readOnly.posts().createAsync(readonlyAttrs));
        assertApiError(
            readonlyFailure, PermissionError.class, 403, "action_forbidden",
            "This API key is read only", READ_ONLY_ERROR);
        assertNoSecrets(readonlyFailure.getMessage(), READ_ONLY);

        Map<String, Object> oauthAttrs = TestSupport.map("idea_id", 45);
        Throwable oauthFailure = callFailure(
            async,
            () -> oauth.posts().create(oauthAttrs),
            () -> oauth.posts().createAsync(oauthAttrs));
        assertApiError(
            oauthFailure, PermissionError.class, 403, "action_forbidden",
            "Feedback access denied", FORBIDDEN);
        assertNoSecrets(oauthFailure.getMessage(), OAUTH_DENIED);

        pause.clear();
        Map<String, Object> retryAttrs = TestSupport.map("idea_id", 57);
        JsonNode created = async
            ? await(retrying.posts().createAsync(retryAttrs))
            : retrying.posts().create(retryAttrs);
        assertJson(createdPost, created);
        assertEquals(1, pause.delays.size());
        assertEquals(Duration.ofSeconds(1), pause.delays.get(0));
        pause.clear();

        Map<String, Object> failedAttrs = TestSupport.map("idea_id", 58);
        Throwable failedFailure = callFailure(
            async,
            () -> retrying.posts().create(failedAttrs),
            () -> retrying.posts().createAsync(failedAttrs));
        ServerError failedError = assertInstanceOf(ServerError.class, failedFailure);
        assertEquals(Integer.valueOf(503), failedError.getStatus());
        assertEquals("Unavailable", failedError.getMessage());
        assertTrue(pause.delays.isEmpty());
        assertNoSecrets(failedError.getMessage(), TestSupport.TOKEN);

        assertNoSecrets(client.toString(), TestSupport.TOKEN, READ_ONLY, OAUTH_DENIED);
        assertNoSecrets(client.posts().toString(), TestSupport.TOKEN, READ_ONLY, OAUTH_DENIED);
      }
      assertTrue(pause.delays.isEmpty());
    }
    for (boolean async : new boolean[] {false, true}) {
      TestSupport.RecordingPause timeoutPause = new TestSupport.RecordingPause();
      try (LocalHttpFixture fixture = LocalHttpFixture.stallHeaders()) {
        try (GistClient timeoutClient =
            TestSupport.clientBuilder(fixture.baseUrl(), 2, timeoutPause)
                .readTimeout(Duration.ofMillis(150))
                .build()) {
          Map<String, Object> attrs = TestSupport.map("idea_id", 59);
          Throwable timeoutFailure = callFailure(
              async,
              () -> timeoutClient.posts().create(attrs),
              () -> timeoutClient.posts().createAsync(attrs));
          ConnectionError timeoutError = assertInstanceOf(ConnectionError.class, timeoutFailure);
          assertNotNull(timeoutError.getCause());
          assertTrue(
              hasCause(timeoutError, SocketTimeoutException.class),
              String.valueOf(timeoutError.getCause()));
          assertNoSecrets(timeoutError.getMessage(), TestSupport.TOKEN);
          assertTrue(timeoutPause.delays.isEmpty());
        }
        assertEquals(1, fixture.connectionCount());
        assertEquals(1, fixture.requests().size());
        assertTrue(fixture.requests().get(0).startsWith("POST /posts "));
      }
    }
    server.verify(2, postRequestedFor(urlEqualTo("/posts"))
        .withRequestBody(equalTo(conflictPayload))
        .withHeader("Content-Type", equalTo("application/json")));
    for (String invalidPayload : List.of(
        "{}", "{\"idea_id\":\"03\"}", "{\"idea_id\":43,\"title\":\"New\"}")) {
      assertWriteRequest(true, "/posts", invalidPayload);
    }
    server.verify(2, postRequestedFor(urlEqualTo("/posts"))
        .withRequestBody(equalTo("{\"idea_id\":44}"))
        .withHeader("Authorization", equalTo("Bearer " + READ_ONLY))
        .withHeader("Content-Type", equalTo("application/json")));
    server.verify(2, postRequestedFor(urlEqualTo("/posts"))
        .withRequestBody(equalTo("{\"idea_id\":45}"))
        .withHeader("Authorization", equalTo("Bearer " + OAUTH_DENIED))
        .withHeader("Content-Type", equalTo("application/json")));
    server.verify(4, postRequestedFor(urlEqualTo("/posts"))
        .withRequestBody(equalTo(createdPayload))
        .withHeader("Content-Type", equalTo("application/json")));
    assertWriteRequest(true, "/posts", "{\"idea_id\":58}");
    assertNoQuery("/posts");
    server.verify(0, getRequestedFor(anyUrl()));
    server.verify(0, patchRequestedFor(anyUrl()));
    assertNoPublicationRequests();
    server.verify(18, anyRequestedFor(anyUrl()));
  }

  @Test
  @Tag("RES-415")
  void updateReplacesFullVersionedDraftAndUnwrapsPostEnvelope() throws Exception {
    String payload =
        "{\"title\":\"Export filtered reports\","
            + "\"body_html\":\"<p>Download the selected rows.</p>\","
            + "\"board_id\":3,\"assignee_id\":5,\"version\":2}";
    server.stubFor(patch(urlEqualTo("/posts/7"))
        .withRequestBody(equalTo(payload))
        .willReturn(aResponse().withStatus(200).withBody(
            "{\"post\":" + UPDATED_DRAFT_POST + "}")));
    Map<String, Object> attrs = TestSupport.map(
        "title", "Export filtered reports",
        "body_html", "<p>Download the selected rows.</p>",
        "board_id", 3,
        "assignee_id", 5,
        "version", 2);
    Map<String, Object> snapshot = new LinkedHashMap<>(attrs);
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        JsonNode post = async
            ? await(client.posts().updateAsync(7, attrs))
            : client.posts().update(7, attrs);
        assertJson(UPDATED_DRAFT_POST, post);
        assertNull(post.get("post"));
        assertEquals(3, post.get("version").asInt());
        assertEquals("Export filtered reports", post.get("draft").get("title").asText());
        assertEquals(
            "<p>Download the selected rows.</p>",
            post.get("draft").get("body_html").asText());
        assertEquals(3, post.get("draft").get("board_id").asInt());
        assertEquals(5, post.get("draft").get("assignee_id").asInt());
      }
    }
    assertEquals(snapshot, attrs);
    server.verify(2, patchRequestedFor(urlEqualTo("/posts/7"))
        .withRequestBody(equalTo(payload))
        .withHeader("Authorization", equalTo("Bearer " + TestSupport.TOKEN))
        .withHeader("Content-Type", equalTo("application/json")));
    assertNoQuery("/posts/7");
    server.verify(0, getRequestedFor(anyUrl()));
    server.verify(0, postRequestedFor(anyUrl()));
    assertNoPublicationRequests();
    server.verify(2, anyRequestedFor(anyUrl()));
  }

  @Test
  @Tag("RES-416")
  void updatePreservesExplicitNullsRejectsPartialOrStaleDraftsAndAppliesRetries()
      throws Exception {
    String payload =
        "{\"title\":\"Export filtered reports\","
            + "\"body_html\":\"<p>Download the selected rows.</p>\","
            + "\"board_id\":null,\"assignee_id\":null,\"version\":3}";
    String badVersionPayload = payload.replace("\"version\":3", "\"version\":\"3\"");
    String withExtraPayload = payload.replace("\"version\":3", "\"version\":3,\"extra\":true");
    String stalePayload = payload.replace("\"version\":3", "\"version\":1");
    String permissionPayload = payload.replace("\"version\":3", "\"version\":5");
    String retriedPost = NULL_DRAFT_POST.replace("\"id\":7", "\"id\":8");
    server.stubFor(patch(urlEqualTo("/posts/7"))
        .withRequestBody(equalTo(payload))
        .willReturn(aResponse().withStatus(200).withBody(
            "{\"post\":" + NULL_DRAFT_POST + "}")));
    server.stubFor(patch(urlEqualTo("/posts/p%2F1%20%2B%40%2Ev1"))
        .withRequestBody(equalTo(payload))
        .willReturn(aResponse().withStatus(422).withBody(INVALID_RECORD)));
    server.stubFor(patch(urlEqualTo("/posts/7"))
        .withRequestBody(equalTo("{\"title\":\"Only title\"}"))
        .willReturn(aResponse().withStatus(422).withBody(INVALID_RECORD)));
    server.stubFor(patch(urlEqualTo("/posts/7"))
        .withRequestBody(equalTo(badVersionPayload))
        .willReturn(aResponse().withStatus(422).withBody(INVALID_RECORD)));
    server.stubFor(patch(urlEqualTo("/posts/7"))
        .withRequestBody(equalTo(withExtraPayload))
        .willReturn(aResponse().withStatus(422).withBody(INVALID_RECORD)));
    server.stubFor(patch(urlEqualTo("/posts/7"))
        .withRequestBody(equalTo(stalePayload))
        .willReturn(aResponse().withStatus(409).withBody(CONFLICT)));
    server.stubFor(patch(urlEqualTo("/posts/7"))
        .withRequestBody(equalTo(permissionPayload))
        .withHeader("Authorization", equalTo("Bearer " + READ_ONLY))
        .willReturn(aResponse().withStatus(403).withBody(READ_ONLY_ERROR)));
    server.stubFor(patch(urlEqualTo("/posts/7"))
        .withRequestBody(equalTo(permissionPayload))
        .withHeader("Authorization", equalTo("Bearer " + OAUTH_DENIED))
        .willReturn(aResponse().withStatus(403).withBody(FORBIDDEN)));
    server.stubFor(patch(urlEqualTo("/posts/99"))
        .withRequestBody(equalTo(stalePayload))
        .willReturn(aResponse().withStatus(404).withBody(NOT_FOUND)));
    String retryScenario = "posts-update-429";
    server.stubFor(patch(urlEqualTo("/posts/8"))
        .withRequestBody(equalTo(payload))
        .inScenario(retryScenario)
        .whenScenarioStateIs(STARTED)
        .willSetStateTo("sync-success")
        .willReturn(aResponse().withStatus(429).withBody(RATE_LIMITED)));
    server.stubFor(patch(urlEqualTo("/posts/8"))
        .withRequestBody(equalTo(payload))
        .inScenario(retryScenario)
        .whenScenarioStateIs("sync-success")
        .willSetStateTo("async-rate")
        .willReturn(aResponse().withStatus(200).withBody("{\"post\":" + retriedPost + "}")));
    server.stubFor(patch(urlEqualTo("/posts/8"))
        .withRequestBody(equalTo(payload))
        .inScenario(retryScenario)
        .whenScenarioStateIs("async-rate")
        .willSetStateTo("async-success")
        .willReturn(aResponse().withStatus(429).withBody(RATE_LIMITED)));
    server.stubFor(patch(urlEqualTo("/posts/8"))
        .withRequestBody(equalTo(payload))
        .inScenario(retryScenario)
        .whenScenarioStateIs("async-success")
        .willReturn(aResponse().withStatus(200).withBody("{\"post\":" + retriedPost + "}")));
    server.stubFor(patch(urlEqualTo("/posts/9"))
        .withRequestBody(equalTo(payload))
        .willReturn(aResponse().withStatus(503).withBody(UNAVAILABLE)));
    Map<String, Object> attrs = new LinkedHashMap<>();
    attrs.put("title", "Export filtered reports");
    attrs.put("body_html", "<p>Download the selected rows.</p>");
    attrs.put("board_id", null);
    attrs.put("assignee_id", null);
    attrs.put("version", 3);
    TestSupport.RecordingPause pause = new TestSupport.RecordingPause();
    try (GistClient client = client();
        GistClient readOnly = client(READ_ONLY, 0, pause);
        GistClient oauth = client(OAUTH_DENIED, 0, pause);
        GistClient retrying = client(TestSupport.TOKEN, 2, pause)) {
      for (boolean async : new boolean[] {false, true}) {
        for (Object invalid : new Object[] {null, "", " "}) {
          assertLocalFailure(
              async,
              () -> client.posts().update(invalid, attrs),
              () -> client.posts().updateAsync(invalid, attrs),
              "id is required");
        }
        for (String invalid : new String[] {".", ".."}) {
          assertLocalFailure(
              async,
              () -> client.posts().update(invalid, attrs),
              () -> client.posts().updateAsync(invalid, attrs),
              "id is invalid");
        }

        Map<String, Object> snapshot = new LinkedHashMap<>(attrs);
        JsonNode post = async
            ? await(client.posts().updateAsync(7, attrs))
            : client.posts().update(7, attrs);
        assertJson(NULL_DRAFT_POST, post);
        assertEquals(4, post.get("version").asInt());
        assertTrue(post.get("draft").get("board_id").isNull());
        assertTrue(post.get("draft").get("assignee_id").isNull());
        assertEquals(snapshot, attrs);
        assertEquals(5, attrs.size());
        assertTrue(attrs.containsKey("board_id"));
        assertTrue(attrs.containsKey("assignee_id"));
        assertNull(attrs.get("board_id"));
        assertNull(attrs.get("assignee_id"));

        Throwable encoded = callFailure(
            async,
            () -> client.posts().update("p/1 +@.v1", attrs),
            () -> client.posts().updateAsync("p/1 +@.v1", attrs));
        assertApiError(
            encoded, UnprocessableEntityError.class, 422, "invalid_record",
            "Invalid Feedback parameters", INVALID_RECORD);

        Throwable partial = callFailure(
            async,
            () -> client.posts().update(7, TestSupport.map("title", "Only title")),
            () -> client.posts().updateAsync(7, TestSupport.map("title", "Only title")));
        assertApiError(
            partial, UnprocessableEntityError.class, 422, "invalid_record",
            "Invalid Feedback parameters", INVALID_RECORD);

        Map<String, Object> badVersion = new LinkedHashMap<>(attrs);
        badVersion.put("version", "3");
        Throwable badVersionFailure = callFailure(
            async,
            () -> client.posts().update(7, badVersion),
            () -> client.posts().updateAsync(7, badVersion));
        assertApiError(
            badVersionFailure, UnprocessableEntityError.class, 422, "invalid_record",
            "Invalid Feedback parameters", INVALID_RECORD);

        Map<String, Object> withExtra = new LinkedHashMap<>(attrs);
        withExtra.put("extra", true);
        Throwable extraFailure = callFailure(
            async,
            () -> client.posts().update(7, withExtra),
            () -> client.posts().updateAsync(7, withExtra));
        assertApiError(
            extraFailure, UnprocessableEntityError.class, 422, "invalid_record",
            "Invalid Feedback parameters", INVALID_RECORD);

        Map<String, Object> stale = new LinkedHashMap<>(attrs);
        stale.put("version", 1);
        Throwable conflictFailure = callFailure(
            async,
            () -> retrying.posts().update(7, stale),
            () -> retrying.posts().updateAsync(7, stale));
        ApiError conflictError = assertInstanceOf(ApiError.class, conflictFailure);
        assertApiError(
            conflictFailure, ApiError.class, 409, "not_valid",
            "Feedback changed or already exists", CONFLICT);
        assertEquals(1, conflictError.getErrors().size());
        assertEquals("post", conflictError.getErrors().get(0).get("field").asText());
        assertTrue(conflictError.getErrors().get(0).get("value").isNull());
        assertNoSecrets(conflictFailure.getMessage(), TestSupport.TOKEN);
        assertTrue(pause.delays.isEmpty());

        Map<String, Object> permission = new LinkedHashMap<>(attrs);
        permission.put("version", 5);
        Throwable readonlyFailure = callFailure(
            async,
            () -> readOnly.posts().update(7, permission),
            () -> readOnly.posts().updateAsync(7, permission));
        assertApiError(
            readonlyFailure, PermissionError.class, 403, "action_forbidden",
            "This API key is read only", READ_ONLY_ERROR);
        assertNoSecrets(readonlyFailure.getMessage(), READ_ONLY);

        Throwable oauthFailure = callFailure(
            async,
            () -> oauth.posts().update(7, permission),
            () -> oauth.posts().updateAsync(7, permission));
        assertApiError(
            oauthFailure, PermissionError.class, 403, "action_forbidden",
            "Feedback access denied", FORBIDDEN);
        assertNoSecrets(oauthFailure.getMessage(), OAUTH_DENIED);

        Throwable missing = callFailure(
            async,
            () -> client.posts().update(99, stale),
            () -> client.posts().updateAsync(99, stale));
        NotFoundError notFound = assertInstanceOf(NotFoundError.class, missing);
        assertApiError(
            missing, NotFoundError.class, 404, "not_found",
            "Couldn't find Post", NOT_FOUND);
        assertTrue(notFound.getErrors().get(0).get("field").isNull());
        assertTrue(notFound.getErrors().get(0).get("value").isNull());
        assertNoSecrets(missing.getMessage(), TestSupport.TOKEN);

        pause.clear();
        JsonNode retried = async
            ? await(retrying.posts().updateAsync(8, attrs))
            : retrying.posts().update(8, attrs);
        assertJson(retriedPost, retried);
        assertEquals(8, retried.get("id").asInt());
        assertEquals(1, pause.delays.size());
        assertEquals(Duration.ofSeconds(1), pause.delays.get(0));
        pause.clear();

        Throwable failedFailure = callFailure(
            async,
            () -> retrying.posts().update(9, attrs),
            () -> retrying.posts().updateAsync(9, attrs));
        ServerError failedError = assertInstanceOf(ServerError.class, failedFailure);
        assertEquals(Integer.valueOf(503), failedError.getStatus());
        assertEquals("Unavailable", failedError.getMessage());
        assertTrue(pause.delays.isEmpty());

        for (GistClient instance : List.of(client, readOnly, oauth, retrying)) {
          assertNoSecrets(instance.toString(), TestSupport.TOKEN, READ_ONLY, OAUTH_DENIED);
          assertNoSecrets(
              instance.posts().toString(), TestSupport.TOKEN, READ_ONLY, OAUTH_DENIED);
        }
      }
      assertTrue(pause.delays.isEmpty());
    }
    for (boolean async : new boolean[] {false, true}) {
      TestSupport.RecordingPause timeoutPause = new TestSupport.RecordingPause();
      try (LocalHttpFixture fixture = LocalHttpFixture.stallHeaders()) {
        try (GistClient timeoutClient =
            TestSupport.clientBuilder(fixture.baseUrl(), 2, timeoutPause)
                .readTimeout(Duration.ofMillis(150))
                .build()) {
          Throwable timeoutFailure = callFailure(
              async,
              () -> timeoutClient.posts().update(10, attrs),
              () -> timeoutClient.posts().updateAsync(10, attrs));
          ConnectionError timeoutError = assertInstanceOf(ConnectionError.class, timeoutFailure);
          assertNotNull(timeoutError.getCause());
          assertTrue(
              hasCause(timeoutError, SocketTimeoutException.class),
              String.valueOf(timeoutError.getCause()));
          assertNoSecrets(timeoutError.getMessage(), TestSupport.TOKEN);
          assertTrue(timeoutPause.delays.isEmpty());
        }
        assertEquals(1, fixture.connectionCount());
        assertEquals(1, fixture.requests().size());
        assertTrue(fixture.requests().get(0).startsWith("PATCH /posts/10 "));
      }
    }
    server.verify(14, patchRequestedFor(urlEqualTo("/posts/7")));
    server.verify(2, patchRequestedFor(urlEqualTo("/posts/p%2F1%20%2B%40%2Ev1"))
        .withRequestBody(equalTo(payload)));
    server.verify(2, patchRequestedFor(urlEqualTo("/posts/7"))
        .withRequestBody(equalTo("{\"title\":\"Only title\"}")));
    server.verify(2, patchRequestedFor(urlEqualTo("/posts/7"))
        .withRequestBody(equalTo(badVersionPayload)));
    server.verify(2, patchRequestedFor(urlEqualTo("/posts/7"))
        .withRequestBody(equalTo(withExtraPayload)));
    server.verify(2, patchRequestedFor(urlEqualTo("/posts/7"))
        .withRequestBody(equalTo(stalePayload)));
    server.verify(2, patchRequestedFor(urlEqualTo("/posts/7"))
        .withRequestBody(equalTo(permissionPayload))
        .withHeader("Authorization", equalTo("Bearer " + READ_ONLY)));
    server.verify(2, patchRequestedFor(urlEqualTo("/posts/7"))
        .withRequestBody(equalTo(permissionPayload))
        .withHeader("Authorization", equalTo("Bearer " + OAUTH_DENIED)));
    server.verify(2, patchRequestedFor(urlEqualTo("/posts/99"))
        .withRequestBody(equalTo(stalePayload)));
    server.verify(4, patchRequestedFor(urlEqualTo("/posts/8"))
        .withRequestBody(equalTo(payload)));
    server.verify(2, patchRequestedFor(urlEqualTo("/posts/9"))
        .withRequestBody(equalTo(payload)));
    assertNoQuery("/posts/7");
    assertNoQuery("/posts/99");
    server.verify(0, getRequestedFor(anyUrl()));
    server.verify(0, postRequestedFor(anyUrl()));
    assertNoPublicationRequests();
    server.verify(24, anyRequestedFor(anyUrl()));
  }

  @Test
  @Tag("RES-417")
  void previewPostsVersionedStatusAndUnwrapsReviewWithoutPublishing() throws Exception {
    String path = "/posts/7/preview";
    String payload = "{\"version\":2,\"status\":\"planned\"}";
    server.stubFor(post(urlEqualTo(path))
        .withRequestBody(equalTo(payload))
        .willReturn(aResponse().withStatus(200).withBody(
            "{\"preview\":" + POST_PREVIEW + ",\"extra\":\"ignored\"}")));
    Map<String, Object> attrs = TestSupport.map("version", 2, "status", "planned");
    Map<String, Object> snapshot = new LinkedHashMap<>(attrs);
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        JsonNode preview = async
            ? await(client.posts().previewAsync(7, attrs))
            : client.posts().preview(7, attrs);
        assertJson(POST_PREVIEW, preview);
        assertNull(preview.get("preview"));
        assertNull(preview.get("extra"));
        assertEquals("post-review-token-7", preview.get("review").asText());
        assertJson(DRAFT_POST, preview.get("post"));
        assertEquals("planned", preview.get("status").asText());
        assertEquals("open", preview.get("idea_status").asText());
        assertEquals(0, preview.get("images").asInt());
        assertEquals(0, preview.get("names").size());
        assertTrue(preview.get("audience").get("ideas_on").asBoolean());
        assertFalse(preview.get("audience").get("site_live").asBoolean());
      }
    }
    assertEquals(snapshot, attrs);
    assertEquals(2, attrs.size());
    server.verify(2, postRequestedFor(urlEqualTo(path))
        .withRequestBody(equalTo(payload))
        .withHeader("Authorization", equalTo("Bearer " + TestSupport.TOKEN))
        .withHeader("Content-Type", equalTo("application/json")));
    assertPublicationOnly("preview", 2);
  }

  @Test
  @Tag("RES-418")
  void previewValidatesIdsEncodesPathsEnforcesPermissionsAndRetriesWrites() throws Exception {
    String path = "/posts/7/preview";
    String encodedPath = "/posts/p%2F1%20%2B%40%2Ev1/preview";
    String previewPayload = "{\"version\":2,\"status\":\"planned\"}";
    server.stubFor(post(urlEqualTo(encodedPath))
        .withRequestBody(equalTo(previewPayload))
        .willReturn(aResponse().withStatus(422).withBody(INVALID_RECORD)));
    List<String> invalidPayloads = List.of(
        "{\"status\":\"planned\"}",
        "{\"version\":\"2\",\"status\":\"planned\"}",
        "{\"version\":2,\"status\":\"planned\",\"review\":\"post-review-token-7\"}",
        "{\"version\":2,\"status\":\"blocked\"}");
    for (String invalidPayload : invalidPayloads) {
      server.stubFor(post(urlEqualTo(path))
          .withRequestBody(equalTo(invalidPayload))
          .willReturn(aResponse().withStatus(422).withBody(INVALID_RECORD)));
    }
    String stalePayload = "{\"version\":1,\"status\":\"planned\"}";
    server.stubFor(post(urlEqualTo(path))
        .withRequestBody(equalTo(stalePayload))
        .willReturn(aResponse().withStatus(409).withBody(CONFLICT)));
    server.stubFor(post(urlEqualTo("/posts/99/preview"))
        .withRequestBody(equalTo(previewPayload))
        .willReturn(aResponse().withStatus(404).withBody(NOT_FOUND)));
    String permissionPayload = "{\"version\":5,\"status\":\"planned\"}";
    server.stubFor(post(urlEqualTo(path))
        .withRequestBody(equalTo(permissionPayload))
        .withHeader("Authorization", equalTo("Bearer " + READ_ONLY))
        .willReturn(aResponse().withStatus(403).withBody(READ_ONLY_ERROR)));
    server.stubFor(post(urlEqualTo(path))
        .withRequestBody(equalTo(permissionPayload))
        .withHeader("Authorization", equalTo("Bearer " + OAUTH_DENIED))
        .willReturn(aResponse().withStatus(403).withBody(FORBIDDEN)));
    String retryPayload = "{\"version\":6,\"status\":\"planned\"}";
    String retryScenario = "posts-preview-429";
    server.stubFor(post(urlEqualTo(path))
        .withRequestBody(equalTo(retryPayload))
        .inScenario(retryScenario)
        .whenScenarioStateIs(STARTED)
        .willSetStateTo("sync-success")
        .willReturn(aResponse().withStatus(429).withBody(RATE_LIMITED)));
    server.stubFor(post(urlEqualTo(path))
        .withRequestBody(equalTo(retryPayload))
        .inScenario(retryScenario)
        .whenScenarioStateIs("sync-success")
        .willSetStateTo("async-rate")
        .willReturn(aResponse().withStatus(200).withBody("{\"preview\":" + POST_PREVIEW + "}")));
    server.stubFor(post(urlEqualTo(path))
        .withRequestBody(equalTo(retryPayload))
        .inScenario(retryScenario)
        .whenScenarioStateIs("async-rate")
        .willSetStateTo("async-success")
        .willReturn(aResponse().withStatus(429).withBody(RATE_LIMITED)));
    server.stubFor(post(urlEqualTo(path))
        .withRequestBody(equalTo(retryPayload))
        .inScenario(retryScenario)
        .whenScenarioStateIs("async-success")
        .willReturn(aResponse().withStatus(200).withBody("{\"preview\":" + POST_PREVIEW + "}")));
    String failPayload = "{\"version\":7,\"status\":\"planned\"}";
    server.stubFor(post(urlEqualTo(path))
        .withRequestBody(equalTo(failPayload))
        .willReturn(aResponse().withStatus(503).withBody(UNAVAILABLE)));
    Map<String, Object> baseAttrs = TestSupport.map("version", 2, "status", "planned");
    Map<String, Object> invalidMissingVersion = TestSupport.map("status", "planned");
    Map<String, Object> invalidStringVersion = TestSupport.map("version", "2", "status", "planned");
    Map<String, Object> invalidExtraReview = TestSupport.map(
        "version", 2, "status", "planned", "review", "post-review-token-7");
    Map<String, Object> invalidStatus = TestSupport.map("version", 2, "status", "blocked");
    Map<String, Object> staleAttrs = TestSupport.map("version", 1, "status", "planned");
    Map<String, Object> permissionAttrs = TestSupport.map("version", 5, "status", "planned");
    Map<String, Object> retryAttrs = TestSupport.map("version", 6, "status", "planned");
    Map<String, Object> failAttrs = TestSupport.map("version", 7, "status", "planned");
    TestSupport.RecordingPause pause = new TestSupport.RecordingPause();
    try (GistClient client = client();
        GistClient readOnly = client(READ_ONLY, 0, pause);
        GistClient oauth = client(OAUTH_DENIED, 0, pause);
        GistClient retrying = client(TestSupport.TOKEN, 2, pause)) {
      for (boolean async : new boolean[] {false, true}) {
        for (Object invalid : new Object[] {null, "", " "}) {
          assertLocalFailure(
              async,
              () -> client.posts().preview(invalid, baseAttrs),
              () -> client.posts().previewAsync(invalid, baseAttrs),
              "id is required");
        }
        for (String invalid : new String[] {".", ".."}) {
          assertLocalFailure(
              async,
              () -> client.posts().preview(invalid, baseAttrs),
              () -> client.posts().previewAsync(invalid, baseAttrs),
              "id is invalid");
        }

        Throwable encoded = callFailure(
            async,
            () -> client.posts().preview("p/1 +@.v1", baseAttrs),
            () -> client.posts().previewAsync("p/1 +@.v1", baseAttrs));
        assertApiError(
            encoded, UnprocessableEntityError.class, 422, "invalid_record",
            "Invalid Feedback parameters", INVALID_RECORD);

        for (Map<String, Object> invalid : List.of(
            invalidMissingVersion, invalidStringVersion, invalidExtraReview, invalidStatus)) {
          Throwable failure = callFailure(
              async,
              () -> client.posts().preview(7, invalid),
              () -> client.posts().previewAsync(7, invalid));
          assertApiError(
              failure, UnprocessableEntityError.class, 422, "invalid_record",
              "Invalid Feedback parameters", INVALID_RECORD);
        }

        Throwable stale = callFailure(
            async,
            () -> retrying.posts().preview(7, staleAttrs),
            () -> retrying.posts().previewAsync(7, staleAttrs));
        ApiError staleError = assertInstanceOf(ApiError.class, stale);
        assertApiError(
            stale, ApiError.class, 409, "not_valid",
            "Feedback changed or already exists", CONFLICT);
        assertEquals(1, staleError.getErrors().size());
        assertEquals("post", staleError.getErrors().get(0).get("field").asText());
        assertTrue(staleError.getErrors().get(0).get("value").isNull());
        assertTrue(pause.delays.isEmpty());
        assertNoSecrets(stale.getMessage(), TestSupport.TOKEN);

        Throwable missing = callFailure(
            async,
            () -> client.posts().preview(99, baseAttrs),
            () -> client.posts().previewAsync(99, baseAttrs));
        NotFoundError notFound = assertInstanceOf(NotFoundError.class, missing);
        assertApiError(
            missing, NotFoundError.class, 404, "not_found",
            "Couldn't find Post", NOT_FOUND);
        assertTrue(notFound.getErrors().get(0).get("field").isNull());
        assertTrue(notFound.getErrors().get(0).get("value").isNull());

        Throwable readonlyFailure = callFailure(
            async,
            () -> readOnly.posts().preview(7, permissionAttrs),
            () -> readOnly.posts().previewAsync(7, permissionAttrs));
        assertApiError(
            readonlyFailure, PermissionError.class, 403, "action_forbidden",
            "This API key is read only", READ_ONLY_ERROR);
        assertNoSecrets(readonlyFailure.getMessage(), READ_ONLY);

        Throwable oauthFailure = callFailure(
            async,
            () -> oauth.posts().preview(7, permissionAttrs),
            () -> oauth.posts().previewAsync(7, permissionAttrs));
        assertApiError(
            oauthFailure, PermissionError.class, 403, "action_forbidden",
            "Feedback access denied", FORBIDDEN);
        assertNoSecrets(oauthFailure.getMessage(), OAUTH_DENIED);

        pause.clear();
        JsonNode retried = async
            ? await(retrying.posts().previewAsync(7, retryAttrs))
            : retrying.posts().preview(7, retryAttrs);
        assertJson(POST_PREVIEW, retried);
        assertEquals(1, pause.delays.size());
        assertEquals(Duration.ofSeconds(1), pause.delays.get(0));
        pause.clear();

        Throwable failedFailure = callFailure(
            async,
            () -> retrying.posts().preview(7, failAttrs),
            () -> retrying.posts().previewAsync(7, failAttrs));
        ServerError failedError = assertInstanceOf(ServerError.class, failedFailure);
        assertEquals(Integer.valueOf(503), failedError.getStatus());
        assertEquals("Unavailable", failedError.getMessage());
        assertTrue(pause.delays.isEmpty());
        assertNoSecrets(failedError.getMessage(), TestSupport.TOKEN);
      }
      assertTrue(pause.delays.isEmpty());
      for (GistClient instance : List.of(client, readOnly, oauth, retrying)) {
        assertNoSecrets(instance.toString(), TestSupport.TOKEN, READ_ONLY, OAUTH_DENIED);
        assertNoSecrets(instance.posts().toString(), TestSupport.TOKEN, READ_ONLY, OAUTH_DENIED);
      }
    }
    Map<String, Object> timeoutAttrs = TestSupport.map("version", 8, "status", "planned");
    for (boolean async : new boolean[] {false, true}) {
      TestSupport.RecordingPause timeoutPause = new TestSupport.RecordingPause();
      try (LocalHttpFixture fixture = LocalHttpFixture.stallHeaders()) {
        try (GistClient timeoutClient =
            TestSupport.clientBuilder(fixture.baseUrl(), 2, timeoutPause)
                .readTimeout(Duration.ofMillis(150))
                .build()) {
          Throwable timeoutFailure = callFailure(
              async,
              () -> timeoutClient.posts().preview(7, timeoutAttrs),
              () -> timeoutClient.posts().previewAsync(7, timeoutAttrs));
          ConnectionError timeoutError = assertInstanceOf(ConnectionError.class, timeoutFailure);
          assertNotNull(timeoutError.getCause());
          assertTrue(
              hasCause(timeoutError, SocketTimeoutException.class),
              String.valueOf(timeoutError.getCause()));
          assertNoSecrets(timeoutError.getMessage(), TestSupport.TOKEN);
          assertTrue(timeoutPause.delays.isEmpty());
        }
        assertEquals(1, fixture.connectionCount());
        assertEquals(1, fixture.requests().size());
        assertTrue(fixture.requests().get(0).startsWith("POST /posts/7/preview "));
      }
    }
    server.verify(2, postRequestedFor(urlEqualTo(encodedPath))
        .withRequestBody(equalTo(previewPayload)));
    for (String invalidPayload : invalidPayloads) {
      assertWriteRequest(true, path, invalidPayload);
    }
    server.verify(2, postRequestedFor(urlEqualTo(path))
        .withRequestBody(equalTo(stalePayload))
        .withHeader("Authorization", equalTo("Bearer " + TestSupport.TOKEN)));
    server.verify(2, postRequestedFor(urlEqualTo("/posts/99/preview"))
        .withRequestBody(equalTo(previewPayload)));
    server.verify(2, postRequestedFor(urlEqualTo(path))
        .withRequestBody(equalTo(permissionPayload))
        .withHeader("Authorization", equalTo("Bearer " + READ_ONLY)));
    server.verify(2, postRequestedFor(urlEqualTo(path))
        .withRequestBody(equalTo(permissionPayload))
        .withHeader("Authorization", equalTo("Bearer " + OAUTH_DENIED)));
    server.verify(4, postRequestedFor(urlEqualTo(path))
        .withRequestBody(equalTo(retryPayload))
        .withHeader("Content-Type", equalTo("application/json")));
    assertWriteRequest(true, path, failPayload);
    assertPublicationOnly("preview", 24);
  }

  @Test
  @Tag("RES-419")
  void publishAppliesReviewedVersionAndUnwrapsPublishedPost() throws Exception {
    String path = "/posts/7/publish";
    String payload = "{\"version\":2,\"status\":\"planned\",\"review\":\"post-review-token-7\"}";
    server.stubFor(post(urlEqualTo(path))
        .withRequestBody(equalTo(payload))
        .willReturn(aResponse().withStatus(200).withBody(
            "{\"post\":" + PUBLISHED_POST + ",\"extra\":\"ignored\"}")));
    Map<String, Object> attrs = TestSupport.map(
        "version", 2, "status", "planned", "review", "post-review-token-7");
    Map<String, Object> snapshot = new LinkedHashMap<>(attrs);
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        JsonNode published = async
            ? await(client.posts().publishAsync(7, attrs))
            : client.posts().publish(7, attrs);
        assertJson(PUBLISHED_POST, published);
        assertNull(published.get("post"));
        assertNull(published.get("extra"));
        assertEquals("published", published.get("state").asText());
        assertEquals(3, published.get("version").asInt());
        assertEquals("planned", published.get("status").asText());
        assertEquals(Json.parse(DRAFT_POST).get("draft"), published.get("live"));
      }
    }
    assertEquals(snapshot, attrs);
    assertEquals(3, attrs.size());
    server.verify(2, postRequestedFor(urlEqualTo(path))
        .withRequestBody(equalTo(payload))
        .withHeader("Authorization", equalTo("Bearer " + TestSupport.TOKEN))
        .withHeader("Content-Type", equalTo("application/json")));
    assertPublicationOnly("publish", 2);
  }

  @Test
  @Tag("RES-420")
  void publishRejectsStaleReviewsAndVersionsValidatesPermissionsAndRetriesWrites()
      throws Exception {
    String path = "/posts/7/publish";
    String encodedPath = "/posts/p%2F1%20%2B%40%2Ev1/publish";
    String publishPayload = "{\"version\":2,\"status\":\"planned\","
        + "\"review\":\"post-review-token-7\"}";
    server.stubFor(post(urlEqualTo(encodedPath))
        .withRequestBody(equalTo(publishPayload))
        .willReturn(aResponse().withStatus(422).withBody(INVALID_RECORD)));
    List<String> invalidPayloads = List.of(
        "{\"version\":2,\"status\":\"planned\"}",
        "{\"version\":2,\"status\":\"planned\",\"review\":\"   \"}",
        "{\"version\":2,\"status\":\"planned\",\"review\":\"post-review-token-7\",\"extra\":true}",
        "{\"version\":\"2\",\"status\":\"planned\",\"review\":\"post-review-token-7\"}",
        "{\"version\":2,\"status\":\"blocked\",\"review\":\"post-review-token-7\"}");
    for (String invalidPayload : invalidPayloads) {
      server.stubFor(post(urlEqualTo(path))
          .withRequestBody(equalTo(invalidPayload))
          .willReturn(aResponse().withStatus(422).withBody(INVALID_RECORD)));
    }
    List<String> conflictPayloads = List.of(
        "{\"version\":2,\"status\":\"planned\",\"review\":\"stale-review\"}",
        "{\"version\":1,\"status\":\"planned\",\"review\":\"post-review-token-7\"}",
        "{\"version\":2,\"status\":\"in_progress\",\"review\":\"post-review-token-7\"}");
    for (String conflictPayload : conflictPayloads) {
      server.stubFor(post(urlEqualTo(path))
          .withRequestBody(equalTo(conflictPayload))
          .willReturn(aResponse().withStatus(409).withBody(CONFLICT)));
    }
    server.stubFor(post(urlEqualTo("/posts/99/publish"))
        .withRequestBody(equalTo(publishPayload))
        .willReturn(aResponse().withStatus(404).withBody(NOT_FOUND)));
    String permissionPayload = "{\"version\":5,\"status\":\"planned\","
        + "\"review\":\"post-review-token-7\"}";
    server.stubFor(post(urlEqualTo(path))
        .withRequestBody(equalTo(permissionPayload))
        .withHeader("Authorization", equalTo("Bearer " + READ_ONLY))
        .willReturn(aResponse().withStatus(403).withBody(READ_ONLY_ERROR)));
    server.stubFor(post(urlEqualTo(path))
        .withRequestBody(equalTo(permissionPayload))
        .withHeader("Authorization", equalTo("Bearer " + OAUTH_DENIED))
        .willReturn(aResponse().withStatus(403).withBody(FORBIDDEN)));
    String retryPayload = "{\"version\":6,\"status\":\"planned\","
        + "\"review\":\"post-review-token-7\"}";
    String retryScenario = "posts-publish-429";
    server.stubFor(post(urlEqualTo(path))
        .withRequestBody(equalTo(retryPayload))
        .inScenario(retryScenario)
        .whenScenarioStateIs(STARTED)
        .willSetStateTo("sync-success")
        .willReturn(aResponse().withStatus(429).withBody(RATE_LIMITED)));
    server.stubFor(post(urlEqualTo(path))
        .withRequestBody(equalTo(retryPayload))
        .inScenario(retryScenario)
        .whenScenarioStateIs("sync-success")
        .willSetStateTo("async-rate")
        .willReturn(aResponse().withStatus(200).withBody("{\"post\":" + PUBLISHED_POST + "}")));
    server.stubFor(post(urlEqualTo(path))
        .withRequestBody(equalTo(retryPayload))
        .inScenario(retryScenario)
        .whenScenarioStateIs("async-rate")
        .willSetStateTo("async-success")
        .willReturn(aResponse().withStatus(429).withBody(RATE_LIMITED)));
    server.stubFor(post(urlEqualTo(path))
        .withRequestBody(equalTo(retryPayload))
        .inScenario(retryScenario)
        .whenScenarioStateIs("async-success")
        .willReturn(aResponse().withStatus(200).withBody("{\"post\":" + PUBLISHED_POST + "}")));
    String failPayload = "{\"version\":7,\"status\":\"planned\","
        + "\"review\":\"post-review-token-7\"}";
    server.stubFor(post(urlEqualTo(path))
        .withRequestBody(equalTo(failPayload))
        .willReturn(aResponse().withStatus(503).withBody(UNAVAILABLE)));
    Map<String, Object> baseAttrs = TestSupport.map(
        "version", 2, "status", "planned", "review", "post-review-token-7");
    Map<String, Object> invalidMissingReview = TestSupport.map(
        "version", 2, "status", "planned");
    Map<String, Object> invalidBlankReview = TestSupport.map(
        "version", 2, "status", "planned", "review", "   ");
    Map<String, Object> invalidExtra = TestSupport.map(
        "version", 2, "status", "planned", "review", "post-review-token-7",
        "extra", true);
    Map<String, Object> invalidStringVersion = TestSupport.map(
        "version", "2", "status", "planned", "review", "post-review-token-7");
    Map<String, Object> invalidStatus = TestSupport.map(
        "version", 2, "status", "blocked", "review", "post-review-token-7");
    Map<String, Object> staleReview = TestSupport.map(
        "version", 2, "status", "planned", "review", "stale-review");
    Map<String, Object> staleVersion = TestSupport.map(
        "version", 1, "status", "planned", "review", "post-review-token-7");
    Map<String, Object> mismatchStatus = TestSupport.map(
        "version", 2, "status", "in_progress", "review", "post-review-token-7");
    Map<String, Object> permissionAttrs = TestSupport.map(
        "version", 5, "status", "planned", "review", "post-review-token-7");
    Map<String, Object> retryAttrs = TestSupport.map(
        "version", 6, "status", "planned", "review", "post-review-token-7");
    Map<String, Object> failAttrs = TestSupport.map(
        "version", 7, "status", "planned", "review", "post-review-token-7");
    TestSupport.RecordingPause pause = new TestSupport.RecordingPause();
    try (GistClient client = client();
        GistClient readOnly = client(READ_ONLY, 0, pause);
        GistClient oauth = client(OAUTH_DENIED, 0, pause);
        GistClient retrying = client(TestSupport.TOKEN, 2, pause)) {
      for (boolean async : new boolean[] {false, true}) {
        for (Object invalid : new Object[] {null, "", " "}) {
          assertLocalFailure(
              async,
              () -> client.posts().publish(invalid, baseAttrs),
              () -> client.posts().publishAsync(invalid, baseAttrs),
              "id is required");
        }
        for (String invalid : new String[] {".", ".."}) {
          assertLocalFailure(
              async,
              () -> client.posts().publish(invalid, baseAttrs),
              () -> client.posts().publishAsync(invalid, baseAttrs),
              "id is invalid");
        }

        Throwable encoded = callFailure(
            async,
            () -> client.posts().publish("p/1 +@.v1", baseAttrs),
            () -> client.posts().publishAsync("p/1 +@.v1", baseAttrs));
        assertApiError(
            encoded, UnprocessableEntityError.class, 422, "invalid_record",
            "Invalid Feedback parameters", INVALID_RECORD);

        for (Map<String, Object> invalid : List.of(
            invalidMissingReview, invalidBlankReview, invalidExtra,
            invalidStringVersion, invalidStatus)) {
          Throwable failure = callFailure(
              async,
              () -> client.posts().publish(7, invalid),
              () -> client.posts().publishAsync(7, invalid));
          assertApiError(
              failure, UnprocessableEntityError.class, 422, "invalid_record",
              "Invalid Feedback parameters", INVALID_RECORD);
        }

        for (Map<String, Object> conflictAttrs : List.of(
            staleReview, staleVersion, mismatchStatus)) {
          Throwable conflictFailure = callFailure(
              async,
              () -> retrying.posts().publish(7, conflictAttrs),
              () -> retrying.posts().publishAsync(7, conflictAttrs));
          ApiError conflictError = assertInstanceOf(ApiError.class, conflictFailure);
          assertApiError(
              conflictFailure, ApiError.class, 409, "not_valid",
              "Feedback changed or already exists", CONFLICT);
          assertEquals(1, conflictError.getErrors().size());
          assertEquals("post", conflictError.getErrors().get(0).get("field").asText());
          assertTrue(conflictError.getErrors().get(0).get("value").isNull());
          assertTrue(pause.delays.isEmpty());
          assertNoSecrets(conflictFailure.getMessage(), TestSupport.TOKEN);
        }

        Throwable missing = callFailure(
            async,
            () -> client.posts().publish(99, baseAttrs),
            () -> client.posts().publishAsync(99, baseAttrs));
        NotFoundError notFound = assertInstanceOf(NotFoundError.class, missing);
        assertApiError(
            missing, NotFoundError.class, 404, "not_found",
            "Couldn't find Post", NOT_FOUND);
        assertTrue(notFound.getErrors().get(0).get("field").isNull());
        assertTrue(notFound.getErrors().get(0).get("value").isNull());

        Throwable readonlyFailure = callFailure(
            async,
            () -> readOnly.posts().publish(7, permissionAttrs),
            () -> readOnly.posts().publishAsync(7, permissionAttrs));
        assertApiError(
            readonlyFailure, PermissionError.class, 403, "action_forbidden",
            "This API key is read only", READ_ONLY_ERROR);
        assertNoSecrets(readonlyFailure.getMessage(), READ_ONLY);

        Throwable oauthFailure = callFailure(
            async,
            () -> oauth.posts().publish(7, permissionAttrs),
            () -> oauth.posts().publishAsync(7, permissionAttrs));
        assertApiError(
            oauthFailure, PermissionError.class, 403, "action_forbidden",
            "Feedback access denied", FORBIDDEN);
        assertNoSecrets(oauthFailure.getMessage(), OAUTH_DENIED);

        pause.clear();
        JsonNode retried = async
            ? await(retrying.posts().publishAsync(7, retryAttrs))
            : retrying.posts().publish(7, retryAttrs);
        assertJson(PUBLISHED_POST, retried);
        assertEquals(1, pause.delays.size());
        assertEquals(Duration.ofSeconds(1), pause.delays.get(0));
        pause.clear();

        Throwable failedFailure = callFailure(
            async,
            () -> retrying.posts().publish(7, failAttrs),
            () -> retrying.posts().publishAsync(7, failAttrs));
        ServerError failedError = assertInstanceOf(ServerError.class, failedFailure);
        assertEquals(Integer.valueOf(503), failedError.getStatus());
        assertEquals("Unavailable", failedError.getMessage());
        assertTrue(pause.delays.isEmpty());
        assertNoSecrets(failedError.getMessage(), TestSupport.TOKEN);
      }
      assertTrue(pause.delays.isEmpty());
      for (GistClient instance : List.of(client, readOnly, oauth, retrying)) {
        assertNoSecrets(instance.toString(), TestSupport.TOKEN, READ_ONLY, OAUTH_DENIED);
        assertNoSecrets(instance.posts().toString(), TestSupport.TOKEN, READ_ONLY, OAUTH_DENIED);
      }
    }
    Map<String, Object> timeoutAttrs = TestSupport.map(
        "version", 8, "status", "planned", "review", "post-review-token-7");
    for (boolean async : new boolean[] {false, true}) {
      TestSupport.RecordingPause timeoutPause = new TestSupport.RecordingPause();
      try (LocalHttpFixture fixture = LocalHttpFixture.stallHeaders()) {
        try (GistClient timeoutClient =
            TestSupport.clientBuilder(fixture.baseUrl(), 2, timeoutPause)
                .readTimeout(Duration.ofMillis(150))
                .build()) {
          Throwable timeoutFailure = callFailure(
              async,
              () -> timeoutClient.posts().publish(7, timeoutAttrs),
              () -> timeoutClient.posts().publishAsync(7, timeoutAttrs));
          ConnectionError timeoutError = assertInstanceOf(ConnectionError.class, timeoutFailure);
          assertNotNull(timeoutError.getCause());
          assertTrue(
              hasCause(timeoutError, SocketTimeoutException.class),
              String.valueOf(timeoutError.getCause()));
          assertNoSecrets(timeoutError.getMessage(), TestSupport.TOKEN);
          assertTrue(timeoutPause.delays.isEmpty());
        }
        assertEquals(1, fixture.connectionCount());
        assertEquals(1, fixture.requests().size());
        assertTrue(fixture.requests().get(0).startsWith("POST /posts/7/publish "));
      }
    }
    server.verify(2, postRequestedFor(urlEqualTo(encodedPath))
        .withRequestBody(equalTo(publishPayload)));
    for (String invalidPayload : invalidPayloads) {
      assertWriteRequest(true, path, invalidPayload);
    }
    for (String conflictPayload : conflictPayloads) {
      server.verify(2, postRequestedFor(urlEqualTo(path))
          .withRequestBody(equalTo(conflictPayload))
          .withHeader("Authorization", equalTo("Bearer " + TestSupport.TOKEN)));
    }
    server.verify(2, postRequestedFor(urlEqualTo("/posts/99/publish"))
        .withRequestBody(equalTo(publishPayload)));
    server.verify(2, postRequestedFor(urlEqualTo(path))
        .withRequestBody(equalTo(permissionPayload))
        .withHeader("Authorization", equalTo("Bearer " + READ_ONLY)));
    server.verify(2, postRequestedFor(urlEqualTo(path))
        .withRequestBody(equalTo(permissionPayload))
        .withHeader("Authorization", equalTo("Bearer " + OAUTH_DENIED)));
    server.verify(4, postRequestedFor(urlEqualTo(path))
        .withRequestBody(equalTo(retryPayload))
        .withHeader("Content-Type", equalTo("application/json")));
    assertWriteRequest(true, path, failPayload);
    assertPublicationOnly("publish", 30);
  }

  @Test
  @Tag("RES-421")
  void unpublishVersionedPostAndUnwrapsUnpublishedPost() throws Exception {
    String path = "/posts/8/unpublish";
    String payload = "{\"version\":4}";
    server.stubFor(post(urlEqualTo(path))
        .withRequestBody(equalTo(payload))
        .willReturn(aResponse().withStatus(200).withBody(
            "{\"post\":" + UNPUBLISHED_POST + ",\"extra\":\"ignored\"}")));
    Map<String, Object> attrs = TestSupport.map("version", 4);
    Map<String, Object> snapshot = new LinkedHashMap<>(attrs);
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        JsonNode unpublished = async
            ? await(client.posts().unpublishAsync(8, attrs))
            : client.posts().unpublish(8, attrs);
        assertJson(UNPUBLISHED_POST, unpublished);
        assertNull(unpublished.get("post"));
        assertNull(unpublished.get("extra"));
        assertEquals("unpublished", unpublished.get("state").asText());
        assertEquals(5, unpublished.get("version").asInt());
        assertEquals("in_progress", unpublished.get("status").asText());
        assertEquals(Json.parse(UNPUBLISHED_POST).get("draft"), unpublished.get("draft"));
        assertEquals(Json.parse(UNPUBLISHED_POST).get("live"), unpublished.get("live"));
      }
    }
    assertEquals(snapshot, attrs);
    assertEquals(1, attrs.size());
    server.verify(2, postRequestedFor(urlEqualTo(path))
        .withRequestBody(equalTo(payload))
        .withHeader("Authorization", equalTo("Bearer " + TestSupport.TOKEN))
        .withHeader("Content-Type", equalTo("application/json")));
    assertPublicationOnly("unpublish", 2);
  }

  @Test
  @Tag("RES-422")
  void unpublishSendsVersionOnlyValidatesPermissionsAndNeverReplaysUncertainDelivery()
      throws Exception {
    String path = "/posts/8/unpublish";
    String encodedPath = "/posts/p%2F1%20%2B%40%2Ev1/unpublish";
    String unpublishPayload = "{\"version\":4}";
    server.stubFor(post(urlEqualTo(encodedPath))
        .withRequestBody(equalTo(unpublishPayload))
        .willReturn(aResponse().withStatus(422).withBody(INVALID_RECORD)));
    List<String> invalidPayloads = List.of(
        "{}",
        "{\"version\":\"4\"}",
        "{\"version\":4,\"status\":\"planned\"}",
        "{\"version\":4,\"review\":\"post-review-token-7\"}");
    for (String invalidPayload : invalidPayloads) {
      server.stubFor(post(urlEqualTo(path))
          .withRequestBody(equalTo(invalidPayload))
          .willReturn(aResponse().withStatus(422).withBody(INVALID_RECORD)));
    }
    String stalePayload = "{\"version\":3}";
    String draftPayload = "{\"version\":2}";
    server.stubFor(post(urlEqualTo(path))
        .withRequestBody(equalTo(stalePayload))
        .willReturn(aResponse().withStatus(409).withBody(CONFLICT)));
    server.stubFor(post(urlEqualTo("/posts/7/unpublish"))
        .withRequestBody(equalTo(draftPayload))
        .willReturn(aResponse().withStatus(409).withBody(CONFLICT)));
    server.stubFor(post(urlEqualTo("/posts/99/unpublish"))
        .withRequestBody(equalTo(unpublishPayload))
        .willReturn(aResponse().withStatus(404).withBody(NOT_FOUND)));
    String permissionPayload = "{\"version\":5}";
    server.stubFor(post(urlEqualTo(path))
        .withRequestBody(equalTo(permissionPayload))
        .withHeader("Authorization", equalTo("Bearer " + READ_ONLY))
        .willReturn(aResponse().withStatus(403).withBody(READ_ONLY_ERROR)));
    server.stubFor(post(urlEqualTo(path))
        .withRequestBody(equalTo(permissionPayload))
        .withHeader("Authorization", equalTo("Bearer " + OAUTH_DENIED))
        .willReturn(aResponse().withStatus(403).withBody(FORBIDDEN)));
    String retryPayload = "{\"version\":6}";
    String retryScenario = "posts-unpublish-429";
    server.stubFor(post(urlEqualTo(path))
        .withRequestBody(equalTo(retryPayload))
        .inScenario(retryScenario)
        .whenScenarioStateIs(STARTED)
        .willSetStateTo("sync-success")
        .willReturn(aResponse().withStatus(429).withBody(RATE_LIMITED)));
    server.stubFor(post(urlEqualTo(path))
        .withRequestBody(equalTo(retryPayload))
        .inScenario(retryScenario)
        .whenScenarioStateIs("sync-success")
        .willSetStateTo("async-rate")
        .willReturn(aResponse().withStatus(200).withBody("{\"post\":" + UNPUBLISHED_POST + "}")));
    server.stubFor(post(urlEqualTo(path))
        .withRequestBody(equalTo(retryPayload))
        .inScenario(retryScenario)
        .whenScenarioStateIs("async-rate")
        .willSetStateTo("async-success")
        .willReturn(aResponse().withStatus(429).withBody(RATE_LIMITED)));
    server.stubFor(post(urlEqualTo(path))
        .withRequestBody(equalTo(retryPayload))
        .inScenario(retryScenario)
        .whenScenarioStateIs("async-success")
        .willReturn(aResponse().withStatus(200).withBody("{\"post\":" + UNPUBLISHED_POST + "}")));
    String failPayload = "{\"version\":7}";
    server.stubFor(post(urlEqualTo(path))
        .withRequestBody(equalTo(failPayload))
        .willReturn(aResponse().withStatus(503).withBody(UNAVAILABLE)));
    Map<String, Object> baseAttrs = TestSupport.map("version", 4);
    Map<String, Object> invalidEmpty = TestSupport.map();
    Map<String, Object> invalidStringVersion = TestSupport.map("version", "4");
    Map<String, Object> invalidStatus = TestSupport.map("version", 4, "status", "planned");
    Map<String, Object> invalidReview = TestSupport.map(
        "version", 4, "review", "post-review-token-7");
    Map<String, Object> staleAttrs = TestSupport.map("version", 3);
    Map<String, Object> draftAttrs = TestSupport.map("version", 2);
    Map<String, Object> permissionAttrs = TestSupport.map("version", 5);
    Map<String, Object> retryAttrs = TestSupport.map("version", 6);
    Map<String, Object> failAttrs = TestSupport.map("version", 7);
    TestSupport.RecordingPause pause = new TestSupport.RecordingPause();
    try (GistClient client = client();
        GistClient readOnly = client(READ_ONLY, 0, pause);
        GistClient oauth = client(OAUTH_DENIED, 0, pause);
        GistClient retrying = client(TestSupport.TOKEN, 2, pause)) {
      for (boolean async : new boolean[] {false, true}) {
        for (Object invalid : new Object[] {null, "", " "}) {
          assertLocalFailure(
              async,
              () -> client.posts().unpublish(invalid, baseAttrs),
              () -> client.posts().unpublishAsync(invalid, baseAttrs),
              "id is required");
        }
        for (String invalid : new String[] {".", ".."}) {
          assertLocalFailure(
              async,
              () -> client.posts().unpublish(invalid, baseAttrs),
              () -> client.posts().unpublishAsync(invalid, baseAttrs),
              "id is invalid");
        }

        Throwable encoded = callFailure(
            async,
            () -> client.posts().unpublish("p/1 +@.v1", baseAttrs),
            () -> client.posts().unpublishAsync("p/1 +@.v1", baseAttrs));
        assertApiError(
            encoded, UnprocessableEntityError.class, 422, "invalid_record",
            "Invalid Feedback parameters", INVALID_RECORD);

        for (Map<String, Object> invalid : List.of(
            invalidEmpty, invalidStringVersion, invalidStatus, invalidReview)) {
          Throwable failure = callFailure(
              async,
              () -> client.posts().unpublish(8, invalid),
              () -> client.posts().unpublishAsync(8, invalid));
          assertApiError(
              failure, UnprocessableEntityError.class, 422, "invalid_record",
              "Invalid Feedback parameters", INVALID_RECORD);
        }

        Throwable stale = callFailure(
            async,
            () -> retrying.posts().unpublish(8, staleAttrs),
            () -> retrying.posts().unpublishAsync(8, staleAttrs));
        ApiError staleError = assertInstanceOf(ApiError.class, stale);
        assertApiError(
            stale, ApiError.class, 409, "not_valid",
            "Feedback changed or already exists", CONFLICT);
        assertEquals(1, staleError.getErrors().size());
        assertEquals("post", staleError.getErrors().get(0).get("field").asText());
        assertTrue(staleError.getErrors().get(0).get("value").isNull());
        assertTrue(pause.delays.isEmpty());
        assertNoSecrets(stale.getMessage(), TestSupport.TOKEN);

        Throwable draftFailure = callFailure(
            async,
            () -> client.posts().unpublish(7, draftAttrs),
            () -> client.posts().unpublishAsync(7, draftAttrs));
        assertApiError(
            draftFailure, ApiError.class, 409, "not_valid",
            "Feedback changed or already exists", CONFLICT);

        Throwable missing = callFailure(
            async,
            () -> client.posts().unpublish(99, baseAttrs),
            () -> client.posts().unpublishAsync(99, baseAttrs));
        NotFoundError notFound = assertInstanceOf(NotFoundError.class, missing);
        assertApiError(
            missing, NotFoundError.class, 404, "not_found",
            "Couldn't find Post", NOT_FOUND);
        assertTrue(notFound.getErrors().get(0).get("field").isNull());
        assertTrue(notFound.getErrors().get(0).get("value").isNull());

        Throwable readonlyFailure = callFailure(
            async,
            () -> readOnly.posts().unpublish(8, permissionAttrs),
            () -> readOnly.posts().unpublishAsync(8, permissionAttrs));
        assertApiError(
            readonlyFailure, PermissionError.class, 403, "action_forbidden",
            "This API key is read only", READ_ONLY_ERROR);
        assertNoSecrets(readonlyFailure.getMessage(), READ_ONLY);

        Throwable oauthFailure = callFailure(
            async,
            () -> oauth.posts().unpublish(8, permissionAttrs),
            () -> oauth.posts().unpublishAsync(8, permissionAttrs));
        assertApiError(
            oauthFailure, PermissionError.class, 403, "action_forbidden",
            "Feedback access denied", FORBIDDEN);
        assertNoSecrets(oauthFailure.getMessage(), OAUTH_DENIED);

        pause.clear();
        JsonNode retried = async
            ? await(retrying.posts().unpublishAsync(8, retryAttrs))
            : retrying.posts().unpublish(8, retryAttrs);
        assertJson(UNPUBLISHED_POST, retried);
        assertEquals(1, pause.delays.size());
        assertEquals(Duration.ofSeconds(1), pause.delays.get(0));
        pause.clear();

        Throwable failedFailure = callFailure(
            async,
            () -> retrying.posts().unpublish(8, failAttrs),
            () -> retrying.posts().unpublishAsync(8, failAttrs));
        ServerError failedError = assertInstanceOf(ServerError.class, failedFailure);
        assertEquals(Integer.valueOf(503), failedError.getStatus());
        assertEquals("Unavailable", failedError.getMessage());
        assertTrue(pause.delays.isEmpty());
        assertNoSecrets(failedError.getMessage(), TestSupport.TOKEN);
      }
      assertTrue(pause.delays.isEmpty());
      for (GistClient instance : List.of(client, readOnly, oauth, retrying)) {
        assertNoSecrets(instance.toString(), TestSupport.TOKEN, READ_ONLY, OAUTH_DENIED);
        assertNoSecrets(instance.posts().toString(), TestSupport.TOKEN, READ_ONLY, OAUTH_DENIED);
      }
    }
    Map<String, Object> timeoutAttrs = TestSupport.map("version", 8);
    for (boolean async : new boolean[] {false, true}) {
      TestSupport.RecordingPause timeoutPause = new TestSupport.RecordingPause();
      try (LocalHttpFixture fixture = LocalHttpFixture.stallHeaders()) {
        try (GistClient timeoutClient =
            TestSupport.clientBuilder(fixture.baseUrl(), 2, timeoutPause)
                .readTimeout(Duration.ofMillis(150))
                .build()) {
          Throwable timeoutFailure = callFailure(
              async,
              () -> timeoutClient.posts().unpublish(8, timeoutAttrs),
              () -> timeoutClient.posts().unpublishAsync(8, timeoutAttrs));
          ConnectionError timeoutError = assertInstanceOf(ConnectionError.class, timeoutFailure);
          assertNotNull(timeoutError.getCause());
          assertTrue(
              hasCause(timeoutError, SocketTimeoutException.class),
              String.valueOf(timeoutError.getCause()));
          assertNoSecrets(timeoutError.getMessage(), TestSupport.TOKEN);
          assertTrue(timeoutPause.delays.isEmpty());
        }
        assertEquals(1, fixture.connectionCount());
        assertEquals(1, fixture.requests().size());
        assertTrue(fixture.requests().get(0).startsWith("POST /posts/8/unpublish "));
      }
    }
    server.verify(2, postRequestedFor(urlEqualTo(encodedPath))
        .withRequestBody(equalTo(unpublishPayload)));
    for (String invalidPayload : invalidPayloads) {
      assertWriteRequest(true, path, invalidPayload);
    }
    server.verify(2, postRequestedFor(urlEqualTo(path))
        .withRequestBody(equalTo(stalePayload))
        .withHeader("Authorization", equalTo("Bearer " + TestSupport.TOKEN)));
    server.verify(2, postRequestedFor(urlEqualTo("/posts/7/unpublish"))
        .withRequestBody(equalTo(draftPayload)));
    server.verify(2, postRequestedFor(urlEqualTo("/posts/99/unpublish"))
        .withRequestBody(equalTo(unpublishPayload)));
    server.verify(2, postRequestedFor(urlEqualTo(path))
        .withRequestBody(equalTo(permissionPayload))
        .withHeader("Authorization", equalTo("Bearer " + READ_ONLY)));
    server.verify(2, postRequestedFor(urlEqualTo(path))
        .withRequestBody(equalTo(permissionPayload))
        .withHeader("Authorization", equalTo("Bearer " + OAUTH_DENIED)));
    server.verify(4, postRequestedFor(urlEqualTo(path))
        .withRequestBody(equalTo(retryPayload))
        .withHeader("Content-Type", equalTo("application/json")));
    assertWriteRequest(true, path, failPayload);
    assertPublicationOnly("unpublish", 26);
  }

  @Test
  @Tag("RES-423")
  void statusPreviewPreservesExplicitFalseUpdateBothAndUnwrapsPreview() throws Exception {
    String path = "/posts/8/status_preview";
    String payload = "{\"version\":4,\"status\":\"planned\",\"update_both\":false}";
    server.stubFor(post(urlEqualTo(path))
        .withRequestBody(equalTo(payload))
        .willReturn(aResponse().withStatus(200).withBody(
            "{\"preview\":" + STATUS_PREVIEW + ",\"extra\":\"ignored\"}")));
    Map<String, Object> attrs = TestSupport.map(
        "version", 4, "status", "planned", "update_both", false);
    Map<String, Object> snapshot = new LinkedHashMap<>(attrs);
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        JsonNode preview = async
            ? await(client.posts().statusPreviewAsync(8, attrs))
            : client.posts().statusPreview(8, attrs);
        assertJson(STATUS_PREVIEW, preview);
        assertNull(preview.get("preview"));
        assertNull(preview.get("extra"));
        assertEquals(57, preview.get("topic_id").asInt());
        assertEquals("in_progress", preview.get("post").asText());
        assertEquals("planned", preview.get("next_post").asText());
        assertEquals("published", preview.get("state").asText());
        assertTrue(preview.get("can_update_both").asBoolean());
        assertEquals("status-review-token-8", preview.get("review").asText());
        assertFalse(preview.get("stops_release").asBoolean());
        assertFalse(preview.get("shared_release").asBoolean());
      }
    }
    assertEquals(snapshot, attrs);
    assertEquals(Boolean.FALSE, attrs.get("update_both"));
    assertEquals(3, attrs.size());
    server.verify(2, postRequestedFor(urlEqualTo(path))
        .withRequestBody(equalTo(payload))
        .withHeader("Authorization", equalTo("Bearer " + TestSupport.TOKEN))
        .withHeader("Content-Type", equalTo("application/json")));
    for (LoggedRequest request : server.findAll(postRequestedFor(urlEqualTo(path)))) {
      JsonNode body = Json.parse(request.getBodyAsString());
      assertTrue(body.has("update_both"));
      assertTrue(body.get("update_both").isBoolean());
      assertFalse(body.get("update_both").asBoolean());
    }
    assertPublicationOnly("status_preview", 2);
  }

  @Test
  @Tag("RES-424")
  void statusPreviewValidatesUpdateBothRulesPermissionsAndRetriesWrites() throws Exception {
    String path = "/posts/8/status_preview";
    String encodedPath = "/posts/p%2F1%20%2B%40%2Ev1/status_preview";
    String statusPayload = "{\"version\":4,\"status\":\"planned\",\"update_both\":false}";
    server.stubFor(post(urlEqualTo(encodedPath))
        .withRequestBody(equalTo(statusPayload))
        .willReturn(aResponse().withStatus(422).withBody(INVALID_RECORD)));
    List<String> invalidPayloads = List.of(
        "{\"status\":\"planned\",\"update_both\":false}",
        "{\"version\":0,\"status\":\"planned\",\"update_both\":false}",
        "{\"version\":4,\"status\":\"planned\",\"update_both\":\"no\"}",
        "{\"version\":4,\"status\":\"planned\",\"update_both\":false,"
            + "\"review\":\"status-review-token-8\"}",
        "{\"version\":4,\"status\":\"blocked\",\"update_both\":false}");
    for (String invalidPayload : invalidPayloads) {
      server.stubFor(post(urlEqualTo(path))
          .withRequestBody(equalTo(invalidPayload))
          .willReturn(aResponse().withStatus(422).withBody(INVALID_RECORD)));
    }
    String stalePayload = "{\"version\":3,\"status\":\"planned\",\"update_both\":false}";
    String bothPayload = "{\"version\":4,\"status\":\"planned\",\"update_both\":true}";
    server.stubFor(post(urlEqualTo(path))
        .withRequestBody(equalTo(stalePayload))
        .willReturn(aResponse().withStatus(409).withBody(CONFLICT)));
    server.stubFor(post(urlEqualTo(path))
        .withRequestBody(equalTo(bothPayload))
        .willReturn(aResponse().withStatus(409).withBody(CONFLICT)));
    String draftPayload = "{\"version\":2,\"status\":\"planned\",\"update_both\":false}";
    server.stubFor(post(urlEqualTo("/posts/7/status_preview"))
        .withRequestBody(equalTo(draftPayload))
        .willReturn(aResponse().withStatus(409).withBody(CONFLICT)));
    server.stubFor(post(urlEqualTo("/posts/99/status_preview"))
        .withRequestBody(equalTo(statusPayload))
        .willReturn(aResponse().withStatus(404).withBody(NOT_FOUND)));
    String permissionPayload = "{\"version\":5,\"status\":\"planned\",\"update_both\":false}";
    server.stubFor(post(urlEqualTo(path))
        .withRequestBody(equalTo(permissionPayload))
        .withHeader("Authorization", equalTo("Bearer " + READ_ONLY))
        .willReturn(aResponse().withStatus(403).withBody(READ_ONLY_ERROR)));
    server.stubFor(post(urlEqualTo(path))
        .withRequestBody(equalTo(permissionPayload))
        .withHeader("Authorization", equalTo("Bearer " + OAUTH_DENIED))
        .willReturn(aResponse().withStatus(403).withBody(FORBIDDEN)));
    String retryPayload = "{\"version\":6,\"status\":\"planned\",\"update_both\":false}";
    String retryScenario = "posts-status-preview-429";
    server.stubFor(post(urlEqualTo(path))
        .withRequestBody(equalTo(retryPayload))
        .inScenario(retryScenario)
        .whenScenarioStateIs(STARTED)
        .willSetStateTo("sync-success")
        .willReturn(aResponse().withStatus(429).withBody(RATE_LIMITED)));
    server.stubFor(post(urlEqualTo(path))
        .withRequestBody(equalTo(retryPayload))
        .inScenario(retryScenario)
        .whenScenarioStateIs("sync-success")
        .willSetStateTo("async-rate")
        .willReturn(aResponse().withStatus(200).withBody("{\"preview\":" + STATUS_PREVIEW + "}")));
    server.stubFor(post(urlEqualTo(path))
        .withRequestBody(equalTo(retryPayload))
        .inScenario(retryScenario)
        .whenScenarioStateIs("async-rate")
        .willSetStateTo("async-success")
        .willReturn(aResponse().withStatus(429).withBody(RATE_LIMITED)));
    server.stubFor(post(urlEqualTo(path))
        .withRequestBody(equalTo(retryPayload))
        .inScenario(retryScenario)
        .whenScenarioStateIs("async-success")
        .willReturn(aResponse().withStatus(200).withBody("{\"preview\":" + STATUS_PREVIEW + "}")));
    String failPayload = "{\"version\":7,\"status\":\"planned\",\"update_both\":false}";
    server.stubFor(post(urlEqualTo(path))
        .withRequestBody(equalTo(failPayload))
        .willReturn(aResponse().withStatus(503).withBody(UNAVAILABLE)));
    Map<String, Object> baseAttrs = TestSupport.map(
        "version", 4, "status", "planned", "update_both", false);
    Map<String, Object> invalidMissingVersion = TestSupport.map(
        "status", "planned", "update_both", false);
    Map<String, Object> invalidZeroVersion = TestSupport.map(
        "version", 0, "status", "planned", "update_both", false);
    Map<String, Object> invalidStringBoth = TestSupport.map(
        "version", 4, "status", "planned", "update_both", "no");
    Map<String, Object> invalidExtraReview = TestSupport.map(
        "version", 4, "status", "planned", "update_both", false,
        "review", "status-review-token-8");
    Map<String, Object> invalidStatus = TestSupport.map(
        "version", 4, "status", "blocked", "update_both", false);
    Map<String, Object> staleAttrs = TestSupport.map(
        "version", 3, "status", "planned", "update_both", false);
    Map<String, Object> draftAttrs = TestSupport.map(
        "version", 2, "status", "planned", "update_both", false);
    Map<String, Object> bothAttrs = TestSupport.map(
        "version", 4, "status", "planned", "update_both", true);
    Map<String, Object> permissionAttrs = TestSupport.map(
        "version", 5, "status", "planned", "update_both", false);
    Map<String, Object> retryAttrs = TestSupport.map(
        "version", 6, "status", "planned", "update_both", false);
    Map<String, Object> failAttrs = TestSupport.map(
        "version", 7, "status", "planned", "update_both", false);
    TestSupport.RecordingPause pause = new TestSupport.RecordingPause();
    try (GistClient client = client();
        GistClient readOnly = client(READ_ONLY, 0, pause);
        GistClient oauth = client(OAUTH_DENIED, 0, pause);
        GistClient retrying = client(TestSupport.TOKEN, 2, pause)) {
      for (boolean async : new boolean[] {false, true}) {
        for (Object invalid : new Object[] {null, "", " "}) {
          assertLocalFailure(
              async,
              () -> client.posts().statusPreview(invalid, baseAttrs),
              () -> client.posts().statusPreviewAsync(invalid, baseAttrs),
              "id is required");
        }
        for (String invalid : new String[] {".", ".."}) {
          assertLocalFailure(
              async,
              () -> client.posts().statusPreview(invalid, baseAttrs),
              () -> client.posts().statusPreviewAsync(invalid, baseAttrs),
              "id is invalid");
        }

        Throwable encoded = callFailure(
            async,
            () -> client.posts().statusPreview("p/1 +@.v1", baseAttrs),
            () -> client.posts().statusPreviewAsync("p/1 +@.v1", baseAttrs));
        assertApiError(
            encoded, UnprocessableEntityError.class, 422, "invalid_record",
            "Invalid Feedback parameters", INVALID_RECORD);

        for (Map<String, Object> invalid : List.of(
            invalidMissingVersion, invalidZeroVersion, invalidStringBoth,
            invalidExtraReview, invalidStatus)) {
          Throwable failure = callFailure(
              async,
              () -> client.posts().statusPreview(8, invalid),
              () -> client.posts().statusPreviewAsync(8, invalid));
          assertApiError(
              failure, UnprocessableEntityError.class, 422, "invalid_record",
              "Invalid Feedback parameters", INVALID_RECORD);
        }

        for (Map<String, Object> conflictAttrs : List.of(staleAttrs, bothAttrs)) {
          Throwable conflictFailure = callFailure(
              async,
              () -> retrying.posts().statusPreview(8, conflictAttrs),
              () -> retrying.posts().statusPreviewAsync(8, conflictAttrs));
          ApiError conflictError = assertInstanceOf(ApiError.class, conflictFailure);
          assertApiError(
              conflictFailure, ApiError.class, 409, "not_valid",
              "Feedback changed or already exists", CONFLICT);
          assertEquals(1, conflictError.getErrors().size());
          assertEquals("post", conflictError.getErrors().get(0).get("field").asText());
          assertTrue(conflictError.getErrors().get(0).get("value").isNull());
          assertTrue(pause.delays.isEmpty());
          assertNoSecrets(conflictFailure.getMessage(), TestSupport.TOKEN);
        }

        Throwable draftFailure = callFailure(
            async,
            () -> client.posts().statusPreview(7, draftAttrs),
            () -> client.posts().statusPreviewAsync(7, draftAttrs));
        assertApiError(
            draftFailure, ApiError.class, 409, "not_valid",
            "Feedback changed or already exists", CONFLICT);

        Throwable missing = callFailure(
            async,
            () -> client.posts().statusPreview(99, baseAttrs),
            () -> client.posts().statusPreviewAsync(99, baseAttrs));
        NotFoundError notFound = assertInstanceOf(NotFoundError.class, missing);
        assertApiError(
            missing, NotFoundError.class, 404, "not_found",
            "Couldn't find Post", NOT_FOUND);
        assertTrue(notFound.getErrors().get(0).get("field").isNull());
        assertTrue(notFound.getErrors().get(0).get("value").isNull());

        Throwable readonlyFailure = callFailure(
            async,
            () -> readOnly.posts().statusPreview(8, permissionAttrs),
            () -> readOnly.posts().statusPreviewAsync(8, permissionAttrs));
        assertApiError(
            readonlyFailure, PermissionError.class, 403, "action_forbidden",
            "This API key is read only", READ_ONLY_ERROR);
        assertNoSecrets(readonlyFailure.getMessage(), READ_ONLY);

        Throwable oauthFailure = callFailure(
            async,
            () -> oauth.posts().statusPreview(8, permissionAttrs),
            () -> oauth.posts().statusPreviewAsync(8, permissionAttrs));
        assertApiError(
            oauthFailure, PermissionError.class, 403, "action_forbidden",
            "Feedback access denied", FORBIDDEN);
        assertNoSecrets(oauthFailure.getMessage(), OAUTH_DENIED);

        pause.clear();
        JsonNode retried = async
            ? await(retrying.posts().statusPreviewAsync(8, retryAttrs))
            : retrying.posts().statusPreview(8, retryAttrs);
        assertJson(STATUS_PREVIEW, retried);
        assertEquals(1, pause.delays.size());
        assertEquals(Duration.ofSeconds(1), pause.delays.get(0));
        pause.clear();

        Throwable failedFailure = callFailure(
            async,
            () -> retrying.posts().statusPreview(8, failAttrs),
            () -> retrying.posts().statusPreviewAsync(8, failAttrs));
        ServerError failedError = assertInstanceOf(ServerError.class, failedFailure);
        assertEquals(Integer.valueOf(503), failedError.getStatus());
        assertEquals("Unavailable", failedError.getMessage());
        assertTrue(pause.delays.isEmpty());
        assertNoSecrets(failedError.getMessage(), TestSupport.TOKEN);
      }
      assertTrue(pause.delays.isEmpty());
      for (GistClient instance : List.of(client, readOnly, oauth, retrying)) {
        assertNoSecrets(instance.toString(), TestSupport.TOKEN, READ_ONLY, OAUTH_DENIED);
        assertNoSecrets(instance.posts().toString(), TestSupport.TOKEN, READ_ONLY, OAUTH_DENIED);
      }
    }
    Map<String, Object> timeoutAttrs = TestSupport.map(
        "version", 8, "status", "planned", "update_both", false);
    for (boolean async : new boolean[] {false, true}) {
      TestSupport.RecordingPause timeoutPause = new TestSupport.RecordingPause();
      try (LocalHttpFixture fixture = LocalHttpFixture.stallHeaders()) {
        try (GistClient timeoutClient =
            TestSupport.clientBuilder(fixture.baseUrl(), 2, timeoutPause)
                .readTimeout(Duration.ofMillis(150))
                .build()) {
          Throwable timeoutFailure = callFailure(
              async,
              () -> timeoutClient.posts().statusPreview(8, timeoutAttrs),
              () -> timeoutClient.posts().statusPreviewAsync(8, timeoutAttrs));
          ConnectionError timeoutError = assertInstanceOf(ConnectionError.class, timeoutFailure);
          assertNotNull(timeoutError.getCause());
          assertTrue(
              hasCause(timeoutError, SocketTimeoutException.class),
              String.valueOf(timeoutError.getCause()));
          assertNoSecrets(timeoutError.getMessage(), TestSupport.TOKEN);
          assertTrue(timeoutPause.delays.isEmpty());
        }
        assertEquals(1, fixture.connectionCount());
        assertEquals(1, fixture.requests().size());
        assertTrue(fixture.requests().get(0).startsWith("POST /posts/8/status_preview "));
      }
    }
    server.verify(2, postRequestedFor(urlEqualTo(encodedPath))
        .withRequestBody(equalTo(statusPayload)));
    for (String invalidPayload : invalidPayloads) {
      assertWriteRequest(true, path, invalidPayload);
    }
    server.verify(2, postRequestedFor(urlEqualTo(path))
        .withRequestBody(equalTo(stalePayload)));
    server.verify(2, postRequestedFor(urlEqualTo(path))
        .withRequestBody(equalTo(bothPayload)));
    server.verify(2, postRequestedFor(urlEqualTo("/posts/7/status_preview"))
        .withRequestBody(equalTo(draftPayload)));
    server.verify(2, postRequestedFor(urlEqualTo("/posts/99/status_preview"))
        .withRequestBody(equalTo(statusPayload)));
    server.verify(2, postRequestedFor(urlEqualTo(path))
        .withRequestBody(equalTo(permissionPayload))
        .withHeader("Authorization", equalTo("Bearer " + READ_ONLY)));
    server.verify(2, postRequestedFor(urlEqualTo(path))
        .withRequestBody(equalTo(permissionPayload))
        .withHeader("Authorization", equalTo("Bearer " + OAUTH_DENIED)));
    server.verify(4, postRequestedFor(urlEqualTo(path))
        .withRequestBody(equalTo(retryPayload))
        .withHeader("Content-Type", equalTo("application/json")));
    assertWriteRequest(true, path, failPayload);
    assertPublicationOnly("status_preview", 30);
  }

  @Test
  @Tag("RES-425")
  void changeStatusAppliesCallerApprovedChangeAndUnwrapsUpdatedPost() throws Exception {
    String path = "/posts/8/change_status";
    String payload = "{\"version\":4,\"status\":\"planned\",\"update_both\":false,"
        + "\"review\":\"status-review-token-8\"}";
    server.stubFor(post(urlEqualTo(path))
        .withRequestBody(equalTo(payload))
        .willReturn(aResponse().withStatus(200).withBody(
            "{\"post\":" + CHANGED_STATUS_POST + ",\"extra\":\"ignored\"}")));
    Map<String, Object> attrs = TestSupport.map(
        "version", 4, "status", "planned", "update_both", false,
        "review", "status-review-token-8");
    Map<String, Object> snapshot = new LinkedHashMap<>(attrs);
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        JsonNode changed = async
            ? await(client.posts().changeStatusAsync(8, attrs))
            : client.posts().changeStatus(8, attrs);
        assertJson(CHANGED_STATUS_POST, changed);
        assertNull(changed.get("post"));
        assertNull(changed.get("extra"));
        assertEquals("published", changed.get("state").asText());
        assertEquals(5, changed.get("version").asInt());
        assertEquals("planned", changed.get("status").asText());
        assertEquals(Json.parse(CHANGED_STATUS_POST).get("draft"), changed.get("draft"));
        assertEquals(Json.parse(CHANGED_STATUS_POST).get("live"), changed.get("live"));
      }
    }
    assertEquals(snapshot, attrs);
    assertEquals(Boolean.FALSE, attrs.get("update_both"));
    assertEquals(4, attrs.size());
    server.verify(2, postRequestedFor(urlEqualTo(path))
        .withRequestBody(equalTo(payload))
        .withHeader("Authorization", equalTo("Bearer " + TestSupport.TOKEN))
        .withHeader("Content-Type", equalTo("application/json")));
    for (LoggedRequest request : server.findAll(postRequestedFor(urlEqualTo(path)))) {
      JsonNode body = Json.parse(request.getBodyAsString());
      assertTrue(body.has("update_both"));
      assertFalse(body.get("update_both").asBoolean());
      assertEquals("status-review-token-8", body.get("review").asText());
    }
    assertPublicationOnly("change_status", 2);
  }

  @Test
  @Tag("RES-426")
  void changeStatusRejectsStaleReviewsValidatesPermissionsAndRetriesWrites() throws Exception {
    String path = "/posts/8/change_status";
    String encodedPath = "/posts/p%2F1%20%2B%40%2Ev1/change_status";
    String changePayload = "{\"version\":4,\"status\":\"planned\",\"update_both\":false,"
        + "\"review\":\"status-review-token-8\"}";
    server.stubFor(post(urlEqualTo(encodedPath))
        .withRequestBody(equalTo(changePayload))
        .willReturn(aResponse().withStatus(422).withBody(INVALID_RECORD)));
    List<String> invalidPayloads = List.of(
        "{\"status\":\"planned\"}",
        "{\"version\":4,\"status\":\"planned\",\"review\":\"   \"}",
        "{\"version\":\"4\",\"status\":\"planned\","
            + "\"review\":\"status-review-token-8\"}",
        "{\"version\":4,\"status\":\"planned\","
            + "\"review\":\"status-review-token-8\",\"extra\":true}",
        "{\"version\":4,\"status\":\"blocked\",\"review\":\"status-review-token-8\"}");
    for (String invalidPayload : invalidPayloads) {
      server.stubFor(post(urlEqualTo(path))
          .withRequestBody(equalTo(invalidPayload))
          .willReturn(aResponse().withStatus(422).withBody(INVALID_RECORD)));
    }
    List<String> conflictPayloads = List.of(
        "{\"version\":4,\"status\":\"planned\",\"update_both\":false,"
            + "\"review\":\"stale-status-review\"}",
        "{\"version\":3,\"status\":\"planned\",\"update_both\":false,"
            + "\"review\":\"status-review-token-8\"}",
        "{\"version\":4,\"status\":\"in_progress\",\"update_both\":false,"
            + "\"review\":\"status-review-token-8\"}");
    for (String conflictPayload : conflictPayloads) {
      server.stubFor(post(urlEqualTo(path))
          .withRequestBody(equalTo(conflictPayload))
          .willReturn(aResponse().withStatus(409).withBody(CONFLICT)));
    }
    String draftPayload = "{\"version\":2,\"status\":\"planned\",\"update_both\":false,"
        + "\"review\":\"status-review-token-7\"}";
    server.stubFor(post(urlEqualTo("/posts/7/change_status"))
        .withRequestBody(equalTo(draftPayload))
        .willReturn(aResponse().withStatus(409).withBody(CONFLICT)));
    server.stubFor(post(urlEqualTo("/posts/99/change_status"))
        .withRequestBody(equalTo(changePayload))
        .willReturn(aResponse().withStatus(404).withBody(NOT_FOUND)));
    String permissionPayload = "{\"version\":5,\"status\":\"planned\",\"update_both\":false,"
        + "\"review\":\"status-review-token-8\"}";
    server.stubFor(post(urlEqualTo(path))
        .withRequestBody(equalTo(permissionPayload))
        .withHeader("Authorization", equalTo("Bearer " + READ_ONLY))
        .willReturn(aResponse().withStatus(403).withBody(READ_ONLY_ERROR)));
    server.stubFor(post(urlEqualTo(path))
        .withRequestBody(equalTo(permissionPayload))
        .withHeader("Authorization", equalTo("Bearer " + OAUTH_DENIED))
        .willReturn(aResponse().withStatus(403).withBody(FORBIDDEN)));
    String retryPayload = "{\"version\":6,\"status\":\"planned\",\"update_both\":false,"
        + "\"review\":\"status-review-token-8\"}";
    String retryScenario = "posts-change-status-429";
    server.stubFor(post(urlEqualTo(path))
        .withRequestBody(equalTo(retryPayload))
        .inScenario(retryScenario)
        .whenScenarioStateIs(STARTED)
        .willSetStateTo("sync-success")
        .willReturn(aResponse().withStatus(429).withBody(RATE_LIMITED)));
    server.stubFor(post(urlEqualTo(path))
        .withRequestBody(equalTo(retryPayload))
        .inScenario(retryScenario)
        .whenScenarioStateIs("sync-success")
        .willSetStateTo("async-rate")
        .willReturn(aResponse().withStatus(200).withBody(
            "{\"post\":" + CHANGED_STATUS_POST + "}")));
    server.stubFor(post(urlEqualTo(path))
        .withRequestBody(equalTo(retryPayload))
        .inScenario(retryScenario)
        .whenScenarioStateIs("async-rate")
        .willSetStateTo("async-success")
        .willReturn(aResponse().withStatus(429).withBody(RATE_LIMITED)));
    server.stubFor(post(urlEqualTo(path))
        .withRequestBody(equalTo(retryPayload))
        .inScenario(retryScenario)
        .whenScenarioStateIs("async-success")
        .willReturn(aResponse().withStatus(200).withBody(
            "{\"post\":" + CHANGED_STATUS_POST + "}")));
    String failPayload = "{\"version\":7,\"status\":\"planned\",\"update_both\":false,"
        + "\"review\":\"status-review-token-8\"}";
    server.stubFor(post(urlEqualTo(path))
        .withRequestBody(equalTo(failPayload))
        .willReturn(aResponse().withStatus(503).withBody(UNAVAILABLE)));
    Map<String, Object> baseAttrs = TestSupport.map(
        "version", 4, "status", "planned", "update_both", false,
        "review", "status-review-token-8");
    Map<String, Object> invalidMissingReview = TestSupport.map("status", "planned");
    Map<String, Object> invalidBlankReview = TestSupport.map(
        "version", 4, "status", "planned", "review", "   ");
    Map<String, Object> invalidStringVersion = TestSupport.map(
        "version", "4", "status", "planned", "review", "status-review-token-8");
    Map<String, Object> invalidExtra = TestSupport.map(
        "version", 4, "status", "planned", "review", "status-review-token-8",
        "extra", true);
    Map<String, Object> invalidStatus = TestSupport.map(
        "version", 4, "status", "blocked", "review", "status-review-token-8");
    Map<String, Object> staleReview = TestSupport.map(
        "version", 4, "status", "planned", "update_both", false,
        "review", "stale-status-review");
    Map<String, Object> staleVersion = TestSupport.map(
        "version", 3, "status", "planned", "update_both", false,
        "review", "status-review-token-8");
    Map<String, Object> mismatchStatus = TestSupport.map(
        "version", 4, "status", "in_progress", "update_both", false,
        "review", "status-review-token-8");
    Map<String, Object> draftAttrs = TestSupport.map(
        "version", 2, "status", "planned", "update_both", false,
        "review", "status-review-token-7");
    Map<String, Object> permissionAttrs = TestSupport.map(
        "version", 5, "status", "planned", "update_both", false,
        "review", "status-review-token-8");
    Map<String, Object> retryAttrs = TestSupport.map(
        "version", 6, "status", "planned", "update_both", false,
        "review", "status-review-token-8");
    Map<String, Object> failAttrs = TestSupport.map(
        "version", 7, "status", "planned", "update_both", false,
        "review", "status-review-token-8");
    TestSupport.RecordingPause pause = new TestSupport.RecordingPause();
    try (GistClient client = client();
        GistClient readOnly = client(READ_ONLY, 0, pause);
        GistClient oauth = client(OAUTH_DENIED, 0, pause);
        GistClient retrying = client(TestSupport.TOKEN, 2, pause)) {
      for (boolean async : new boolean[] {false, true}) {
        for (Object invalid : new Object[] {null, "", " "}) {
          assertLocalFailure(
              async,
              () -> client.posts().changeStatus(invalid, baseAttrs),
              () -> client.posts().changeStatusAsync(invalid, baseAttrs),
              "id is required");
        }
        for (String invalid : new String[] {".", ".."}) {
          assertLocalFailure(
              async,
              () -> client.posts().changeStatus(invalid, baseAttrs),
              () -> client.posts().changeStatusAsync(invalid, baseAttrs),
              "id is invalid");
        }

        Throwable encoded = callFailure(
            async,
            () -> client.posts().changeStatus("p/1 +@.v1", baseAttrs),
            () -> client.posts().changeStatusAsync("p/1 +@.v1", baseAttrs));
        assertApiError(
            encoded, UnprocessableEntityError.class, 422, "invalid_record",
            "Invalid Feedback parameters", INVALID_RECORD);

        for (Map<String, Object> invalid : List.of(
            invalidMissingReview, invalidBlankReview, invalidStringVersion,
            invalidExtra, invalidStatus)) {
          Throwable failure = callFailure(
              async,
              () -> client.posts().changeStatus(8, invalid),
              () -> client.posts().changeStatusAsync(8, invalid));
          assertApiError(
              failure, UnprocessableEntityError.class, 422, "invalid_record",
              "Invalid Feedback parameters", INVALID_RECORD);
        }

        for (Map<String, Object> conflictAttrs : List.of(
            staleReview, staleVersion, mismatchStatus)) {
          Throwable conflictFailure = callFailure(
              async,
              () -> retrying.posts().changeStatus(8, conflictAttrs),
              () -> retrying.posts().changeStatusAsync(8, conflictAttrs));
          ApiError conflictError = assertInstanceOf(ApiError.class, conflictFailure);
          assertApiError(
              conflictFailure, ApiError.class, 409, "not_valid",
              "Feedback changed or already exists", CONFLICT);
          assertEquals(1, conflictError.getErrors().size());
          assertEquals("post", conflictError.getErrors().get(0).get("field").asText());
          assertTrue(conflictError.getErrors().get(0).get("value").isNull());
          assertTrue(pause.delays.isEmpty());
          assertNoSecrets(conflictFailure.getMessage(), TestSupport.TOKEN);
        }

        Throwable draftFailure = callFailure(
            async,
            () -> client.posts().changeStatus(7, draftAttrs),
            () -> client.posts().changeStatusAsync(7, draftAttrs));
        assertApiError(
            draftFailure, ApiError.class, 409, "not_valid",
            "Feedback changed or already exists", CONFLICT);

        Throwable missing = callFailure(
            async,
            () -> client.posts().changeStatus(99, baseAttrs),
            () -> client.posts().changeStatusAsync(99, baseAttrs));
        NotFoundError notFound = assertInstanceOf(NotFoundError.class, missing);
        assertApiError(
            missing, NotFoundError.class, 404, "not_found",
            "Couldn't find Post", NOT_FOUND);
        assertTrue(notFound.getErrors().get(0).get("field").isNull());
        assertTrue(notFound.getErrors().get(0).get("value").isNull());

        Throwable readonlyFailure = callFailure(
            async,
            () -> readOnly.posts().changeStatus(8, permissionAttrs),
            () -> readOnly.posts().changeStatusAsync(8, permissionAttrs));
        assertApiError(
            readonlyFailure, PermissionError.class, 403, "action_forbidden",
            "This API key is read only", READ_ONLY_ERROR);
        assertNoSecrets(readonlyFailure.getMessage(), READ_ONLY);

        Throwable oauthFailure = callFailure(
            async,
            () -> oauth.posts().changeStatus(8, permissionAttrs),
            () -> oauth.posts().changeStatusAsync(8, permissionAttrs));
        assertApiError(
            oauthFailure, PermissionError.class, 403, "action_forbidden",
            "Feedback access denied", FORBIDDEN);
        assertNoSecrets(oauthFailure.getMessage(), OAUTH_DENIED);

        pause.clear();
        JsonNode retried = async
            ? await(retrying.posts().changeStatusAsync(8, retryAttrs))
            : retrying.posts().changeStatus(8, retryAttrs);
        assertJson(CHANGED_STATUS_POST, retried);
        assertEquals(1, pause.delays.size());
        assertEquals(Duration.ofSeconds(1), pause.delays.get(0));
        pause.clear();

        Throwable failedFailure = callFailure(
            async,
            () -> retrying.posts().changeStatus(8, failAttrs),
            () -> retrying.posts().changeStatusAsync(8, failAttrs));
        ServerError failedError = assertInstanceOf(ServerError.class, failedFailure);
        assertEquals(Integer.valueOf(503), failedError.getStatus());
        assertEquals("Unavailable", failedError.getMessage());
        assertTrue(pause.delays.isEmpty());
        assertNoSecrets(failedError.getMessage(), TestSupport.TOKEN);
      }
      assertTrue(pause.delays.isEmpty());
      for (GistClient instance : List.of(client, readOnly, oauth, retrying)) {
        assertNoSecrets(instance.toString(), TestSupport.TOKEN, READ_ONLY, OAUTH_DENIED);
        assertNoSecrets(instance.posts().toString(), TestSupport.TOKEN, READ_ONLY, OAUTH_DENIED);
      }
    }
    Map<String, Object> timeoutAttrs = TestSupport.map(
        "version", 8, "status", "planned", "update_both", false,
        "review", "status-review-token-8");
    for (boolean async : new boolean[] {false, true}) {
      TestSupport.RecordingPause timeoutPause = new TestSupport.RecordingPause();
      try (LocalHttpFixture fixture = LocalHttpFixture.stallHeaders()) {
        try (GistClient timeoutClient =
            TestSupport.clientBuilder(fixture.baseUrl(), 2, timeoutPause)
                .readTimeout(Duration.ofMillis(150))
                .build()) {
          Throwable timeoutFailure = callFailure(
              async,
              () -> timeoutClient.posts().changeStatus(8, timeoutAttrs),
              () -> timeoutClient.posts().changeStatusAsync(8, timeoutAttrs));
          ConnectionError timeoutError = assertInstanceOf(ConnectionError.class, timeoutFailure);
          assertNotNull(timeoutError.getCause());
          assertTrue(
              hasCause(timeoutError, SocketTimeoutException.class),
              String.valueOf(timeoutError.getCause()));
          assertNoSecrets(timeoutError.getMessage(), TestSupport.TOKEN);
          assertTrue(timeoutPause.delays.isEmpty());
        }
        assertEquals(1, fixture.connectionCount());
        assertEquals(1, fixture.requests().size());
        assertTrue(fixture.requests().get(0).startsWith("POST /posts/8/change_status "));
      }
    }
    server.verify(2, postRequestedFor(urlEqualTo(encodedPath))
        .withRequestBody(equalTo(changePayload)));
    for (String invalidPayload : invalidPayloads) {
      assertWriteRequest(true, path, invalidPayload);
    }
    for (String conflictPayload : conflictPayloads) {
      server.verify(2, postRequestedFor(urlEqualTo(path))
          .withRequestBody(equalTo(conflictPayload))
          .withHeader("Authorization", equalTo("Bearer " + TestSupport.TOKEN)));
    }
    server.verify(2, postRequestedFor(urlEqualTo("/posts/7/change_status"))
        .withRequestBody(equalTo(draftPayload)));
    server.verify(2, postRequestedFor(urlEqualTo("/posts/99/change_status"))
        .withRequestBody(equalTo(changePayload)));
    server.verify(2, postRequestedFor(urlEqualTo(path))
        .withRequestBody(equalTo(permissionPayload))
        .withHeader("Authorization", equalTo("Bearer " + READ_ONLY)));
    server.verify(2, postRequestedFor(urlEqualTo(path))
        .withRequestBody(equalTo(permissionPayload))
        .withHeader("Authorization", equalTo("Bearer " + OAUTH_DENIED)));
    server.verify(4, postRequestedFor(urlEqualTo(path))
        .withRequestBody(equalTo(retryPayload))
        .withHeader("Content-Type", equalTo("application/json")));
    assertWriteRequest(true, path, failPayload);
    assertPublicationOnly("change_status", 32);
  }

  @Test
  void rejectsInvalidPublicationIdsBeforeIoForBothModes() throws Exception {
    Map<String, Object> attrs = TestSupport.map(
        "version", 4, "status", "planned", "update_both", false,
        "review", "status-review-token-8");
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        for (Object invalid : new Object[] {null, "", " "}) {
          assertLocalFailure(
              async,
              () -> client.posts().preview(invalid, attrs),
              () -> client.posts().previewAsync(invalid, attrs),
              "id is required");
          assertLocalFailure(
              async,
              () -> client.posts().publish(invalid, attrs),
              () -> client.posts().publishAsync(invalid, attrs),
              "id is required");
          assertLocalFailure(
              async,
              () -> client.posts().unpublish(invalid, attrs),
              () -> client.posts().unpublishAsync(invalid, attrs),
              "id is required");
          assertLocalFailure(
              async,
              () -> client.posts().statusPreview(invalid, attrs),
              () -> client.posts().statusPreviewAsync(invalid, attrs),
              "id is required");
          assertLocalFailure(
              async,
              () -> client.posts().changeStatus(invalid, attrs),
              () -> client.posts().changeStatusAsync(invalid, attrs),
              "id is required");
        }
        for (String invalid : new String[] {".", ".."}) {
          assertLocalFailure(
              async,
              () -> client.posts().preview(invalid, attrs),
              () -> client.posts().previewAsync(invalid, attrs),
              "id is invalid");
          assertLocalFailure(
              async,
              () -> client.posts().publish(invalid, attrs),
              () -> client.posts().publishAsync(invalid, attrs),
              "id is invalid");
          assertLocalFailure(
              async,
              () -> client.posts().unpublish(invalid, attrs),
              () -> client.posts().unpublishAsync(invalid, attrs),
              "id is invalid");
          assertLocalFailure(
              async,
              () -> client.posts().statusPreview(invalid, attrs),
              () -> client.posts().statusPreviewAsync(invalid, attrs),
              "id is invalid");
          assertLocalFailure(
              async,
              () -> client.posts().changeStatus(invalid, attrs),
              () -> client.posts().changeStatusAsync(invalid, attrs),
              "id is invalid");
        }
      }
    }
    server.verify(0, anyRequestedFor(anyUrl()));
  }

  @Test
  void lostPublicationWriteResponsesMakeOneAttemptWithRetriesEnabled() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      for (String method : new String[] {
          "preview", "publish", "unpublish", "statusPreview", "changeStatus"}) {
        final Map<String, Object> attrs;
        final String expectedPrefix;
        final int id;
        if ("preview".equals(method)) {
          id = 7;
          attrs = TestSupport.map("version", 2, "status", "planned");
          expectedPrefix = "POST /posts/7/preview ";
        } else if ("publish".equals(method)) {
          id = 7;
          attrs = TestSupport.map(
              "version", 2, "status", "planned", "review", "post-review-token-7");
          expectedPrefix = "POST /posts/7/publish ";
        } else if ("unpublish".equals(method)) {
          id = 8;
          attrs = TestSupport.map("version", 4);
          expectedPrefix = "POST /posts/8/unpublish ";
        } else if ("statusPreview".equals(method)) {
          id = 8;
          attrs = TestSupport.map(
              "version", 4, "status", "planned", "update_both", false);
          expectedPrefix = "POST /posts/8/status_preview ";
        } else {
          id = 8;
          attrs = TestSupport.map(
              "version", 4, "status", "planned", "update_both", false,
              "review", "status-review-token-8");
          expectedPrefix = "POST /posts/8/change_status ";
        }
        TestSupport.RecordingPause pause = new TestSupport.RecordingPause();
        try (LocalHttpFixture fixture = LocalHttpFixture.closeWithoutResponse();
            GistClient client =
                TestSupport.clientBuilder(fixture.baseUrl(), 2, pause).build()) {
          Throwable failure;
          if ("preview".equals(method)) {
            failure = callFailure(
                async,
                () -> client.posts().preview(id, attrs),
                () -> client.posts().previewAsync(id, attrs));
          } else if ("publish".equals(method)) {
            failure = callFailure(
                async,
                () -> client.posts().publish(id, attrs),
                () -> client.posts().publishAsync(id, attrs));
          } else if ("unpublish".equals(method)) {
            failure = callFailure(
                async,
                () -> client.posts().unpublish(id, attrs),
                () -> client.posts().unpublishAsync(id, attrs));
          } else if ("statusPreview".equals(method)) {
            failure = callFailure(
                async,
                () -> client.posts().statusPreview(id, attrs),
                () -> client.posts().statusPreviewAsync(id, attrs));
          } else {
            failure = callFailure(
                async,
                () -> client.posts().changeStatus(id, attrs),
                () -> client.posts().changeStatusAsync(id, attrs));
          }
          ConnectionError error = assertInstanceOf(ConnectionError.class, failure);
          assertNotNull(error.getCause());
          assertEquals(
              1, fixture.connectionCount(), method + " replayed after a lost response");
          assertEquals(1, fixture.requests().size(), method + " request count");
          assertTrue(
              fixture.requests().get(0).startsWith(expectedPrefix),
              fixture.requests().get(0));
          assertTrue(pause.delays.isEmpty());
        }
      }
    }
  }

  @Test
  void publicationAsyncCancellationMarksFuturesCancelledWithoutReplay() throws Exception {
    for (String method : new String[] {
        "preview", "publish", "unpublish", "statusPreview", "changeStatus"}) {
      Map<String, Object> attrs = new LinkedHashMap<>();
      attrs.put("version", 4);
      attrs.put("status", "planned");
      attrs.put("update_both", false);
      attrs.put("review", "status-review-token-8");
      final String expectedPrefix;
      TestSupport.RecordingPause pause = new TestSupport.RecordingPause();
      try (LocalHttpFixture fixture = LocalHttpFixture.stallHeaders()) {
        try (GistClient client =
            TestSupport.clientBuilder(fixture.baseUrl(), 2, pause).build()) {
          CompletableFuture<JsonNode> future;
          if ("preview".equals(method)) {
            future = client.posts().previewAsync(7, attrs);
            expectedPrefix = "POST /posts/7/preview ";
          } else if ("publish".equals(method)) {
            future = client.posts().publishAsync(7, attrs);
            expectedPrefix = "POST /posts/7/publish ";
          } else if ("unpublish".equals(method)) {
            future = client.posts().unpublishAsync(8, attrs);
            expectedPrefix = "POST /posts/8/unpublish ";
          } else if ("statusPreview".equals(method)) {
            future = client.posts().statusPreviewAsync(8, attrs);
            expectedPrefix = "POST /posts/8/status_preview ";
          } else {
            future = client.posts().changeStatusAsync(8, attrs);
            expectedPrefix = "POST /posts/8/change_status ";
          }
          assertTrue(fixture.awaitRequestReceived(2, TimeUnit.SECONDS));
          assertTrue(future.cancel(true));
          assertTrue(future.isCancelled());
          Thread.sleep(150);
          assertEquals(1, fixture.connectionCount(), method + " replayed after cancel");
          assertTrue(pause.delays.isEmpty());
          assertEquals(1, fixture.requests().size());
          assertTrue(
              fixture.requests().get(0).startsWith(expectedPrefix),
              fixture.requests().get(0));
        }
      }
    }
  }

  @Test
  void publicationActionsMapAuthAndHttp200Errors() throws Exception {
    for (String action : List.of(
        "preview", "publish", "unpublish", "status_preview", "change_status")) {
      String path = "/posts/7/" + action;
      server.stubFor(post(urlEqualTo(path))
          .withHeader("Authorization", equalTo("Bearer " + MISSING_TOKEN))
          .willReturn(aResponse().withStatus(401).withBody(AUTH_ERROR)));
      server.stubFor(post(urlEqualTo("/posts/46/" + action))
          .willReturn(aResponse().withStatus(200).withBody(ERRORS_200)));
    }
    Map<String, Object> previewAttrs = TestSupport.map("version", 2, "status", "planned");
    Map<String, Object> publishAttrs = TestSupport.map(
        "version", 2, "status", "planned", "review", "post-review-token-7");
    Map<String, Object> unpublishAttrs = TestSupport.map("version", 4);
    Map<String, Object> statusAttrs = TestSupport.map(
        "version", 4, "status", "planned", "update_both", false);
    Map<String, Object> changeAttrs = TestSupport.map(
        "version", 4, "status", "planned", "update_both", false,
        "review", "status-review-token-8");
    TestSupport.RecordingPause pause = new TestSupport.RecordingPause();
    try (GistClient client = client();
        GistClient missing = client(MISSING_TOKEN, 0, pause)) {
      for (boolean async : new boolean[] {false, true}) {
        assertApiError(
            callFailure(
                async,
                () -> missing.posts().preview(7, previewAttrs),
                () -> missing.posts().previewAsync(7, previewAttrs)),
            AuthenticationError.class, 401, "authentication_failed",
            "Access token is missing in the request", AUTH_ERROR);
        assertApiError(
            callFailure(
                async,
                () -> missing.posts().publish(7, publishAttrs),
                () -> missing.posts().publishAsync(7, publishAttrs)),
            AuthenticationError.class, 401, "authentication_failed",
            "Access token is missing in the request", AUTH_ERROR);
        assertApiError(
            callFailure(
                async,
                () -> missing.posts().unpublish(7, unpublishAttrs),
                () -> missing.posts().unpublishAsync(7, unpublishAttrs)),
            AuthenticationError.class, 401, "authentication_failed",
            "Access token is missing in the request", AUTH_ERROR);
        assertApiError(
            callFailure(
                async,
                () -> missing.posts().statusPreview(7, statusAttrs),
                () -> missing.posts().statusPreviewAsync(7, statusAttrs)),
            AuthenticationError.class, 401, "authentication_failed",
            "Access token is missing in the request", AUTH_ERROR);
        assertApiError(
            callFailure(
                async,
                () -> missing.posts().changeStatus(7, changeAttrs),
                () -> missing.posts().changeStatusAsync(7, changeAttrs)),
            AuthenticationError.class, 401, "authentication_failed",
            "Access token is missing in the request", AUTH_ERROR);

        assertApiError(
            callFailure(
                async,
                () -> client.posts().preview(46, previewAttrs),
                () -> client.posts().previewAsync(46, previewAttrs)),
            UnprocessableEntityError.class, 200, null,
            "Something went wrong. Please try again later.", ERRORS_200);
        assertApiError(
            callFailure(
                async,
                () -> client.posts().publish(46, publishAttrs),
                () -> client.posts().publishAsync(46, publishAttrs)),
            UnprocessableEntityError.class, 200, null,
            "Something went wrong. Please try again later.", ERRORS_200);
        assertApiError(
            callFailure(
                async,
                () -> client.posts().unpublish(46, unpublishAttrs),
                () -> client.posts().unpublishAsync(46, unpublishAttrs)),
            UnprocessableEntityError.class, 200, null,
            "Something went wrong. Please try again later.", ERRORS_200);
        assertApiError(
            callFailure(
                async,
                () -> client.posts().statusPreview(46, statusAttrs),
                () -> client.posts().statusPreviewAsync(46, statusAttrs)),
            UnprocessableEntityError.class, 200, null,
            "Something went wrong. Please try again later.", ERRORS_200);
        assertApiError(
            callFailure(
                async,
                () -> client.posts().changeStatus(46, changeAttrs),
                () -> client.posts().changeStatusAsync(46, changeAttrs)),
            UnprocessableEntityError.class, 200, null,
            "Something went wrong. Please try again later.", ERRORS_200);
      }
      assertTrue(pause.delays.isEmpty());
    }
    server.verify(20, postRequestedFor(anyUrl()));
    server.verify(20, anyRequestedFor(anyUrl()));
  }

  @Test
  void exposesStablePostsResourceWithoutLeakingCredentials() {
    try (GistClient client = GistClient.builder()
        .accessToken("secret-token-value")
        .build()) {
      Posts posts = client.posts();
      assertInstanceOf(Posts.class, posts);
      assertSame(posts, client.posts());
      assertFalse(client.toString().contains("secret-token-value"));
      assertFalse(posts.toString().contains("secret-token-value"));
    }
    server.verify(0, anyRequestedFor(anyUrl()));
  }

  @Test
  void rejectsInvalidIdsBeforeIoForBothModes() throws Exception {
    Map<String, Object> attrs = TestSupport.map(
        "title", "Export filtered reports",
        "body_html", "<p>Download the selected rows.</p>",
        "board_id", null,
        "assignee_id", null,
        "version", 3);
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        for (Object invalid : new Object[] {null, "", " "}) {
          assertLocalFailure(
              async,
              () -> client.posts().find(invalid),
              () -> client.posts().findAsync(invalid),
              "id is required");
          assertLocalFailure(
              async,
              () -> client.posts().update(invalid, attrs),
              () -> client.posts().updateAsync(invalid, attrs),
              "id is required");
        }
        for (String invalid : new String[] {".", ".."}) {
          assertLocalFailure(
              async,
              () -> client.posts().find(invalid),
              () -> client.posts().findAsync(invalid),
              "id is invalid");
          assertLocalFailure(
              async,
              () -> client.posts().update(invalid, attrs),
              () -> client.posts().updateAsync(invalid, attrs),
              "id is invalid");
        }
      }
    }
    server.verify(0, anyRequestedFor(anyUrl()));
  }

  @Test
  void percentEncodesPostIdPathSegmentOnce() throws Exception {
    String path = "/posts/a%2Fb%20%2B%40%2Ev1";
    String payload =
        "{\"title\":\"Export filtered report\",\"body_html\":\"<p>x</p>\","
            + "\"board_id\":null,\"assignee_id\":null,\"version\":1}";
    server.stubFor(get(urlEqualTo(path))
        .willReturn(aResponse().withStatus(200).withBody("{\"post\":" + DRAFT_POST + "}")));
    server.stubFor(patch(urlEqualTo(path))
        .withRequestBody(equalTo(payload))
        .willReturn(aResponse().withStatus(200).withBody("{\"post\":" + DRAFT_POST + "}")));
    Map<String, Object> attrs = TestSupport.map(
        "title", "Export filtered report",
        "body_html", "<p>x</p>",
        "board_id", null,
        "assignee_id", null,
        "version", 1);
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        JsonNode found = async
            ? await(client.posts().findAsync("a/b +@.v1"))
            : client.posts().find("a/b +@.v1");
        assertJson(DRAFT_POST, found);
        JsonNode updated = async
            ? await(client.posts().updateAsync("a/b +@.v1", attrs))
            : client.posts().update("a/b +@.v1", attrs);
        assertJson(DRAFT_POST, updated);
      }
    }
    assertGetRequests(path, TestSupport.TOKEN, 2);
    assertNoQuery(path);
    server.verify(2, patchRequestedFor(urlEqualTo(path))
        .withRequestBody(equalTo(payload))
        .withHeader("Content-Type", equalTo("application/json")));
    server.verify(4, anyRequestedFor(anyUrl()));
  }

  @Test
  void mapsAuthenticationBadRequestAndHttp200Failures() throws Exception {
    String updatePayload =
        "{\"title\":\"Export filtered reports\",\"body_html\":\"<p>x</p>\","
            + "\"board_id\":null,\"assignee_id\":null,\"version\":1}";
    server.stubFor(get(urlEqualTo("/posts"))
        .withHeader("Authorization", equalTo("Bearer " + MISSING_TOKEN))
        .willReturn(aResponse().withStatus(401).withBody(AUTH_ERROR)));
    server.stubFor(get(urlEqualTo("/posts/7"))
        .withHeader("Authorization", equalTo("Bearer " + MISSING_TOKEN))
        .willReturn(aResponse().withStatus(401).withBody(AUTH_ERROR)));
    server.stubFor(post(urlEqualTo("/posts"))
        .withHeader("Authorization", equalTo("Bearer " + MISSING_TOKEN))
        .willReturn(aResponse().withStatus(401).withBody(AUTH_ERROR)));
    server.stubFor(patch(urlEqualTo("/posts/7"))
        .withHeader("Authorization", equalTo("Bearer " + MISSING_TOKEN))
        .willReturn(aResponse().withStatus(401).withBody(AUTH_ERROR)));
    server.stubFor(get(urlEqualTo("/posts?q=error200"))
        .willReturn(aResponse().withStatus(200).withBody(ERRORS_200)));
    server.stubFor(get(urlEqualTo("/posts/46"))
        .willReturn(aResponse().withStatus(200).withBody(ERRORS_200)));
    server.stubFor(post(urlEqualTo("/posts"))
        .withRequestBody(equalTo("{\"idea_id\":46}"))
        .willReturn(aResponse().withStatus(200).withBody(ERRORS_200)));
    server.stubFor(patch(urlEqualTo("/posts/46"))
        .withRequestBody(equalTo(updatePayload))
        .willReturn(aResponse().withStatus(200).withBody(ERRORS_200)));
    server.stubFor(get(urlEqualTo("/posts?page=bad"))
        .willReturn(aResponse().withStatus(400).withBody(BAD_REQUEST)));
    Map<String, Object> updateAttrs = TestSupport.map(
        "title", "Export filtered reports",
        "body_html", "<p>x</p>",
        "board_id", null,
        "assignee_id", null,
        "version", 1);
    TestSupport.RecordingPause pause = new TestSupport.RecordingPause();
    try (GistClient client = client();
        GistClient missing = client(MISSING_TOKEN, 0, pause)) {
      for (boolean async : new boolean[] {false, true}) {
        Throwable listAuth = callFailure(
            async, () -> missing.posts().list(), () -> missing.posts().listAsync());
        assertApiError(
            listAuth, AuthenticationError.class, 401, "authentication_failed",
            "Access token is missing in the request", AUTH_ERROR);

        Throwable findAuth = callFailure(
            async, () -> missing.posts().find(7), () -> missing.posts().findAsync(7));
        assertApiError(
            findAuth, AuthenticationError.class, 401, "authentication_failed",
            "Access token is missing in the request", AUTH_ERROR);

        Map<String, Object> ideaAttrs = TestSupport.map("idea_id", 42);
        Throwable createAuth = callFailure(
            async,
            () -> missing.posts().create(ideaAttrs),
            () -> missing.posts().createAsync(ideaAttrs));
        assertApiError(
            createAuth, AuthenticationError.class, 401, "authentication_failed",
            "Access token is missing in the request", AUTH_ERROR);

        Throwable updateAuth = callFailure(
            async,
            () -> missing.posts().update(7, updateAttrs),
            () -> missing.posts().updateAsync(7, updateAttrs));
        assertApiError(
            updateAuth, AuthenticationError.class, 401, "authentication_failed",
            "Access token is missing in the request", AUTH_ERROR);

        Map<String, Object> errorListQuery = TestSupport.map("q", "error200");
        Throwable listError = callFailure(
            async,
            () -> client.posts().list(errorListQuery),
            () -> client.posts().listAsync(errorListQuery));
        assertApiError(
            listError, UnprocessableEntityError.class, 200, null,
            "Something went wrong. Please try again later.", ERRORS_200);

        Throwable findError = callFailure(
            async, () -> client.posts().find(46), () -> client.posts().findAsync(46));
        assertApiError(
            findError, UnprocessableEntityError.class, 200, null,
            "Something went wrong. Please try again later.", ERRORS_200);

        Map<String, Object> errorCreateAttrs = TestSupport.map("idea_id", 46);
        Throwable createError = callFailure(
            async,
            () -> client.posts().create(errorCreateAttrs),
            () -> client.posts().createAsync(errorCreateAttrs));
        assertApiError(
            createError, UnprocessableEntityError.class, 200, null,
            "Something went wrong. Please try again later.", ERRORS_200);

        Throwable updateError = callFailure(
            async,
            () -> client.posts().update(46, updateAttrs),
            () -> client.posts().updateAsync(46, updateAttrs));
        assertApiError(
            updateError, UnprocessableEntityError.class, 200, null,
            "Something went wrong. Please try again later.", ERRORS_200);

        Map<String, Object> badPage = TestSupport.map("page", "bad");
        Throwable badRequestFailure = callFailure(
            async,
            () -> client.posts().list(badPage),
            () -> client.posts().listAsync(badPage));
        assertApiError(
            badRequestFailure, BadRequestError.class, 400, "invalid_parameters",
            "page must be a positive integer", BAD_REQUEST);
      }
      assertTrue(pause.delays.isEmpty());
    }
    assertGetRequestsForToken("/posts", MISSING_TOKEN, 2);
    assertGetRequestsForToken("/posts?q=error200", TestSupport.TOKEN, 2);
    assertGetRequests("/posts/46", TestSupport.TOKEN, 2);
    assertGetRequests("/posts?page=bad", TestSupport.TOKEN, 2);
    server.verify(2, getRequestedFor(urlEqualTo("/posts/7"))
        .withHeader("Authorization", equalTo("Bearer " + MISSING_TOKEN)));
    server.verify(2, postRequestedFor(urlEqualTo("/posts"))
        .withHeader("Authorization", equalTo("Bearer " + MISSING_TOKEN)));
    server.verify(2, patchRequestedFor(urlEqualTo("/posts/7"))
        .withHeader("Authorization", equalTo("Bearer " + MISSING_TOKEN)));
    server.verify(2, postRequestedFor(urlEqualTo("/posts"))
        .withRequestBody(equalTo("{\"idea_id\":46}")));
    server.verify(2, patchRequestedFor(urlEqualTo("/posts/46"))
        .withRequestBody(equalTo(updatePayload)));
    server.verify(18, anyRequestedFor(anyUrl()));
  }

  @Test
  void lostPostWriteResponsesMakeOneAttemptWithRetriesEnabled() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      for (String method : new String[] {"create", "update"}) {
        TestSupport.RecordingPause pause = new TestSupport.RecordingPause();
        try (LocalHttpFixture fixture = LocalHttpFixture.closeWithoutResponse();
            GistClient client =
                TestSupport.clientBuilder(fixture.baseUrl(), 2, pause).build()) {
          Throwable failure;
          String expectedPrefix;
          if ("create".equals(method)) {
            Map<String, Object> attrs = TestSupport.map("idea_id", 42);
            failure = callFailure(
                async,
                () -> client.posts().create(attrs),
                () -> client.posts().createAsync(attrs));
            expectedPrefix = "POST /posts ";
          } else {
            Map<String, Object> attrs = TestSupport.map(
                "title", "Export filtered reports",
                "body_html", "<p>x</p>",
                "board_id", null,
                "assignee_id", null,
                "version", 1);
            failure = callFailure(
                async,
                () -> client.posts().update(7, attrs),
                () -> client.posts().updateAsync(7, attrs));
            expectedPrefix = "PATCH /posts/7 ";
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

  @Test
  void autoPagingStopsWhenPostsNextLinkRepeats() throws Exception {
    String page2Url = "https://api.getgist.com/posts?page=2";
    String page3Url = "https://api.getgist.com/posts?page=3";
    server.stubFor(get(urlEqualTo("/posts?page=1"))
        .willReturn(aResponse().withStatus(200).withBody(
            "{\"posts\":[" + DRAFT_POST + "],\"total_count\":3,"
                + "\"pages\":{\"next\":\"" + page2Url + "\"}}")));
    server.stubFor(get(urlEqualTo("/posts?page=2"))
        .willReturn(aResponse().withStatus(200).withBody(
            "{\"posts\":[" + SECOND_DRAFT_POST + "],\"total_count\":3,"
                + "\"pages\":{\"next\":\"" + page3Url + "\"}}")));
    server.stubFor(get(urlEqualTo("/posts?page=3"))
        .willReturn(aResponse().withStatus(200).withBody(
            "{\"posts\":[" + LIVE_POST + "],\"total_count\":3,"
                + "\"pages\":{\"next\":\"" + page2Url + "\"}}")));
    try (GistClient client = client()) {
      Page first = client.posts().list(TestSupport.map("page", 1));
      assertEquals(List.of(7), postIds(first.records()));
      assertTrue(first.hasNextPage());
      assertEquals(0, server.findAll(getRequestedFor(urlEqualTo("/posts?page=2"))).size());
      assertEquals(List.of(7, 9, 8), postIds(first.autoPagingIterable()));
    }
    assertGetRequests("/posts?page=1", TestSupport.TOKEN, 1);
    assertGetRequests("/posts?page=2", TestSupport.TOKEN, 1);
    assertGetRequests("/posts?page=3", TestSupport.TOKEN, 1);
    server.verify(3, anyRequestedFor(anyUrl()));
  }

  @Test
  void listNextLinksUseConfiguredOriginForForeignHosts() throws Exception {
    server.stubFor(get(urlEqualTo("/posts?page=1"))
        .willReturn(aResponse().withStatus(200).withBody(
            "{\"posts\":[" + DRAFT_POST + "],\"total_count\":2,"
                + "\"pages\":{\"next\":\"https://evil.example/posts?page=2\"}}")));
    server.stubFor(get(urlEqualTo("/posts?page=2"))
        .withHeader("Authorization", equalTo("Bearer tok"))
        .willReturn(aResponse().withStatus(200).withBody(
            "{\"posts\":[" + SECOND_DRAFT_POST + "],\"total_count\":2,\"pages\":{}}")));
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        Page first = async
            ? awaitPage(client.posts().listAsync(TestSupport.map("page", 1)))
            : client.posts().list(TestSupport.map("page", 1));
        Page second = nextPage(first, async);
        assertNotNull(second);
        assertEquals(List.of(9), postIds(second.records()));
        assertTrue(second.pages().isEmpty());
      }
    }
    assertGetRequests("/posts?page=1", TestSupport.TOKEN, 2);
    assertGetRequests("/posts?page=2", TestSupport.TOKEN, 2);
    server.verify(4, anyRequestedFor(anyUrl()));
  }

  @Test
  void listNextLinksRejectInvalidSchemesWithoutLeakingToken() throws Exception {
    server.stubFor(get(urlEqualTo("/posts?q=bad"))
        .willReturn(aResponse().withStatus(200).withBody(
            "{\"posts\":[" + DRAFT_POST + "],\"pages\":{\"next\":\"mailto:x\"}}")));
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        Page first = async
            ? awaitPage(client.posts().listAsync(TestSupport.map("q", "bad")))
            : client.posts().list(TestSupport.map("q", "bad"));
        Throwable failure;
        if (!async) {
          Error error = assertThrows(Error.class, first::nextPage);
          assertEquals(Error.class, error.getClass());
          assertTrue(error.getMessage().contains("Invalid pagination link"), error.getMessage());
          assertFalse(error.getMessage().contains("tok"), error.getMessage());
        } else {
          failure = asyncFailure(first.nextPageAsync());
          assertEquals(Error.class, failure.getClass());
          assertTrue(
              failure.getMessage().contains("Invalid pagination link"), failure.getMessage());
          assertFalse(failure.getMessage().contains("tok"), failure.getMessage());
        }
      }
    }
    assertGetRequests("/posts?q=bad", TestSupport.TOKEN, 2);
    server.verify(2, anyRequestedFor(anyUrl()));
  }

  @Test
  void listAsyncAndNextPageAsyncCancellationMarksFuturesCancelledWithoutReplay()
      throws Exception {
    TestSupport.RecordingPause listPause = new TestSupport.RecordingPause();
    try (LocalHttpFixture fixture = LocalHttpFixture.stallHeaders()) {
      try (GistClient client =
          TestSupport.clientBuilder(fixture.baseUrl(), 2, listPause).build()) {
        CompletableFuture<Page> future = client.posts().listAsync();
        assertTrue(fixture.awaitRequestReceived(2, TimeUnit.SECONDS));
        assertTrue(future.cancel(true));
        assertTrue(future.isCancelled());
        Thread.sleep(150);
        assertEquals(1, fixture.connectionCount());
        assertTrue(listPause.delays.isEmpty());
      }
    }

    TestSupport.RecordingPause pagePause = new TestSupport.RecordingPause();
    String pageWithNext =
        "{\"posts\":[" + DRAFT_POST + "],\"pages\":{\"next\":\"/posts?page=2\"}}";
    try (ScriptedHttpFixture fixture = new ScriptedHttpFixture(
        ScriptedHttpFixture.respond(200, pageWithNext), ScriptedHttpFixture.stall())) {
      try (GistClient client =
          TestSupport.clientBuilder(fixture.baseUrl(), 2, pagePause).build()) {
        Page page = client.posts().list();
        CompletableFuture<Page> pending = page.nextPageAsync();
        assertTrue(fixture.awaitRequestCount(2, 2, TimeUnit.SECONDS));
        assertTrue(pending.cancel(true));
        assertTrue(pending.isCancelled());
        Thread.sleep(150);
        assertEquals(2, fixture.connectionCount());
        assertTrue(pagePause.delays.isEmpty());
      }
    }
  }
}
