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

/** Insight listing, retrieval, capture, editing and transcript extraction, RES-389 to RES-400. */
@ExtendWith(ExecutedCaseTracker.class)
class InsightsTest {
  private static final String EXTERNAL_INSIGHT =
      "{\"id\":42,\"origin\":\"external\",\"quote\":\"Export all results\","
          + "\"kind\":\"asked\",\"said_at\":\"2026-12-01T09:00:00.000Z\","
          + "\"source_name\":\"Requests\",\"source_url\":\"https://example.org/cases/12\","
          + "\"external_id\":\"case-12\",\"conversation_id\":null,\"message_id\":null,"
          + "\"quote_start\":null,\"quote_length\":null,\"idea_id\":7,"
          + "\"contact_id\":9,\"found_by_ai\":false}";
  private static final String GIST_INSIGHT =
      "{\"id\":43,\"origin\":\"gist\",\"quote\":\"Export\",\"kind\":\"asked\","
          + "\"said_at\":\"2026-12-02T10:00:00.000Z\",\"source_name\":null,"
          + "\"source_url\":null,\"external_id\":null,\"conversation_id\":42,"
          + "\"message_id\":7,\"quote_start\":0,\"quote_length\":6,\"idea_id\":7,"
          + "\"contact_id\":9,\"found_by_ai\":false}";
  private static final String SECOND_INSIGHT =
      EXTERNAL_INSIGHT.replace("\"id\":42", "\"id\":44")
          .replace("Export all results", "Export selected rows");
  private static final String THIRD_INSIGHT =
      EXTERNAL_INSIGHT.replace("\"id\":42", "\"id\":45")
          .replace("Export all results", "Export");
  private static final String READ_ONLY = "sk-gist-read-only";
  private static final String OAUTH_READ = "oauth-read-ideas";
  private static final String INVALID_RECORD =
      "{\"errors\":[{\"code\":\"invalid_record\","
          + "\"message\":\"Invalid Feedback parameters\"}]}";
  private static final String FORBIDDEN =
      "{\"errors\":[{\"code\":\"action_forbidden\","
          + "\"message\":\"Feedback access denied\"}]}";
  private static final String READ_ONLY_ERROR =
      "{\"errors\":[{\"code\":\"action_forbidden\","
          + "\"message\":\"This API key is read only\"}]}";
  private static final String NOT_FOUND =
      "{\"errors\":[{\"code\":\"not_found\",\"field\":null,\"value\":null,"
          + "\"message\":\"Couldn't find Insight\"}]}";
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

  private static List<Integer> insightIds(Iterable<JsonNode> records) {
    List<Integer> ids = new ArrayList<>();
    for (JsonNode record : records) {
      ids.add(record.get("id").asInt());
    }
    return ids;
  }

  @Test
  @Tag("RES-389")
  void listSendsFiltersAndPagingAndReturnsInsightsPage() throws Exception {
    String path =
        "/insights?q=Export+report&origin=external&source_name=Support+call"
            + "&kind=asked&idea_id=7&page=2&per_page=20";
    String url = "https://api.getgist.com" + path;
    server.stubFor(get(urlEqualTo(path))
        .willReturn(aResponse().withStatus(200).withBody(
            "{\"insights\":[" + EXTERNAL_INSIGHT + "],\"total_count\":1,"
                + "\"pages\":{\"first\":\"" + url + "\",\"last\":\"" + url + "\"}}")));
    Map<String, Object> query = TestSupport.map(
        "q", "Export report",
        "origin", "external",
        "source_name", "Support call",
        "kind", "asked",
        "idea_id", 7,
        "page", 2,
        "per_page", 20);
    Map<String, Object> snapshot = new LinkedHashMap<>(query);
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        Page page = async
            ? awaitPage(client.insights().listAsync(query))
            : client.insights().list(query);
        assertInstanceOf(Page.class, page);
        assertEquals(1, page.size());
        assertFalse(page.isEmpty());
        assertJson(EXTERNAL_INSIGHT, page.get(0));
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
    server.verify(2, anyRequestedFor(anyUrl()));
  }

  @Test
  @Tag("RES-390")
  void listAppliesDateFiltersAcrossNextPageAndKeepsTotalCountOnWire() throws Exception {
    String firstPath = "/insights?from=2026-01-01&to=2026-02-01&page=1&per_page=1";
    String nextPath = "/insights?from=2026-01-01&to=2026-02-01&page=2&per_page=1";
    String firstUrl = "https://api.getgist.com" + firstPath;
    String nextUrl = "https://api.getgist.com" + nextPath;
    server.stubFor(get(urlEqualTo(firstPath))
        .willReturn(aResponse().withStatus(200).withBody(
            "{\"insights\":[" + EXTERNAL_INSIGHT + "],\"total_count\":2,"
                + "\"pages\":{\"first\":\"" + firstUrl + "\",\"next\":\"" + nextUrl + "\","
                + "\"last\":\"" + nextUrl + "\"}}")));
    server.stubFor(get(urlEqualTo(nextPath))
        .willReturn(aResponse().withStatus(200).withBody(
            "{\"insights\":[" + SECOND_INSIGHT + "],\"total_count\":2,\"pages\":{}}")));
    Map<String, Object> query = TestSupport.map(
        "from", "2026-01-01", "to", "2026-02-01", "page", 1, "per_page", 1);
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        int nextRequestsBefore = server.findAll(getRequestedFor(urlEqualTo(nextPath))).size();
        Page first = async
            ? awaitPage(client.insights().listAsync(query))
            : client.insights().list(query);
        assertEquals(1, first.size());
        assertJson(EXTERNAL_INSIGHT, first.get(0));
        assertEquals(firstUrl, first.pages().get("first").asText());
        assertEquals(nextUrl, first.pages().get("next").asText());
        assertEquals(nextUrl, first.pages().get("last").asText());
        assertEquals(3, first.pages().size());
        assertFalse(first.pages().has("total_count"));
        assertTrue(first.hasNextPage());
        assertEquals(
            nextRequestsBefore, server.findAll(getRequestedFor(urlEqualTo(nextPath))).size());

        Page second = nextPage(first, async);
        assertNotNull(second);
        assertEquals(1, second.size());
        assertJson(SECOND_INSIGHT, second.get(0));
        assertTrue(second.pages().isEmpty());
        assertFalse(second.hasNextPage());
        assertNull(nextPage(second, async));
      }
    }
    assertEquals(4, query.size());
    assertGetRequests(firstPath, TestSupport.TOKEN, 2);
    assertGetRequests(nextPath, TestSupport.TOKEN, 2);
    server.verify(4, anyRequestedFor(anyUrl()));
  }

  @Test
  @Tag("RES-391")
  void findFetchesInsightByIdAndUnwrapsInsightEnvelope() throws Exception {
    server.stubFor(get(urlEqualTo("/insights/42"))
        .willReturn(aResponse().withStatus(200).withBody(
            "{\"insight\":" + EXTERNAL_INSIGHT + ",\"extra\":\"ignored\"}")));
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        JsonNode insight = async
            ? await(client.insights().findAsync(42))
            : client.insights().find(42);
        assertJson(EXTERNAL_INSIGHT, insight);
        assertNull(insight.get("insight"));
        assertNull(insight.get("extra"));
        assertEquals(42, insight.get("id").asInt());
        assertEquals("external", insight.get("origin").asText());
        assertEquals(7, insight.get("idea_id").asInt());
        assertEquals(9, insight.get("contact_id").asInt());
        assertFalse(insight.get("found_by_ai").asBoolean());
        assertEquals("https://example.org/cases/12", insight.get("source_url").asText());
        assertTrue(insight.get("conversation_id").isNull());
        assertTrue(insight.get("message_id").isNull());
        assertTrue(insight.get("quote_start").isNull());
        assertTrue(insight.get("quote_length").isNull());
      }
    }
    assertGetRequests("/insights/42", TestSupport.TOKEN, 2);
    server.verify(2, anyRequestedFor(anyUrl()));
  }

  @Test
  @Tag("RES-392")
  void findAllowsReadOnlyKeysAndSurfacesPermissionDenial() throws Exception {
    server.stubFor(get(urlEqualTo("/insights/42"))
        .withHeader("Authorization", equalTo("Bearer " + READ_ONLY))
        .willReturn(aResponse().withStatus(200).withBody(
            "{\"insight\":" + EXTERNAL_INSIGHT + "}")));
    server.stubFor(get(urlEqualTo("/insights/43"))
        .withHeader("Authorization", equalTo("Bearer oauth-no-insights"))
        .willReturn(aResponse().withStatus(403).withBody(FORBIDDEN)));
    TestSupport.RecordingPause pause = new TestSupport.RecordingPause();
    try (GistClient readOnly = client(READ_ONLY, 0, pause);
        GistClient oauth = client("oauth-no-insights", 0, pause)) {
      for (boolean async : new boolean[] {false, true}) {
        JsonNode allowed = async
            ? await(readOnly.insights().findAsync(42))
            : readOnly.insights().find(42);
        assertJson(EXTERNAL_INSIGHT, allowed);

        Throwable denied = callFailure(
            async,
            () -> oauth.insights().find(43),
            () -> oauth.insights().findAsync(43));
        assertApiError(
            denied, PermissionError.class, 403, "action_forbidden",
            "Feedback access denied", FORBIDDEN);
      }
    }
    assertTrue(pause.delays.isEmpty());
    assertGetRequests("/insights/42", READ_ONLY, 2);
    assertGetRequests("/insights/43", "oauth-no-insights", 2);
    server.verify(4, anyRequestedFor(anyUrl()));
  }

  @Test
  @Tag("RES-393")
  void createCapturesExternalEvidenceAndUnwrapsInsightEnvelope() throws Exception {
    String payload =
        "{\"origin\":\"external\",\"kind\":\"asked\",\"quote\":\"Export all results\","
            + "\"said_at\":\"2026-12-01T09:00:00Z\",\"source_name\":\"Requests\","
            + "\"source_url\":\"https://example.org/cases/12\",\"external_id\":\"case-12\","
            + "\"idea_id\":7,\"contact_id\":9,\"request_id\":\"case-12\"}";
    server.stubFor(post(urlEqualTo("/insights"))
        .withRequestBody(equalTo(payload))
        .willReturn(aResponse().withStatus(200).withBody(
            "{\"insight\":" + EXTERNAL_INSIGHT + "}")));
    Map<String, Object> attrs = TestSupport.map(
        "origin", "external",
        "kind", "asked",
        "quote", "Export all results",
        "said_at", "2026-12-01T09:00:00Z",
        "source_name", "Requests",
        "source_url", "https://example.org/cases/12",
        "external_id", "case-12",
        "idea_id", 7,
        "contact_id", 9,
        "request_id", "case-12");
    Map<String, Object> snapshot = new LinkedHashMap<>(attrs);
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        JsonNode insight = async
            ? await(client.insights().createAsync(attrs))
            : client.insights().create(attrs);
        assertJson(EXTERNAL_INSIGHT, insight);
        assertNull(insight.get("insight"));
        assertEquals(42, insight.get("id").asInt());
      }
    }
    assertEquals(snapshot, attrs);
    assertEquals(10, attrs.size());
    server.verify(2, postRequestedFor(urlEqualTo("/insights"))
        .withRequestBody(equalTo(payload))
        .withHeader("Content-Type", equalTo("application/json"))
        .withHeader("Authorization", equalTo("Bearer tok")));
    server.verify(2, anyRequestedFor(anyUrl()));
    server.verify(0, getRequestedFor(anyUrl()));
    assertNoQuery("/insights");
  }

  @Test
  @Tag("RES-394")
  void createCapturesGistQuoteWithZeroOffsetsAndSurfacesDisabledExternalAndConflicts()
      throws Exception {
    String gistPayload =
        "{\"origin\":\"gist\",\"conversation_id\":42,\"message_id\":7,\"quote\":\"Export\","
            + "\"quote_start\":0,\"quote_length\":6,\"kind\":\"asked\",\"idea_id\":7,"
            + "\"request_id\":\"gist-1\"}";
    String conflictPayload =
        gistPayload.replace("\"kind\":\"asked\"", "\"kind\":\"struggled\"");
    String disabledPayload =
        "{\"origin\":\"external\",\"kind\":\"asked\",\"quote\":\"Export\","
            + "\"said_at\":\"2026-12-01T09:00:00Z\",\"request_id\":\"disabled-1\"}";
    String conflict =
        "{\"errors\":[{\"code\":\"not_unique\",\"field\":\"request_id\",\"value\":null,"
            + "\"message\":\"Request already used\"}]}";
    server.stubFor(post(urlEqualTo("/insights"))
        .withRequestBody(equalTo(gistPayload))
        .willReturn(aResponse().withStatus(200).withBody(
            "{\"insight\":" + GIST_INSIGHT + "}")));
    server.stubFor(post(urlEqualTo("/insights"))
        .withRequestBody(equalTo(conflictPayload))
        .willReturn(aResponse().withStatus(409).withBody(conflict)));
    server.stubFor(post(urlEqualTo("/insights"))
        .withRequestBody(equalTo(disabledPayload))
        .willReturn(aResponse().withStatus(404).withBody(NOT_FOUND)));
    Map<String, Object> gistAttrs = TestSupport.map(
        "origin", "gist",
        "conversation_id", 42,
        "message_id", 7,
        "quote", "Export",
        "quote_start", 0,
        "quote_length", 6,
        "kind", "asked",
        "idea_id", 7,
        "request_id", "gist-1");
    Map<String, Object> gistSnapshot = new LinkedHashMap<>(gistAttrs);
    Map<String, Object> conflictAttrs = new LinkedHashMap<>(gistAttrs);
    conflictAttrs.put("kind", "struggled");
    Map<String, Object> conflictSnapshot = new LinkedHashMap<>(conflictAttrs);
    Map<String, Object> disabledAttrs = TestSupport.map(
        "origin", "external",
        "kind", "asked",
        "quote", "Export",
        "said_at", "2026-12-01T09:00:00Z",
        "request_id", "disabled-1");
    Map<String, Object> disabledSnapshot = new LinkedHashMap<>(disabledAttrs);
    TestSupport.RecordingPause pause = new TestSupport.RecordingPause();
    try (GistClient client = client();
        GistClient retrying = client(TestSupport.TOKEN, 2, pause)) {
      for (boolean async : new boolean[] {false, true}) {
        JsonNode insight = async
            ? await(client.insights().createAsync(gistAttrs))
            : client.insights().create(gistAttrs);
        assertJson(GIST_INSIGHT, insight);
        assertNull(insight.get("insight"));
        assertEquals("gist", insight.get("origin").asText());
        assertEquals("Export", insight.get("quote").asText());
        assertEquals(0, insight.get("quote_start").asInt());
        assertEquals(6, insight.get("quote_length").asInt());
        assertEquals("Export", insight.get("quote").asText());
        assertTrue(insight.get("source_url").isNull());

        Throwable conflictFailure = callFailure(
            async,
            () -> retrying.insights().create(conflictAttrs),
            () -> retrying.insights().createAsync(conflictAttrs));
        assertApiError(
            conflictFailure, ApiError.class, 409, "not_unique",
            "Request already used", conflict);
        ApiError conflictError = (ApiError) conflictFailure;
        assertEquals(1, conflictError.getErrors().size());
        assertEquals(
            "request_id", conflictError.getErrors().get(0).get("field").asText());
        assertTrue(conflictError.getErrors().get(0).get("value").isNull());
        assertTrue(pause.delays.isEmpty());

        Throwable disabledFailure = callFailure(
            async,
            () -> client.insights().create(disabledAttrs),
            () -> client.insights().createAsync(disabledAttrs));
        assertApiError(
            disabledFailure, NotFoundError.class, 404, "not_found",
            "Couldn't find Insight", NOT_FOUND);
        NotFoundError disabledError = (NotFoundError) disabledFailure;
        assertTrue(disabledError.getErrors().get(0).get("field").isNull());
        assertTrue(disabledError.getErrors().get(0).get("value").isNull());
      }
    }
    assertEquals(gistSnapshot, gistAttrs);
    assertEquals(conflictSnapshot, conflictAttrs);
    assertEquals(disabledSnapshot, disabledAttrs);
    assertEquals(9, gistAttrs.size());
    assertEquals(0, ((Number) gistAttrs.get("quote_start")).intValue());
    assertEquals(6, ((Number) gistAttrs.get("quote_length")).intValue());
    assertEquals("struggled", conflictAttrs.get("kind"));
    for (String payload : new String[] {gistPayload, conflictPayload, disabledPayload}) {
      server.verify(2, postRequestedFor(urlEqualTo("/insights"))
          .withRequestBody(equalTo(payload))
          .withHeader("Content-Type", equalTo("application/json"))
          .withHeader("Authorization", equalTo("Bearer tok")));
    }
    server.verify(6, anyRequestedFor(anyUrl()));
    server.verify(0, getRequestedFor(anyUrl()));
    assertNoQuery("/insights");
  }

  @Test
  @Tag("RES-395")
  void updatePatchesExternalInsightFieldsAndUnwrapsInsightEnvelope() throws Exception {
    String payload =
        "{\"kind\":\"struggled\",\"quote\":\"Export all rows\","
            + "\"said_at\":\"2026-12-02T10:00:00Z\",\"source_name\":\"Support call\","
            + "\"source_url\":\"https://example.org/cases/13\",\"external_id\":\"case-13\","
            + "\"contact_id\":9,\"idea_id\":8}";
    String updated =
        "{\"id\":42,\"origin\":\"external\",\"quote\":\"Export all rows\","
            + "\"kind\":\"struggled\",\"said_at\":\"2026-12-02T10:00:00.000Z\","
            + "\"source_name\":\"Support call\","
            + "\"source_url\":\"https://example.org/cases/13\",\"external_id\":\"case-13\","
            + "\"conversation_id\":null,\"message_id\":null,\"quote_start\":null,"
            + "\"quote_length\":null,\"idea_id\":8,\"contact_id\":9,\"found_by_ai\":false}";
    server.stubFor(patch(urlEqualTo("/insights/42"))
        .withRequestBody(equalTo(payload))
        .willReturn(aResponse().withStatus(200).withBody(
            "{\"insight\":" + updated + "}")));
    Map<String, Object> attrs = TestSupport.map(
        "kind", "struggled",
        "quote", "Export all rows",
        "said_at", "2026-12-02T10:00:00Z",
        "source_name", "Support call",
        "source_url", "https://example.org/cases/13",
        "external_id", "case-13",
        "contact_id", 9,
        "idea_id", 8);
    Map<String, Object> snapshot = new LinkedHashMap<>(attrs);
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        JsonNode insight = async
            ? await(client.insights().updateAsync(42, attrs))
            : client.insights().update(42, attrs);
        assertJson(updated, insight);
        assertNull(insight.get("insight"));
        assertEquals("Export all rows", insight.get("quote").asText());
        assertEquals(8, insight.get("idea_id").asInt());
        assertEquals(9, insight.get("contact_id").asInt());
      }
    }
    assertEquals(snapshot, attrs);
    assertEquals(8, attrs.size());
    server.verify(2, patchRequestedFor(urlEqualTo("/insights/42"))
        .withRequestBody(equalTo(payload))
        .withHeader("Content-Type", equalTo("application/json"))
        .withHeader("Authorization", equalTo("Bearer tok")));
    server.verify(2, anyRequestedFor(anyUrl()));
    server.verify(0, getRequestedFor(anyUrl()));
    assertNoQuery("/insights/42");
  }

  @Test
  @Tag("RES-396")
  void updatePreservesExplicitNullIdeaAndSourceUrl() throws Exception {
    String payload = "{\"idea_id\":null,\"source_url\":null}";
    String cleared =
        "{\"id\":42,\"origin\":\"external\",\"quote\":\"Export all results\","
            + "\"kind\":\"asked\",\"said_at\":\"2026-12-01T09:00:00.000Z\","
            + "\"source_name\":\"Requests\",\"source_url\":null,\"external_id\":\"case-12\","
            + "\"conversation_id\":null,\"message_id\":null,\"quote_start\":null,"
            + "\"quote_length\":null,\"idea_id\":null,\"contact_id\":9,\"found_by_ai\":false}";
    server.stubFor(patch(urlEqualTo("/insights/42"))
        .withRequestBody(equalTo(payload))
        .willReturn(aResponse().withStatus(200).withBody(
            "{\"insight\":" + cleared + "}")));
    Map<String, Object> attrs = new LinkedHashMap<>();
    attrs.put("idea_id", null);
    attrs.put("source_url", null);
    Map<String, Object> snapshot = new LinkedHashMap<>(attrs);
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        JsonNode insight = async
            ? await(client.insights().updateAsync(42, attrs))
            : client.insights().update(42, attrs);
        assertJson(cleared, insight);
        assertTrue(insight.get("idea_id").isNull());
        assertTrue(insight.get("source_url").isNull());
      }
    }
    assertEquals(snapshot, attrs);
    assertEquals(2, attrs.size());
    assertTrue(attrs.containsKey("idea_id"));
    assertTrue(attrs.containsKey("source_url"));
    assertNull(attrs.get("idea_id"));
    assertNull(attrs.get("source_url"));
    server.verify(2, patchRequestedFor(urlEqualTo("/insights/42"))
        .withRequestBody(equalTo(payload))
        .withHeader("Content-Type", equalTo("application/json"))
        .withHeader("Authorization", equalTo("Bearer tok")));
    server.verify(2, anyRequestedFor(anyUrl()));
    server.verify(0, getRequestedFor(anyUrl()));
    assertNoQuery("/insights/42");
  }

  @Test
  @Tag("RES-397")
  void extractSubmitsConfirmedOrderedTranscriptAndUnwrapsQueuedExtraction() throws Exception {
    String payload =
        "{\"request_id\":\"interview-42\",\"confirm\":true,\"messages\":["
            + "{\"from\":\"teammate\",\"text\":\"We export every Friday.\"},"
            + "{\"from\":\"customer\",\"text\":\"Need a calendar for me@example.org\"},"
            + "{\"from\":\"assistant\",\"text\":\"I can share a sample.\"}]}";
    String queued = "{\"status\":\"queued\"}";
    server.stubFor(post(urlEqualTo("/insights/extractions"))
        .withRequestBody(equalTo(payload))
        .withHeader("Authorization", equalTo("Bearer " + TestSupport.TOKEN))
        .withHeader("Content-Type", equalTo("application/json"))
        .willReturn(aResponse().withStatus(200).withBody("{\"extraction\":" + queued + "}")));
    List<Map<String, Object>> messages = List.of(
        TestSupport.map("from", "teammate", "text", "We export every Friday."),
        TestSupport.map("from", "customer", "text", "Need a calendar for me@example.org"),
        TestSupport.map("from", "assistant", "text", "I can share a sample."));
    List<Map<String, Object>> originalMessages = List.of(
        new LinkedHashMap<>(messages.get(0)),
        new LinkedHashMap<>(messages.get(1)),
        new LinkedHashMap<>(messages.get(2)));
    Map<String, Object> attrs = new LinkedHashMap<>();
    attrs.put("request_id", "interview-42");
    attrs.put("confirm", true);
    attrs.put("messages", messages);
    Map<String, Object> snapshot = new LinkedHashMap<>(attrs);
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        JsonNode result = async
            ? await(client.insights().extractAsync(attrs))
            : client.insights().extract(attrs);
        assertJson(queued, result);
        assertNull(result.get("extraction"));
        assertEquals("queued", result.get("status").asText());
      }
    }
    assertEquals(snapshot, attrs);
    assertEquals(List.of("request_id", "confirm", "messages"), new ArrayList<>(attrs.keySet()));
    assertEquals(3, attrs.size());
    assertEquals("interview-42", attrs.get("request_id"));
    assertEquals(true, attrs.get("confirm"));
    assertEquals(originalMessages, messages);
    List<LoggedRequest> requests = server.findAll(
        postRequestedFor(urlEqualTo("/insights/extractions"))
            .withHeader("Authorization", equalTo("Bearer " + TestSupport.TOKEN))
            .withHeader("Content-Type", equalTo("application/json")));
    assertEquals(2, requests.size());
    for (LoggedRequest request : requests) {
      assertEquals(payload, request.getBodyAsString());
      JsonNode body = Json.parse(request.getBodyAsString());
      assertEquals("interview-42", body.get("request_id").asText());
      assertTrue(body.get("confirm").isBoolean());
      assertTrue(body.get("confirm").asBoolean());
      assertEquals(3, body.get("messages").size());
      List<String> fromOrder = new ArrayList<>();
      for (int i = 0; i < 3; i++) {
        JsonNode message = body.get("messages").get(i);
        assertEquals(2, message.size());
        assertTrue(message.has("from"));
        assertTrue(message.has("text"));
        fromOrder.add(message.get("from").asText());
      }
      assertEquals(List.of("teammate", "customer", "assistant"), fromOrder);
      assertEquals("Need a calendar for me@example.org",
          body.get("messages").get(1).get("text").asText());
    }
    server.verify(2, anyRequestedFor(anyUrl()));
    server.verify(0, getRequestedFor(anyUrl()));
    assertNoQuery("/insights/extractions");
  }

  @Test
  @Tag("RES-398")
  void extractKeepsConfirmationAndCallerRequestIdExplicitAndSurfacesErrorsAndRetriesWithoutLeaks()
      throws Exception {
    String marker = "Need a calendar for me@example.org";
    String messagesPayload =
        "[{\"from\":\"teammate\",\"text\":\"We export every Friday.\"},"
            + "{\"from\":\"customer\",\"text\":\"" + marker + "\"}]";
    String missingConfirmPayload =
        "{\"request_id\":\"interview-43\",\"messages\":" + messagesPayload + "}";
    String falseConfirmPayload =
        "{\"request_id\":\"interview-44\",\"confirm\":false,\"messages\":" + messagesPayload + "}";
    String noRequestIdPayload = "{\"confirm\":true,\"messages\":" + messagesPayload + "}";
    String validPayload =
        "{\"request_id\":\"interview-45\",\"confirm\":true,\"messages\":" + messagesPayload + "}";
    String conflictPayload =
        "{\"request_id\":\"interview-45\",\"confirm\":true,"
            + "\"messages\":[{\"from\":\"customer\",\"text\":\"Other transcript\"}]}";
    String retryPayload =
        "{\"request_id\":\"retry-1\",\"confirm\":true,\"messages\":" + messagesPayload + "}";
    String failedPayload =
        "{\"request_id\":\"fail-1\",\"confirm\":true,\"messages\":" + messagesPayload + "}";
    String timeoutPayload =
        "{\"request_id\":\"timeout-1\",\"confirm\":true,\"messages\":" + messagesPayload + "}";
    String conflict =
        "{\"errors\":[{\"code\":\"not_unique\",\"field\":\"request_id\",\"value\":null,"
            + "\"message\":\"Request already used\"}]}";
    String unavailable = "{\"status\":\"error\",\"errors\":\"Unavailable\"}";
    String completed =
        "{\"status\":\"completed\",\"candidates\":[{\"quote\":\"Need a calendar\"}]}";
    List<Map<String, Object>> messages = List.of(
        TestSupport.map("from", "teammate", "text", "We export every Friday."),
        TestSupport.map("from", "customer", "text", marker));
    List<Map<String, Object>> originalMessages = List.of(
        new LinkedHashMap<>(messages.get(0)),
        new LinkedHashMap<>(messages.get(1)));
    Map<String, Object> missingConfirm = new LinkedHashMap<>();
    missingConfirm.put("request_id", "interview-43");
    missingConfirm.put("messages", messages);
    Map<String, Object> falseConfirm = new LinkedHashMap<>();
    falseConfirm.put("request_id", "interview-44");
    falseConfirm.put("confirm", false);
    falseConfirm.put("messages", messages);
    Map<String, Object> noRequestId = new LinkedHashMap<>();
    noRequestId.put("confirm", true);
    noRequestId.put("messages", messages);
    Map<String, Object> validAttrs = new LinkedHashMap<>();
    validAttrs.put("request_id", "interview-45");
    validAttrs.put("confirm", true);
    validAttrs.put("messages", messages);
    Map<String, Object> conflictAttrs = new LinkedHashMap<>();
    conflictAttrs.put("request_id", "interview-45");
    conflictAttrs.put("confirm", true);
    conflictAttrs.put(
        "messages", List.of(TestSupport.map("from", "customer", "text", "Other transcript")));
    Map<String, Object> retryAttrs = new LinkedHashMap<>();
    retryAttrs.put("request_id", "retry-1");
    retryAttrs.put("confirm", true);
    retryAttrs.put("messages", messages);
    Map<String, Object> failedAttrs = new LinkedHashMap<>();
    failedAttrs.put("request_id", "fail-1");
    failedAttrs.put("confirm", true);
    failedAttrs.put("messages", messages);
    Map<String, Object> timeoutAttrs = new LinkedHashMap<>();
    timeoutAttrs.put("request_id", "timeout-1");
    timeoutAttrs.put("confirm", true);
    timeoutAttrs.put("messages", messages);

    for (boolean async : new boolean[] {false, true}) {
      server.resetAll();
      for (String invalidPayload : new String[] {
          missingConfirmPayload, falseConfirmPayload, noRequestIdPayload}) {
        server.stubFor(post(urlEqualTo("/insights/extractions"))
            .withRequestBody(equalTo(invalidPayload))
            .willReturn(aResponse().withStatus(422).withBody(INVALID_RECORD)));
      }
      server.stubFor(post(urlEqualTo("/insights/extractions"))
          .withRequestBody(equalTo(validPayload))
          .withHeader("Authorization", equalTo("Bearer " + READ_ONLY))
          .willReturn(aResponse().withStatus(403).withBody(READ_ONLY_ERROR)));
      server.stubFor(post(urlEqualTo("/insights/extractions"))
          .withRequestBody(equalTo(conflictPayload))
          .willReturn(aResponse().withStatus(409).withBody(conflict)));
      String retryScenario = "insights-extract-429-" + async;
      server.stubFor(post(urlEqualTo("/insights/extractions"))
          .withRequestBody(equalTo(retryPayload))
          .inScenario(retryScenario)
          .whenScenarioStateIs(STARTED)
          .willSetStateTo("done")
          .willReturn(aResponse().withStatus(429)
              .withBody("{\"message\":\"Too many requests\"}")));
      server.stubFor(post(urlEqualTo("/insights/extractions"))
          .withRequestBody(equalTo(retryPayload))
          .inScenario(retryScenario)
          .whenScenarioStateIs("done")
          .willReturn(aResponse().withStatus(200)
              .withBody("{\"extraction\":" + completed + "}")));
      server.stubFor(post(urlEqualTo("/insights/extractions"))
          .withRequestBody(equalTo(failedPayload))
          .willReturn(aResponse().withStatus(503).withBody(unavailable)));

      TestSupport.RecordingPause pause = new TestSupport.RecordingPause();
      try (GistClient client = client();
          GistClient retrying = client(TestSupport.TOKEN, 2, pause);
          GistClient readOnly = client(READ_ONLY, 0, pause)) {
        for (Map<String, Object> invalidAttrs
            : List.of(missingConfirm, falseConfirm, noRequestId)) {
          Throwable failure = callFailure(
              async,
              () -> client.insights().extract(invalidAttrs),
              () -> client.insights().extractAsync(invalidAttrs));
          assertApiError(
              failure, UnprocessableEntityError.class, 422, "invalid_record",
              "Invalid Feedback parameters", INVALID_RECORD);
          assertNoSecrets(failure.getMessage(), marker, TestSupport.TOKEN);
        }

        Throwable readOnlyFailure = callFailure(
            async,
            () -> readOnly.insights().extract(validAttrs),
            () -> readOnly.insights().extractAsync(validAttrs));
        assertApiError(
            readOnlyFailure, PermissionError.class, 403, "action_forbidden",
            "This API key is read only", READ_ONLY_ERROR);
        assertNoSecrets(readOnlyFailure.getMessage(), marker, READ_ONLY, TestSupport.TOKEN);

        Throwable conflictFailure = callFailure(
            async,
            () -> retrying.insights().extract(conflictAttrs),
            () -> retrying.insights().extractAsync(conflictAttrs));
        assertApiError(
            conflictFailure, ApiError.class, 409, "not_unique",
            "Request already used", conflict);
        ApiError conflictError = (ApiError) conflictFailure;
        assertEquals(1, conflictError.getErrors().size());
        assertEquals("request_id", conflictError.getErrors().get(0).get("field").asText());
        assertTrue(conflictError.getErrors().get(0).get("value").isNull());
        assertNoSecrets(conflictError.getMessage(), marker, TestSupport.TOKEN);
        assertTrue(pause.delays.isEmpty());

        JsonNode retried = async
            ? await(retrying.insights().extractAsync(retryAttrs))
            : retrying.insights().extract(retryAttrs);
        assertJson(completed, retried);
        assertNull(retried.get("extraction"));
        assertEquals("completed", retried.get("status").asText());
        assertEquals(1, retried.get("candidates").size());
        assertEquals(1, pause.delays.size());
        assertEquals(Duration.ofSeconds(1), pause.delays.get(0));
        pause.clear();

        Throwable failedFailure = callFailure(
            async,
            () -> retrying.insights().extract(failedAttrs),
            () -> retrying.insights().extractAsync(failedAttrs));
        ServerError failedError = assertInstanceOf(ServerError.class, failedFailure);
        assertEquals(Integer.valueOf(503), failedError.getStatus());
        assertEquals("Unavailable", failedError.getMessage());
        assertEquals(unavailable, failedError.getBody());
        assertTrue(pause.delays.isEmpty());
        assertNoSecrets(failedError.getMessage(), marker, TestSupport.TOKEN);

        assertNoSecrets(client.toString(), marker, TestSupport.TOKEN, READ_ONLY);
        assertNoSecrets(retrying.toString(), marker, TestSupport.TOKEN, READ_ONLY);
        assertNoSecrets(readOnly.toString(), marker, TestSupport.TOKEN, READ_ONLY);
        assertNoSecrets(client.insights().toString(), marker, TestSupport.TOKEN, READ_ONLY);
      }
      TestSupport.RecordingPause timeoutPause = new TestSupport.RecordingPause();
      try (LocalHttpFixture fixture = LocalHttpFixture.stallHeaders()) {
        try (GistClient timeoutClient =
            TestSupport.clientBuilder(fixture.baseUrl(), 2, timeoutPause)
                .readTimeout(Duration.ofMillis(150))
                .build()) {
          Throwable timeoutFailure = callFailure(
              async,
              () -> timeoutClient.insights().extract(timeoutAttrs),
              () -> timeoutClient.insights().extractAsync(timeoutAttrs));
          ConnectionError timeoutError = assertInstanceOf(ConnectionError.class, timeoutFailure);
          assertNotNull(timeoutError.getCause());
          assertTrue(
              hasCause(timeoutError, SocketTimeoutException.class),
              String.valueOf(timeoutError.getCause()));
          assertNoSecrets(timeoutError.getMessage(), marker, TestSupport.TOKEN);
          assertTrue(timeoutPause.delays.isEmpty());
        }
        assertEquals(1, fixture.connectionCount());
        assertEquals(1, fixture.requests().size());
        assertTrue(fixture.requests().get(0).startsWith("POST /insights/extractions "));
      }

      for (String invalidPayload : new String[] {
          missingConfirmPayload, falseConfirmPayload, noRequestIdPayload}) {
        server.verify(1, postRequestedFor(urlEqualTo("/insights/extractions"))
            .withRequestBody(equalTo(invalidPayload))
            .withHeader("Content-Type", equalTo("application/json"))
            .withHeader("Authorization", equalTo("Bearer " + TestSupport.TOKEN)));
      }
      server.verify(1, postRequestedFor(urlEqualTo("/insights/extractions"))
          .withRequestBody(equalTo(validPayload))
          .withHeader("Content-Type", equalTo("application/json"))
          .withHeader("Authorization", equalTo("Bearer " + READ_ONLY)));
      server.verify(1, postRequestedFor(urlEqualTo("/insights/extractions"))
          .withRequestBody(equalTo(conflictPayload))
          .withHeader("Content-Type", equalTo("application/json"))
          .withHeader("Authorization", equalTo("Bearer " + TestSupport.TOKEN)));
      server.verify(2, postRequestedFor(urlEqualTo("/insights/extractions"))
          .withRequestBody(equalTo(retryPayload))
          .withHeader("Content-Type", equalTo("application/json"))
          .withHeader("Authorization", equalTo("Bearer " + TestSupport.TOKEN)));
      server.verify(1, postRequestedFor(urlEqualTo("/insights/extractions"))
          .withRequestBody(equalTo(failedPayload))
          .withHeader("Content-Type", equalTo("application/json"))
          .withHeader("Authorization", equalTo("Bearer " + TestSupport.TOKEN)));
      server.verify(8, anyRequestedFor(anyUrl()));
      server.verify(0, getRequestedFor(anyUrl()));
      assertNoQuery("/insights/extractions");
      assertFalse(missingConfirm.containsKey("confirm"));
      assertEquals(Boolean.FALSE, falseConfirm.get("confirm"));
      assertFalse(noRequestId.containsKey("request_id"));
      assertEquals(originalMessages, messages);
    }
    assertEquals(2, missingConfirm.size());
    assertEquals(3, falseConfirm.size());
    assertEquals(2, noRequestId.size());
    assertEquals("interview-45", validAttrs.get("request_id"));
    assertEquals(Boolean.TRUE, validAttrs.get("confirm"));
  }

  @Test
  @Tag("RES-399")
  void extractionFetchesOpaqueRequestIdStatesAndUnwrapsExtractionEnvelope() throws Exception {
    String opaquePath = "/insights/extractions/interview%2F42%20%2B%40%2Ev1";
    String completedPath = "/insights/extractions/interview-42";
    String failedPath = "/insights/extractions/failed-42";
    String running = "{\"status\":\"running\",\"candidates\":[]}";
    String completed =
        "{\"status\":\"completed\",\"candidates\":[{\"quote\":\"Need a calendar\","
            + "\"from\":\"customer\"}]}";
    String failed = "{\"status\":\"failed\",\"error\":\"outcome_unknown\"}";
    server.stubFor(get(urlEqualTo(opaquePath))
        .willReturn(aResponse().withStatus(200)
            .withBody("{\"extraction\":" + running + "}")));
    server.stubFor(get(urlEqualTo(completedPath))
        .willReturn(aResponse().withStatus(200)
            .withBody("{\"extraction\":" + completed + "}")));
    server.stubFor(get(urlEqualTo(failedPath))
        .willReturn(aResponse().withStatus(200)
            .withBody("{\"extraction\":" + failed + "}")));
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        JsonNode runningResult = async
            ? await(client.insights().extractionAsync("interview/42 +@.v1"))
            : client.insights().extraction("interview/42 +@.v1");
        assertJson(running, runningResult);
        assertNull(runningResult.get("extraction"));
        assertEquals("running", runningResult.get("status").asText());
        assertTrue(runningResult.get("candidates").isArray());
        assertEquals(0, runningResult.get("candidates").size());

        JsonNode completedResult = async
            ? await(client.insights().extractionAsync("interview-42"))
            : client.insights().extraction("interview-42");
        assertJson(completed, completedResult);
        assertNull(completedResult.get("extraction"));
        assertEquals("completed", completedResult.get("status").asText());
        assertEquals("Need a calendar",
            completedResult.get("candidates").get(0).get("quote").asText());
        assertEquals("customer",
            completedResult.get("candidates").get(0).get("from").asText());

        JsonNode failedResult = async
            ? await(client.insights().extractionAsync("failed-42"))
            : client.insights().extraction("failed-42");
        assertJson(failed, failedResult);
        assertNull(failedResult.get("extraction"));
        assertEquals("failed", failedResult.get("status").asText());
        assertEquals("outcome_unknown", failedResult.get("error").asText());
      }
    }
    assertGetRequests(opaquePath, TestSupport.TOKEN, 2);
    assertGetRequests(completedPath, TestSupport.TOKEN, 2);
    assertGetRequests(failedPath, TestSupport.TOKEN, 2);
    server.verify(6, anyRequestedFor(anyUrl()));
    server.verify(0, postRequestedFor(anyUrl()));
    assertNoQuery(opaquePath);
    assertNoQuery(completedPath);
    assertNoQuery(failedPath);
  }

  @Test
  @Tag("RES-400")
  void extractionScopesResultsToSameFullKeyAndSurfacesPermissionMissingValidationAndRetryRules()
      throws Exception {
    String sharedPath = "/insights/extractions/shared-42";
    String invalidPath = "/insights/extractions/bad%2Eid";
    String oauthPath = "/insights/extractions/oauth-42";
    String retryPath = "/insights/extractions/retry-42";
    String completed =
        "{\"status\":\"completed\",\"candidates\":[{\"quote\":\"Need a calendar\"}]}";
    String queued = "{\"status\":\"queued\"}";
    String missing =
        "{\"errors\":[{\"code\":\"not_found\",\"field\":null,\"value\":null,"
            + "\"message\":\"Couldn't find Insight_extraction\"}]}";
    String unavailable = "{\"status\":\"error\",\"errors\":\"Unavailable\"}";
    String authentication =
        "{\"errors\":[{\"code\":\"authentication_failed\","
            + "\"message\":\"Invalid access token\"}]}";
    String otherToken = "other-full-key";
    String oauthToken = "oauth-no-extraction";

    for (boolean async : new boolean[] {false, true}) {
      server.resetAll();
      server.stubFor(get(urlEqualTo(sharedPath))
          .withHeader("Authorization", equalTo("Bearer " + TestSupport.TOKEN))
          .willReturn(aResponse().withStatus(200)
              .withBody("{\"extraction\":" + completed + "}")));
      server.stubFor(get(urlEqualTo(sharedPath))
          .withHeader("Authorization", equalTo("Bearer " + READ_ONLY))
          .willReturn(aResponse().withStatus(403).withBody(FORBIDDEN)));
      server.stubFor(get(urlEqualTo(sharedPath))
          .withHeader("Authorization", equalTo("Bearer " + otherToken))
          .willReturn(aResponse().withStatus(404).withBody(missing)));
      server.stubFor(get(urlEqualTo(invalidPath))
          .withHeader("Authorization", equalTo("Bearer " + TestSupport.TOKEN))
          .willReturn(aResponse().withStatus(422).withBody(INVALID_RECORD)));
      server.stubFor(get(urlEqualTo(oauthPath))
          .withHeader("Authorization", equalTo("Bearer " + oauthToken))
          .willReturn(aResponse().withStatus(401).withBody(authentication)));
      String retryScenario = "insights-extraction-503-" + async;
      server.stubFor(get(urlEqualTo(retryPath))
          .withHeader("Authorization", equalTo("Bearer " + TestSupport.TOKEN))
          .inScenario(retryScenario)
          .whenScenarioStateIs(STARTED)
          .willSetStateTo("done")
          .willReturn(aResponse().withStatus(503).withBody(unavailable)));
      server.stubFor(get(urlEqualTo(retryPath))
          .withHeader("Authorization", equalTo("Bearer " + TestSupport.TOKEN))
          .inScenario(retryScenario)
          .whenScenarioStateIs("done")
          .willReturn(aResponse().withStatus(200)
              .withBody("{\"extraction\":" + queued + "}")));

      TestSupport.RecordingPause pause = new TestSupport.RecordingPause();
      try (GistClient client = client();
          GistClient retrying = client(TestSupport.TOKEN, 2, pause);
          GistClient readOnly = client(READ_ONLY, 0, pause);
          GistClient other = client(otherToken, 0, pause);
          GistClient oauth = client(oauthToken, 0, pause)) {
        JsonNode found = async
            ? await(client.insights().extractionAsync("shared-42"))
            : client.insights().extraction("shared-42");
        assertJson(completed, found);
        assertNull(found.get("extraction"));
        assertEquals("completed", found.get("status").asText());
        assertEquals(1, found.get("candidates").size());

        Throwable readOnlyFailure = callFailure(
            async,
            () -> readOnly.insights().extraction("shared-42"),
            () -> readOnly.insights().extractionAsync("shared-42"));
        assertApiError(
            readOnlyFailure, PermissionError.class, 403, "action_forbidden",
            "Feedback access denied", FORBIDDEN);
        assertNoSecrets(readOnlyFailure.getMessage(), READ_ONLY, TestSupport.TOKEN);

        Throwable otherFailure = callFailure(
            async,
            () -> other.insights().extraction("shared-42"),
            () -> other.insights().extractionAsync("shared-42"));
        assertApiError(
            otherFailure, NotFoundError.class, 404, "not_found",
            "Couldn't find Insight_extraction", missing);
        NotFoundError otherError = (NotFoundError) otherFailure;
        assertTrue(otherError.getErrors().get(0).get("field").isNull());
        assertTrue(otherError.getErrors().get(0).get("value").isNull());
        assertNoSecrets(otherFailure.getMessage(), otherToken, TestSupport.TOKEN);

        Throwable invalidFailure = callFailure(
            async,
            () -> client.insights().extraction("bad.id"),
            () -> client.insights().extractionAsync("bad.id"));
        assertApiError(
            invalidFailure, UnprocessableEntityError.class, 422, "invalid_record",
            "Invalid Feedback parameters", INVALID_RECORD);

        Throwable oauthFailure = callFailure(
            async,
            () -> oauth.insights().extraction("oauth-42"),
            () -> oauth.insights().extractionAsync("oauth-42"));
        assertApiError(
            oauthFailure, AuthenticationError.class, 401, "authentication_failed",
            "Invalid access token", authentication);
        assertNoSecrets(oauthFailure.getMessage(), oauthToken);

        JsonNode retried = async
            ? await(retrying.insights().extractionAsync("retry-42"))
            : retrying.insights().extraction("retry-42");
        assertJson(queued, retried);
        assertNull(retried.get("extraction"));
        assertEquals("queued", retried.get("status").asText());
        assertEquals(1, pause.delays.size());
        assertEquals(Duration.ofMillis(500), pause.delays.get(0));

        assertNoSecrets(client.toString(), TestSupport.TOKEN, READ_ONLY, otherToken, oauthToken);
        assertNoSecrets(retrying.toString(), TestSupport.TOKEN, READ_ONLY, otherToken, oauthToken);
        assertNoSecrets(readOnly.toString(), TestSupport.TOKEN, READ_ONLY, otherToken, oauthToken);
        assertNoSecrets(other.toString(), TestSupport.TOKEN, READ_ONLY, otherToken, oauthToken);
        assertNoSecrets(oauth.toString(), TestSupport.TOKEN, READ_ONLY, otherToken, oauthToken);
        assertNoSecrets(
            client.insights().toString(), TestSupport.TOKEN, READ_ONLY, otherToken, oauthToken);
      }
      assertGetRequestsForToken(sharedPath, TestSupport.TOKEN, 1);
      assertGetRequestsForToken(sharedPath, READ_ONLY, 1);
      assertGetRequestsForToken(sharedPath, otherToken, 1);
      assertGetRequestsForToken(invalidPath, TestSupport.TOKEN, 1);
      assertGetRequestsForToken(oauthPath, oauthToken, 1);
      assertGetRequestsForToken(retryPath, TestSupport.TOKEN, 2);
      server.verify(3, getRequestedFor(urlEqualTo(sharedPath)));
      server.verify(1, getRequestedFor(urlEqualTo(invalidPath)));
      server.verify(1, getRequestedFor(urlEqualTo(oauthPath)));
      server.verify(2, getRequestedFor(urlEqualTo(retryPath)));
      server.verify(7, anyRequestedFor(anyUrl()));
      server.verify(0, postRequestedFor(anyUrl()));
      assertNoQuery(sharedPath);
      assertNoQuery(invalidPath);
      assertNoQuery(oauthPath);
      assertNoQuery(retryPath);
    }
  }

  @Test
  void exposesStableInsightsResourceWithoutLeakingCredentials() {
    try (GistClient client = GistClient.builder()
        .accessToken("secret-token-value")
        .build()) {
      Insights insights = client.insights();
      assertInstanceOf(Insights.class, insights);
      assertSame(insights, client.insights());
      assertFalse(client.toString().contains("secret-token-value"));
      assertFalse(insights.toString().contains("secret-token-value"));
    }
    server.verify(0, anyRequestedFor(anyUrl()));
  }

  @Test
  void rejectsInvalidIdsBeforeIoForBothModes() throws Exception {
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        for (Object invalid : new Object[] {null, "", " "}) {
          assertLocalFailure(
              async,
              () -> client.insights().find(invalid),
              () -> client.insights().findAsync(invalid),
              "id is required");
          assertLocalFailure(
              async,
              () -> client.insights().update(invalid, TestSupport.map("kind", "asked")),
              () -> client.insights().updateAsync(invalid, TestSupport.map("kind", "asked")),
              "id is required");
        }
        for (String invalid : new String[] {".", ".."}) {
          assertLocalFailure(
              async,
              () -> client.insights().find(invalid),
              () -> client.insights().findAsync(invalid),
              "id is invalid");
          assertLocalFailure(
              async,
              () -> client.insights().update(invalid, TestSupport.map("kind", "asked")),
              () -> client.insights().updateAsync(invalid, TestSupport.map("kind", "asked")),
              "id is invalid");
        }
        for (Object invalid : new Object[] {null, "", " "}) {
          assertLocalFailure(
              async,
              () -> client.insights().extraction(invalid),
              () -> client.insights().extractionAsync(invalid),
              "request_id is required");
        }
        for (String invalid : new String[] {".", ".."}) {
          assertLocalFailure(
              async,
              () -> client.insights().extraction(invalid),
              () -> client.insights().extractionAsync(invalid),
              "request_id is invalid");
        }
      }
    }
    server.verify(0, anyRequestedFor(anyUrl()));
  }

  @Test
  void percentEncodesInsightIdPathSegmentOnce() throws Exception {
    String path = "/insights/a%2Fb%20%2B%40";
    server.stubFor(get(urlEqualTo(path))
        .willReturn(aResponse().withStatus(200).withBody(
            "{\"insight\":" + EXTERNAL_INSIGHT + "}")));
    server.stubFor(patch(urlEqualTo(path))
        .withRequestBody(equalTo("{\"kind\":\"asked\"}"))
        .willReturn(aResponse().withStatus(200).withBody(
            "{\"insight\":" + EXTERNAL_INSIGHT + "}")));
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        JsonNode found = async
            ? await(client.insights().findAsync("a/b +@"))
            : client.insights().find("a/b +@");
        assertJson(EXTERNAL_INSIGHT, found);
        JsonNode updated = async
            ? await(client.insights().updateAsync(
                "a/b +@", TestSupport.map("kind", "asked")))
            : client.insights().update("a/b +@", TestSupport.map("kind", "asked"));
        assertJson(EXTERNAL_INSIGHT, updated);
      }
    }
    assertGetRequests(path, TestSupport.TOKEN, 2);
    server.verify(2, patchRequestedFor(urlEqualTo(path))
        .withRequestBody(equalTo("{\"kind\":\"asked\"}"))
        .withHeader("Content-Type", equalTo("application/json")));
    server.verify(4, anyRequestedFor(anyUrl()));
    assertNoQuery(path);
  }

  @Test
  void preservesExplicitNullsAndOmittedFieldsWithoutMutatingCallerMaps() throws Exception {
    String createPayload =
        "{\"origin\":\"external\",\"kind\":\"asked\",\"quote\":\"Old\","
            + "\"said_at\":\"2026-12-01T09:00:00Z\",\"source_url\":null}";
    String nullUpdatePayload = "{\"kind\":\"asked\",\"idea_id\":null}";
    String omittedUpdatePayload = "{\"kind\":\"asked\"}";
    server.stubFor(post(urlEqualTo("/insights"))
        .withRequestBody(equalTo(createPayload))
        .willReturn(aResponse().withStatus(200).withBody(
            "{\"insight\":" + EXTERNAL_INSIGHT + "}")));
    server.stubFor(patch(urlEqualTo("/insights/42"))
        .withRequestBody(equalTo(nullUpdatePayload))
        .willReturn(aResponse().withStatus(200).withBody(
            "{\"insight\":" + EXTERNAL_INSIGHT + "}")));
    server.stubFor(patch(urlEqualTo("/insights/42"))
        .withRequestBody(equalTo(omittedUpdatePayload))
        .willReturn(aResponse().withStatus(200).withBody(
            "{\"insight\":" + EXTERNAL_INSIGHT + "}")));
    Map<String, Object> createAttrs = new LinkedHashMap<>();
    createAttrs.put("origin", "external");
    createAttrs.put("kind", "asked");
    createAttrs.put("quote", "Old");
    createAttrs.put("said_at", "2026-12-01T09:00:00Z");
    createAttrs.put("source_url", null);
    Map<String, Object> createSnapshot = new LinkedHashMap<>(createAttrs);
    Map<String, Object> nullUpdate = new LinkedHashMap<>();
    nullUpdate.put("kind", "asked");
    nullUpdate.put("idea_id", null);
    Map<String, Object> nullUpdateSnapshot = new LinkedHashMap<>(nullUpdate);
    Map<String, Object> omittedUpdate = TestSupport.map("kind", "asked");
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        JsonNode created = async
            ? await(client.insights().createAsync(createAttrs))
            : client.insights().create(createAttrs);
        assertJson(EXTERNAL_INSIGHT, created);
        JsonNode nullUpdated = async
            ? await(client.insights().updateAsync(42, nullUpdate))
            : client.insights().update(42, nullUpdate);
        assertJson(EXTERNAL_INSIGHT, nullUpdated);
        JsonNode omittedUpdated = async
            ? await(client.insights().updateAsync(42, omittedUpdate))
            : client.insights().update(42, omittedUpdate);
        assertJson(EXTERNAL_INSIGHT, omittedUpdated);
      }
    }
    assertEquals(createSnapshot, createAttrs);
    assertTrue(createAttrs.containsKey("source_url"));
    assertNull(createAttrs.get("source_url"));
    assertFalse(createAttrs.containsKey("external_id"));
    assertEquals(nullUpdateSnapshot, nullUpdate);
    assertTrue(nullUpdate.containsKey("idea_id"));
    assertNull(nullUpdate.get("idea_id"));
    assertEquals(Map.of("kind", "asked"), omittedUpdate);
    assertFalse(omittedUpdate.containsKey("idea_id"));
    server.verify(2, postRequestedFor(urlEqualTo("/insights"))
        .withRequestBody(equalTo(createPayload)));
    server.verify(2, patchRequestedFor(urlEqualTo("/insights/42"))
        .withRequestBody(equalTo(nullUpdatePayload)));
    server.verify(2, patchRequestedFor(urlEqualTo("/insights/42"))
        .withRequestBody(equalTo(omittedUpdatePayload)));
    server.verify(6, anyRequestedFor(anyUrl()));
  }

  @Test
  void mapsAuthenticationReadOnlyScopeValidationNotFoundAndHttp200Failures()
      throws Exception {
    String authError =
        "{\"errors\":[{\"code\":\"authentication_failed\","
            + "\"message\":\"Access token is missing in the request\"}]}";
    String errors200 =
        "{\"errors\":[\"Something went wrong. Please try again later.\"]}";
    String createPayload =
        "{\"origin\":\"external\",\"kind\":\"asked\",\"quote\":\"Export\","
            + "\"said_at\":\"2026-12-01T09:00:00Z\"}";
    String nestedPayload =
        "{\"origin\":\"external\",\"kind\":\"asked\",\"quote\":\"Export\","
            + "\"said_at\":\"2026-12-01T09:00:00Z\",\"metadata\":{\"private\":true}}";
    String updatePayload = "{\"source_url\":null}";
    String originUpdatePayload = "{\"origin\":\"gist\"}";
    server.stubFor(get(urlEqualTo("/insights"))
        .willReturn(aResponse().withStatus(401).withBody(authError)));
    server.stubFor(post(urlEqualTo("/insights"))
        .withRequestBody(equalTo(createPayload))
        .withHeader("Authorization", equalTo("Bearer " + READ_ONLY))
        .willReturn(aResponse().withStatus(403).withBody(READ_ONLY_ERROR)));
    server.stubFor(post(urlEqualTo("/insights"))
        .withRequestBody(equalTo(createPayload))
        .withHeader("Authorization", equalTo("Bearer " + OAUTH_READ))
        .willReturn(aResponse().withStatus(403).withBody(FORBIDDEN)));
    server.stubFor(patch(urlEqualTo("/insights/42"))
        .withRequestBody(equalTo(updatePayload))
        .withHeader("Authorization", equalTo("Bearer " + READ_ONLY))
        .willReturn(aResponse().withStatus(403).withBody(READ_ONLY_ERROR)));
    server.stubFor(get(urlEqualTo("/insights/44"))
        .willReturn(aResponse().withStatus(404).withBody(NOT_FOUND)));
    server.stubFor(get(urlEqualTo("/insights?page=0"))
        .willReturn(aResponse().withStatus(422).withBody(INVALID_RECORD)));
    server.stubFor(post(urlEqualTo("/insights"))
        .withRequestBody(equalTo(nestedPayload))
        .willReturn(aResponse().withStatus(422).withBody(INVALID_RECORD)));
    server.stubFor(patch(urlEqualTo("/insights/45"))
        .withRequestBody(equalTo(originUpdatePayload))
        .willReturn(aResponse().withStatus(422).withBody(INVALID_RECORD)));
    server.stubFor(get(urlEqualTo("/insights?q=error200"))
        .willReturn(aResponse().withStatus(200).withBody(errors200)));
    server.stubFor(get(urlEqualTo("/insights/46"))
        .willReturn(aResponse().withStatus(200).withBody(errors200)));

    Map<String, Object> createAttrs = TestSupport.map(
        "origin", "external",
        "kind", "asked",
        "quote", "Export",
        "said_at", "2026-12-01T09:00:00Z");
    Map<String, Object> nestedMetadata = TestSupport.map("private", true);
    Map<String, Object> nestedAttrs = new LinkedHashMap<>(createAttrs);
    nestedAttrs.put("metadata", nestedMetadata);
    Map<String, Object> nestedSnapshot = new LinkedHashMap<>(nestedAttrs);
    Map<String, Object> updateAttrs = new LinkedHashMap<>();
    updateAttrs.put("source_url", null);
    Map<String, Object> updateSnapshot = new LinkedHashMap<>(updateAttrs);
    Map<String, Object> originUpdate = TestSupport.map("origin", "gist");
    TestSupport.RecordingPause pause = new TestSupport.RecordingPause();
    try (GistClient client = client();
        GistClient readOnly = client(READ_ONLY, 0, pause);
        GistClient oauthRead = client(OAUTH_READ, 0, pause)) {
      for (boolean async : new boolean[] {false, true}) {
        Throwable authFailure = callFailure(
            async,
            () -> client.insights().list(),
            () -> client.insights().listAsync());
        assertApiError(
            authFailure, AuthenticationError.class, 401, "authentication_failed",
            "Access token is missing in the request", authError);

        Throwable readOnlyCreateFailure = callFailure(
            async,
            () -> readOnly.insights().create(createAttrs),
            () -> readOnly.insights().createAsync(createAttrs));
        assertApiError(
            readOnlyCreateFailure, PermissionError.class, 403, "action_forbidden",
            "This API key is read only", READ_ONLY_ERROR);

        Throwable readOnlyUpdateFailure = callFailure(
            async,
            () -> readOnly.insights().update(42, updateAttrs),
            () -> readOnly.insights().updateAsync(42, updateAttrs));
        assertApiError(
            readOnlyUpdateFailure, PermissionError.class, 403, "action_forbidden",
            "This API key is read only", READ_ONLY_ERROR);

        Throwable oauthCreateFailure = callFailure(
            async,
            () -> oauthRead.insights().create(createAttrs),
            () -> oauthRead.insights().createAsync(createAttrs));
        assertApiError(
            oauthCreateFailure, PermissionError.class, 403, "action_forbidden",
            "Feedback access denied", FORBIDDEN);

        Throwable notFoundFailure = callFailure(
            async,
            () -> client.insights().find(44),
            () -> client.insights().findAsync(44));
        assertApiError(
            notFoundFailure, NotFoundError.class, 404, "not_found",
            "Couldn't find Insight", NOT_FOUND);
        NotFoundError notFoundError = (NotFoundError) notFoundFailure;
        assertTrue(notFoundError.getErrors().get(0).get("field").isNull());
        assertTrue(notFoundError.getErrors().get(0).get("value").isNull());

        Map<String, Object> pageParams = TestSupport.map("page", 0);
        Throwable listValidationFailure = callFailure(
            async,
            () -> client.insights().list(pageParams),
            () -> client.insights().listAsync(pageParams));
        assertApiError(
            listValidationFailure, UnprocessableEntityError.class, 422, "invalid_record",
            "Invalid Feedback parameters", INVALID_RECORD);

        Throwable nestedFailure = callFailure(
            async,
            () -> client.insights().create(nestedAttrs),
            () -> client.insights().createAsync(nestedAttrs));
        assertApiError(
            nestedFailure, UnprocessableEntityError.class, 422, "invalid_record",
            "Invalid Feedback parameters", INVALID_RECORD);
        assertEquals(nestedSnapshot, nestedAttrs);
        assertEquals(Map.of("private", true), nestedMetadata);

        Throwable originFailure = callFailure(
            async,
            () -> client.insights().update(45, originUpdate),
            () -> client.insights().updateAsync(45, originUpdate));
        assertApiError(
            originFailure, UnprocessableEntityError.class, 422, "invalid_record",
            "Invalid Feedback parameters", INVALID_RECORD);

        Map<String, Object> errorListParams = TestSupport.map("q", "error200");
        Throwable listError200Failure = callFailure(
            async,
            () -> client.insights().list(errorListParams),
            () -> client.insights().listAsync(errorListParams));
        assertApiError(
            listError200Failure, UnprocessableEntityError.class, 200, null,
            "Something went wrong. Please try again later.", errors200);

        Throwable findError200Failure = callFailure(
            async,
            () -> client.insights().find(46),
            () -> client.insights().findAsync(46));
        assertApiError(
            findError200Failure, UnprocessableEntityError.class, 200, null,
            "Something went wrong. Please try again later.", errors200);
      }
    }
    assertTrue(pause.delays.isEmpty());
    assertEquals(updateSnapshot, updateAttrs);
    assertTrue(updateAttrs.containsKey("source_url"));
    assertNull(updateAttrs.get("source_url"));
    assertEquals(Map.of("origin", "gist"), originUpdate);
    assertGetRequests("/insights", TestSupport.TOKEN, 2);
    server.verify(2, postRequestedFor(urlEqualTo("/insights"))
        .withRequestBody(equalTo(createPayload))
        .withHeader("Authorization", equalTo("Bearer " + READ_ONLY)));
    server.verify(2, postRequestedFor(urlEqualTo("/insights"))
        .withRequestBody(equalTo(createPayload))
        .withHeader("Authorization", equalTo("Bearer " + OAUTH_READ)));
    server.verify(2, patchRequestedFor(urlEqualTo("/insights/42"))
        .withRequestBody(equalTo(updatePayload))
        .withHeader("Authorization", equalTo("Bearer " + READ_ONLY)));
    assertGetRequests("/insights/44", TestSupport.TOKEN, 2);
    assertGetRequests("/insights?page=0", TestSupport.TOKEN, 2);
    server.verify(2, postRequestedFor(urlEqualTo("/insights"))
        .withRequestBody(equalTo(nestedPayload)));
    server.verify(2, patchRequestedFor(urlEqualTo("/insights/45"))
        .withRequestBody(equalTo(originUpdatePayload)));
    assertGetRequests("/insights?q=error200", TestSupport.TOKEN, 2);
    assertGetRequests("/insights/46", TestSupport.TOKEN, 2);
    server.verify(20, anyRequestedFor(anyUrl()));
  }

  @Test
  void retriesGetListAndFindAnd429WritesWithoutReplayingUncertainWrites() throws Exception {
    String unavailable = "{\"status\":\"error\",\"errors\":\"Unavailable\"}";
    String rateLimit = "{\"message\":\"Too many requests\"}";
    String retryCreatePayload =
        "{\"origin\":\"external\",\"kind\":\"asked\",\"quote\":\"Export\","
            + "\"said_at\":\"2026-12-01T09:00:00Z\",\"request_id\":\"retry-1\"}";
    String failedCreatePayload =
        "{\"origin\":\"external\",\"kind\":\"asked\",\"quote\":\"Lost\","
            + "\"said_at\":\"2026-12-01T09:00:00Z\",\"request_id\":\"fail-1\"}";
    String updatePayload = "{\"idea_id\":null,\"source_url\":null}";
    String clearedInsight =
        EXTERNAL_INSIGHT
            .replace("\"idea_id\":7", "\"idea_id\":null")
            .replace(
                "\"source_url\":\"https://example.org/cases/12\"",
                "\"source_url\":null");
    for (boolean async : new boolean[] {false, true}) {
      server.resetAll();
      TestSupport.RecordingPause pause = new TestSupport.RecordingPause();
      String listScenario = "insights-list-503-" + async;
      server.stubFor(get(urlEqualTo("/insights?q=retry"))
          .inScenario(listScenario)
          .whenScenarioStateIs(STARTED)
          .willSetStateTo("done")
          .willReturn(aResponse().withStatus(503).withBody(unavailable)));
      server.stubFor(get(urlEqualTo("/insights?q=retry"))
          .inScenario(listScenario)
          .whenScenarioStateIs("done")
          .willReturn(aResponse().withStatus(200).withBody(
              "{\"insights\":[" + EXTERNAL_INSIGHT + "],\"total_count\":1,\"pages\":{}}")));
      String findScenario = "insights-find-503-" + async;
      server.stubFor(get(urlEqualTo("/insights/43"))
          .inScenario(findScenario)
          .whenScenarioStateIs(STARTED)
          .willSetStateTo("done")
          .willReturn(aResponse().withStatus(503).withBody(unavailable)));
      server.stubFor(get(urlEqualTo("/insights/43"))
          .inScenario(findScenario)
          .whenScenarioStateIs("done")
          .willReturn(aResponse().withStatus(200).withBody(
              "{\"insight\":" + GIST_INSIGHT + "}")));
      String createScenario = "insights-create-429-" + async;
      server.stubFor(post(urlEqualTo("/insights"))
          .withRequestBody(equalTo(retryCreatePayload))
          .inScenario(createScenario)
          .whenScenarioStateIs(STARTED)
          .willSetStateTo("done")
          .willReturn(aResponse().withStatus(429).withBody(rateLimit)));
      server.stubFor(post(urlEqualTo("/insights"))
          .withRequestBody(equalTo(retryCreatePayload))
          .inScenario(createScenario)
          .whenScenarioStateIs("done")
          .willReturn(aResponse().withStatus(200).withBody(
              "{\"insight\":" + EXTERNAL_INSIGHT + "}")));
      String updateScenario = "insights-update-429-" + async;
      server.stubFor(patch(urlEqualTo("/insights/42"))
          .withRequestBody(equalTo(updatePayload))
          .inScenario(updateScenario)
          .whenScenarioStateIs(STARTED)
          .willSetStateTo("done")
          .willReturn(aResponse().withStatus(429).withBody(rateLimit)));
      server.stubFor(patch(urlEqualTo("/insights/42"))
          .withRequestBody(equalTo(updatePayload))
          .inScenario(updateScenario)
          .whenScenarioStateIs("done")
          .willReturn(aResponse().withStatus(200).withBody(
              "{\"insight\":" + clearedInsight + "}")));
      server.stubFor(post(urlEqualTo("/insights"))
          .withRequestBody(equalTo(failedCreatePayload))
          .willReturn(aResponse().withStatus(503).withBody(unavailable)));
      server.stubFor(patch(urlEqualTo("/insights/43"))
          .withRequestBody(equalTo(updatePayload))
          .willReturn(aResponse().withStatus(503).withBody(unavailable)));

      Map<String, Object> listQuery = TestSupport.map("q", "retry");
      Map<String, Object> createAttrs = TestSupport.map(
          "origin", "external",
          "kind", "asked",
          "quote", "Export",
          "said_at", "2026-12-01T09:00:00Z",
          "request_id", "retry-1");
      Map<String, Object> updateAttrs = new LinkedHashMap<>();
      updateAttrs.put("idea_id", null);
      updateAttrs.put("source_url", null);
      try (GistClient client = client(TestSupport.TOKEN, 2, pause)) {
        Page list = async
            ? awaitPage(client.insights().listAsync(listQuery))
            : client.insights().list(listQuery);
        assertEquals(1, list.size());
        assertJson(EXTERNAL_INSIGHT, list.get(0));
        assertEquals(1, pause.delays.size());
        assertEquals(Duration.ofMillis(500), pause.delays.get(0));
        pause.clear();

        JsonNode found = async
            ? await(client.insights().findAsync(43))
            : client.insights().find(43);
        assertJson(GIST_INSIGHT, found);
        assertEquals(1, pause.delays.size());
        assertEquals(Duration.ofMillis(500), pause.delays.get(0));
        pause.clear();

        JsonNode created = async
            ? await(client.insights().createAsync(createAttrs))
            : client.insights().create(createAttrs);
        assertJson(EXTERNAL_INSIGHT, created);
        assertEquals(1, pause.delays.size());
        assertEquals(Duration.ofSeconds(1), pause.delays.get(0));
        pause.clear();

        JsonNode updated = async
            ? await(client.insights().updateAsync(42, updateAttrs))
            : client.insights().update(42, updateAttrs);
        assertJson(clearedInsight, updated);
        assertEquals(1, pause.delays.size());
        assertEquals(Duration.ofSeconds(1), pause.delays.get(0));
        pause.clear();

        Map<String, Object> failedCreateAttrs = TestSupport.map(
            "origin", "external",
            "kind", "asked",
            "quote", "Lost",
            "said_at", "2026-12-01T09:00:00Z",
            "request_id", "fail-1");
        Throwable failedCreateFailure = callFailure(
            async,
            () -> client.insights().create(failedCreateAttrs),
            () -> client.insights().createAsync(failedCreateAttrs));
        ServerError failedCreateError =
            assertInstanceOf(ServerError.class, failedCreateFailure);
        assertEquals(Integer.valueOf(503), failedCreateError.getStatus());
        assertEquals("Unavailable", failedCreateError.getMessage());

        Throwable failedUpdateFailure = callFailure(
            async,
            () -> client.insights().update(43, updateAttrs),
            () -> client.insights().updateAsync(43, updateAttrs));
        ServerError failedUpdateError =
            assertInstanceOf(ServerError.class, failedUpdateFailure);
        assertEquals(Integer.valueOf(503), failedUpdateError.getStatus());
        assertEquals("Unavailable", failedUpdateError.getMessage());
        assertTrue(pause.delays.isEmpty());
        pause.clear();
      }
      server.verify(2, getRequestedFor(urlEqualTo("/insights?q=retry")));
      server.verify(2, getRequestedFor(urlEqualTo("/insights/43")));
      server.verify(2, postRequestedFor(urlEqualTo("/insights"))
          .withRequestBody(equalTo(retryCreatePayload))
          .withHeader("Content-Type", equalTo("application/json")));
      server.verify(2, patchRequestedFor(urlEqualTo("/insights/42"))
          .withRequestBody(equalTo(updatePayload))
          .withHeader("Content-Type", equalTo("application/json")));
      server.verify(1, postRequestedFor(urlEqualTo("/insights"))
          .withRequestBody(equalTo(failedCreatePayload)));
      server.verify(1, patchRequestedFor(urlEqualTo("/insights/43"))
          .withRequestBody(equalTo(updatePayload)));
      server.verify(10, anyRequestedFor(anyUrl()));
    }

    for (boolean async : new boolean[] {false, true}) {
      for (String method : new String[] {"create", "update"}) {
        TestSupport.RecordingPause lostPause = new TestSupport.RecordingPause();
        try (LocalHttpFixture fixture = LocalHttpFixture.closeWithoutResponse()) {
          try (GistClient lostClient =
              TestSupport.clientBuilder(fixture.baseUrl(), 2, lostPause).build()) {
            Throwable failure;
            String expectedPrefix;
            if ("create".equals(method)) {
              Map<String, Object> attrs = TestSupport.map(
                  "origin", "external",
                  "kind", "asked",
                  "quote", "Lost",
                  "said_at", "2026-12-01T09:00:00Z",
                  "request_id", "lost-1");
              failure = callFailure(
                  async,
                  () -> lostClient.insights().create(attrs),
                  () -> lostClient.insights().createAsync(attrs));
              expectedPrefix = "POST /insights ";
            } else {
              Map<String, Object> attrs = new LinkedHashMap<>();
              attrs.put("idea_id", null);
              failure = callFailure(
                  async,
                  () -> lostClient.insights().update(42, attrs),
                  () -> lostClient.insights().updateAsync(42, attrs));
              expectedPrefix = "PATCH /insights/42 ";
            }
            ConnectionError error = assertInstanceOf(ConnectionError.class, failure);
            assertNotNull(error.getCause());
            assertEquals(
                1, fixture.connectionCount(), method + " replayed after a lost response");
            assertEquals(1, fixture.requests().size(), method + " request count");
            assertTrue(fixture.requests().get(0).startsWith(expectedPrefix));
            assertTrue(lostPause.delays.isEmpty());
          }
        }
      }
    }
  }

  @Test
  void autoPagingStopsWhenInsightsNextLinkRepeats() throws Exception {
    String page2Url = "https://api.getgist.com/insights?page=2";
    String page3Url = "https://api.getgist.com/insights?page=3";
    server.stubFor(get(urlEqualTo("/insights?page=1"))
        .willReturn(aResponse().withStatus(200).withBody(
            "{\"insights\":[" + EXTERNAL_INSIGHT + "],\"total_count\":3,"
                + "\"pages\":{\"next\":\"" + page2Url + "\"}}")));
    server.stubFor(get(urlEqualTo("/insights?page=2"))
        .willReturn(aResponse().withStatus(200).withBody(
            "{\"insights\":[" + SECOND_INSIGHT + "],\"total_count\":3,"
                + "\"pages\":{\"next\":\"" + page3Url + "\"}}")));
    server.stubFor(get(urlEqualTo("/insights?page=3"))
        .willReturn(aResponse().withStatus(200).withBody(
            "{\"insights\":[" + THIRD_INSIGHT + "],\"total_count\":3,"
                + "\"pages\":{\"next\":\"" + page2Url + "\"}}")));
    try (GistClient client = client()) {
      Page first = client.insights().list(TestSupport.map("page", 1));
      assertEquals(List.of(42), insightIds(first.records()));
      assertTrue(first.hasNextPage());
      assertEquals(0, server.findAll(getRequestedFor(urlEqualTo("/insights?page=2"))).size());
      assertEquals(List.of(42, 44, 45), insightIds(first.autoPagingIterable()));
    }
    assertGetRequests("/insights?page=1", TestSupport.TOKEN, 1);
    assertGetRequests("/insights?page=2", TestSupport.TOKEN, 1);
    assertGetRequests("/insights?page=3", TestSupport.TOKEN, 1);
    server.verify(3, anyRequestedFor(anyUrl()));
  }

  @Test
  void listNextLinksUseConfiguredOriginForForeignHosts() throws Exception {
    server.stubFor(get(urlEqualTo("/insights?page=1"))
        .willReturn(aResponse().withStatus(200).withBody(
            "{\"insights\":[" + EXTERNAL_INSIGHT + "],\"total_count\":2,"
                + "\"pages\":{\"next\":\"https://evil.example/insights?page=2\"}}")));
    server.stubFor(get(urlEqualTo("/insights?page=2"))
        .withHeader("Authorization", equalTo("Bearer tok"))
        .willReturn(aResponse().withStatus(200).withBody(
            "{\"insights\":[" + SECOND_INSIGHT + "],\"total_count\":2,\"pages\":{}}")));
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        Page first = async
            ? awaitPage(client.insights().listAsync(TestSupport.map("page", 1)))
            : client.insights().list(TestSupport.map("page", 1));
        Page second = nextPage(first, async);
        assertNotNull(second);
        assertEquals(List.of(44), insightIds(second.records()));
        assertTrue(second.pages().isEmpty());
      }
    }
    assertGetRequests("/insights?page=1", TestSupport.TOKEN, 2);
    assertGetRequests("/insights?page=2", TestSupport.TOKEN, 2);
    server.verify(4, anyRequestedFor(anyUrl()));
  }

  @Test
  void listNextLinksRejectInvalidSchemesWithoutLeakingToken() throws Exception {
    server.stubFor(get(urlEqualTo("/insights?q=bad"))
        .willReturn(aResponse().withStatus(200).withBody(
            "{\"insights\":[" + EXTERNAL_INSIGHT + "],\"pages\":{\"next\":\"mailto:x\"}}")));
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        Page first = async
            ? awaitPage(client.insights().listAsync(TestSupport.map("q", "bad")))
            : client.insights().list(TestSupport.map("q", "bad"));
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
    assertGetRequests("/insights?q=bad", TestSupport.TOKEN, 2);
    server.verify(2, anyRequestedFor(anyUrl()));
  }

  @Test
  void listAsyncAndNextPageAsyncCancellationMarksFuturesCancelledWithoutReplay()
      throws Exception {
    TestSupport.RecordingPause listPause = new TestSupport.RecordingPause();
    try (LocalHttpFixture fixture = LocalHttpFixture.stallHeaders()) {
      try (GistClient client =
          TestSupport.clientBuilder(fixture.baseUrl(), 2, listPause).build()) {
        CompletableFuture<Page> future = client.insights().listAsync();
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
        "{\"insights\":[" + EXTERNAL_INSIGHT + "],"
            + "\"pages\":{\"next\":\"/insights?page=2\"}}";
    try (ScriptedHttpFixture fixture = new ScriptedHttpFixture(
        ScriptedHttpFixture.respond(200, pageWithNext), ScriptedHttpFixture.stall())) {
      try (GistClient client =
          TestSupport.clientBuilder(fixture.baseUrl(), 2, pagePause).build()) {
        Page page = client.insights().list();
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
