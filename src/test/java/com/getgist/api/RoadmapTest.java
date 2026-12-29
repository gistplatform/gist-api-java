package com.getgist.api;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.anyRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.anyUrl;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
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

/** Public roadmap listing and lookup, RES-405 to RES-408. */
@ExtendWith(ExecutedCaseTracker.class)
class RoadmapTest {
  private static final String POST =
      "{\"id\":7,\"title\":\"Export filtered reports\","
          + "\"body_html\":\"<p>Download the selected rows.</p>\","
          + "\"board_id\":3,\"status\":\"planned\",\"votes\":12,"
          + "\"published_at\":\"2026-12-20T10:00:00.000Z\"}";
  private static final String SECOND_POST =
      "{\"id\":8,\"title\":\"Scheduled exports\","
          + "\"body_html\":\"<p>Download the selected rows.</p>\","
          + "\"board_id\":3,\"status\":\"in_progress\",\"votes\":12,"
          + "\"published_at\":\"2026-12-20T10:00:00.000Z\"}";
  private static final String THIRD_POST =
      "{\"id\":9,\"title\":\"Post 9\","
          + "\"body_html\":\"<p>Download the selected rows.</p>\","
          + "\"board_id\":3,\"status\":\"planned\",\"votes\":12,"
          + "\"published_at\":\"2026-12-20T10:00:00.000Z\"}";
  private static final String READ_ONLY = "sk-gist-read-only";
  private static final String OAUTH_DENIED = "oauth-no-ideas";
  private static final String MISSING_TOKEN = "missing-token";
  private static final String INVALID_RECORD =
      "{\"errors\":[{\"code\":\"invalid_record\","
          + "\"message\":\"Invalid Feedback parameters\"}]}";
  private static final String FORBIDDEN =
      "{\"errors\":[{\"code\":\"action_forbidden\","
          + "\"message\":\"Feedback access denied\"}]}";
  private static final String NOT_FOUND =
      "{\"errors\":[{\"code\":\"not_found\",\"field\":null,\"value\":null,"
          + "\"message\":\"Couldn't find Public_roadmap\"}]}";
  private static final String AUTH_ERROR =
      "{\"errors\":[{\"code\":\"authentication_failed\","
          + "\"message\":\"Access token is missing in the request\"}]}";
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

  @Test
  @Tag("RES-405")
  void listFiltersLiveRoadmapRowsByBoardAndStatusAndReturnsRoadmapPage() throws Exception {
    String path = "/roadmap?board_id=3&status=planned&page=2&per_page=20";
    String url = "https://api.getgist.com" + path;
    server.stubFor(get(urlEqualTo(path))
        .willReturn(aResponse().withStatus(200).withBody(
            "{\"roadmap\":[" + POST + "],\"total_count\":1,"
                + "\"pages\":{\"first\":\"" + url + "\",\"last\":\"" + url + "\"}}")));
    Map<String, Object> query = TestSupport.map(
        "board_id", 3, "status", "planned", "page", 2, "per_page", 20);
    Map<String, Object> snapshot = new LinkedHashMap<>(query);
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        Page page = async
            ? awaitPage(client.roadmap().listAsync(query))
            : client.roadmap().list(query);
        assertInstanceOf(Page.class, page);
        assertEquals(1, page.size());
        assertFalse(page.isEmpty());
        assertJson(POST, page.get(0));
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
    server.verify(2, anyRequestedFor(anyUrl()));
  }

  @Test
  @Tag("RES-406")
  void listFollowsRoadmapPagesLazilyValidatesFiltersAllowsReadOnlyKeysAndRetriesGet()
      throws Exception {
    String firstPath = "/roadmap?board_id=3&status=planned&page=1&per_page=1";
    String nextPath = "/roadmap?board_id=3&status=planned&page=2&per_page=1";
    String firstUrl = "https://api.getgist.com" + firstPath;
    String nextUrl = "https://api.getgist.com" + nextPath;
    String boardFilterPath = "/roadmap?board_id=03";
    String statusFilterPath = "/roadmap?status=blocked";
    String unknownFilterPath = "/roadmap?q=export";
    String readonlyPath = "/roadmap?board_id=3";
    String retryPath = "/roadmap?page=1";
    server.stubFor(get(urlEqualTo(firstPath))
        .willReturn(aResponse().withStatus(200).withBody(
            "{\"roadmap\":[" + POST + "],\"total_count\":2,"
                + "\"pages\":{\"first\":\"" + firstUrl + "\",\"next\":\"" + nextUrl + "\","
                + "\"last\":\"" + nextUrl + "\"}}")));
    server.stubFor(get(urlEqualTo(nextPath))
        .willReturn(aResponse().withStatus(200).withBody(
            "{\"roadmap\":[" + SECOND_POST + "],\"total_count\":2,\"pages\":{}}")));
    for (String path : List.of(boardFilterPath, statusFilterPath, unknownFilterPath)) {
      server.stubFor(get(urlEqualTo(path))
          .willReturn(aResponse().withStatus(422).withBody(INVALID_RECORD)));
    }
    server.stubFor(get(urlEqualTo(readonlyPath))
        .withHeader("Authorization", equalTo("Bearer " + READ_ONLY))
        .willReturn(aResponse().withStatus(200).withBody(
            "{\"roadmap\":[" + POST + "],\"total_count\":1,\"pages\":{}}")));
    String scenario = "roadmap-list-retry";
    server.stubFor(get(urlEqualTo(retryPath))
        .inScenario(scenario)
        .whenScenarioStateIs(STARTED)
        .willSetStateTo("second-attempt")
        .willReturn(aResponse().withStatus(503).withBody(UNAVAILABLE)));
    server.stubFor(get(urlEqualTo(retryPath))
        .inScenario(scenario)
        .whenScenarioStateIs("second-attempt")
        .willSetStateTo("third-attempt")
        .willReturn(aResponse().withStatus(200).withBody(
            "{\"roadmap\":[" + POST + "],\"total_count\":1,\"pages\":{}}")));
    server.stubFor(get(urlEqualTo(retryPath))
        .inScenario(scenario)
        .whenScenarioStateIs("third-attempt")
        .willSetStateTo("fourth-attempt")
        .willReturn(aResponse().withStatus(503).withBody(UNAVAILABLE)));
    server.stubFor(get(urlEqualTo(retryPath))
        .inScenario(scenario)
        .whenScenarioStateIs("fourth-attempt")
        .willSetStateTo("done")
        .willReturn(aResponse().withStatus(200).withBody(
            "{\"roadmap\":[" + POST + "],\"total_count\":1,\"pages\":{}}")));
    TestSupport.RecordingPause pause = new TestSupport.RecordingPause();
    try (GistClient client = client();
        GistClient readOnly = client(READ_ONLY, 0, pause);
        GistClient retrying = client(TestSupport.TOKEN, 2, pause)) {
      for (boolean async : new boolean[] {false, true}) {
        int nextBefore = server.findAll(getRequestedFor(urlEqualTo(nextPath))).size();
        Map<String, Object> firstQuery = TestSupport.map(
            "board_id", 3, "status", "planned", "page", 1, "per_page", 1);
        Page first = async
            ? awaitPage(client.roadmap().listAsync(firstQuery))
            : client.roadmap().list(firstQuery);
        assertEquals(1, first.size());
        assertJson(POST, first.get(0));
        assertEquals(firstUrl, first.pages().get("first").asText());
        assertEquals(nextUrl, first.pages().get("next").asText());
        assertEquals(nextUrl, first.pages().get("last").asText());
        assertEquals(3, first.pages().size());
        assertFalse(first.pages().has("total_count"));
        assertTrue(first.hasNextPage());
        assertEquals(
            nextBefore, server.findAll(getRequestedFor(urlEqualTo(nextPath))).size());

        Page last = nextPage(first, async);
        assertNotNull(last);
        assertEquals(1, last.size());
        assertJson(SECOND_POST, last.get(0));
        assertTrue(last.pages().isEmpty());
        assertFalse(last.hasNextPage());
        assertNull(nextPage(last, async));

        Map<String, Object> boardFilter = TestSupport.map("board_id", "03");
        Throwable boardFailure = callFailure(
            async,
            () -> client.roadmap().list(boardFilter),
            () -> client.roadmap().listAsync(boardFilter));
        assertApiError(
            boardFailure, UnprocessableEntityError.class, 422, "invalid_record",
            "Invalid Feedback parameters", INVALID_RECORD);

        Map<String, Object> statusFilter = TestSupport.map("status", "blocked");
        Throwable statusFailure = callFailure(
            async,
            () -> client.roadmap().list(statusFilter),
            () -> client.roadmap().listAsync(statusFilter));
        assertApiError(
            statusFailure, UnprocessableEntityError.class, 422, "invalid_record",
            "Invalid Feedback parameters", INVALID_RECORD);

        Map<String, Object> unknownFilter = TestSupport.map("q", "export");
        Throwable unknownFailure = callFailure(
            async,
            () -> client.roadmap().list(unknownFilter),
            () -> client.roadmap().listAsync(unknownFilter));
        assertApiError(
            unknownFailure, UnprocessableEntityError.class, 422, "invalid_record",
            "Invalid Feedback parameters", INVALID_RECORD);

        Map<String, Object> readonlyQuery = TestSupport.map("board_id", 3);
        Page readOnlyPage = async
            ? awaitPage(readOnly.roadmap().listAsync(readonlyQuery))
            : readOnly.roadmap().list(readonlyQuery);
        assertEquals(1, readOnlyPage.size());
        assertJson(POST, readOnlyPage.get(0));
        assertTrue(readOnlyPage.pages().isEmpty());
        assertFalse(readOnlyPage.hasNextPage());

        pause.clear();
        Map<String, Object> retryQuery = TestSupport.map("page", 1);
        Page retried = async
            ? awaitPage(retrying.roadmap().listAsync(retryQuery))
            : retrying.roadmap().list(retryQuery);
        assertEquals(1, retried.size());
        assertJson(POST, retried.get(0));
        assertEquals(1, pause.delays.size());
        assertEquals(Duration.ofMillis(500), pause.delays.get(0));
        pause.clear();
      }
      assertTrue(pause.delays.isEmpty());
    }
    assertGetRequests(firstPath, TestSupport.TOKEN, 2);
    assertGetRequests(nextPath, TestSupport.TOKEN, 2);
    assertGetRequests(boardFilterPath, TestSupport.TOKEN, 2);
    assertGetRequests(statusFilterPath, TestSupport.TOKEN, 2);
    assertGetRequests(unknownFilterPath, TestSupport.TOKEN, 2);
    assertGetRequests(readonlyPath, READ_ONLY, 2);
    assertGetRequests(retryPath, TestSupport.TOKEN, 4);
    server.verify(16, anyRequestedFor(anyUrl()));
  }

  @Test
  @Tag("RES-407")
  void findFetchesLiveRoadmapPostByPublicPostIdAndUnwrapsPostEnvelope() throws Exception {
    server.stubFor(get(urlEqualTo("/roadmap/7"))
        .willReturn(aResponse().withStatus(200).withBody(
            "{\"post\":" + POST + ",\"extra\":\"ignored\"}")));
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        JsonNode post = async
            ? await(client.roadmap().findAsync(7))
            : client.roadmap().find(7);
        assertJson(POST, post);
        assertNull(post.get("post"));
        assertNull(post.get("extra"));
        assertEquals(7, post.get("id").asInt());
        assertEquals("Export filtered reports", post.get("title").asText());
        assertEquals("<p>Download the selected rows.</p>", post.get("body_html").asText());
        assertEquals(3, post.get("board_id").asInt());
        assertEquals("planned", post.get("status").asText());
        assertEquals(12, post.get("votes").asInt());
        assertEquals("2026-12-20T10:00:00.000Z", post.get("published_at").asText());
      }
    }
    assertGetRequests("/roadmap/7", TestSupport.TOKEN, 2);
    assertNoQuery("/roadmap/7");
    server.verify(0, anyRequestedFor(urlMatching("/(posts|ideas)(/.*)?$")));
    server.verify(2, anyRequestedFor(anyUrl()));
  }

  @Test
  @Tag("RES-408")
  void findReturns404ForUnpublishedPostsWithoutDraftLookupAndCoversIdsEncodingPermissionAndRetries()
      throws Exception {
    String encodedPath = "/roadmap/bad%2Eid";
    server.stubFor(get(urlEqualTo("/roadmap/8"))
        .willReturn(aResponse().withStatus(404).withBody(NOT_FOUND)));
    server.stubFor(get(urlEqualTo(encodedPath))
        .willReturn(aResponse().withStatus(422).withBody(INVALID_RECORD)));
    server.stubFor(get(urlEqualTo("/roadmap/7"))
        .withHeader("Authorization", equalTo("Bearer " + READ_ONLY))
        .willReturn(aResponse().withStatus(200).withBody("{\"post\":" + POST + "}")));
    server.stubFor(get(urlEqualTo("/roadmap/7"))
        .withHeader("Authorization", equalTo("Bearer " + OAUTH_DENIED))
        .willReturn(aResponse().withStatus(403).withBody(FORBIDDEN)));
    String retryScenario = "roadmap-find-retry";
    server.stubFor(get(urlEqualTo("/roadmap/9"))
        .inScenario(retryScenario)
        .whenScenarioStateIs(STARTED)
        .willSetStateTo("second-attempt")
        .willReturn(aResponse().withStatus(503).withBody(UNAVAILABLE)));
    server.stubFor(get(urlEqualTo("/roadmap/9"))
        .inScenario(retryScenario)
        .whenScenarioStateIs("second-attempt")
        .willSetStateTo("third-attempt")
        .willReturn(aResponse().withStatus(200).withBody("{\"post\":" + THIRD_POST + "}")));
    server.stubFor(get(urlEqualTo("/roadmap/9"))
        .inScenario(retryScenario)
        .whenScenarioStateIs("third-attempt")
        .willSetStateTo("fourth-attempt")
        .willReturn(aResponse().withStatus(503).withBody(UNAVAILABLE)));
    server.stubFor(get(urlEqualTo("/roadmap/9"))
        .inScenario(retryScenario)
        .whenScenarioStateIs("fourth-attempt")
        .willSetStateTo("done")
        .willReturn(aResponse().withStatus(200).withBody("{\"post\":" + THIRD_POST + "}")));
    TestSupport.RecordingPause pause = new TestSupport.RecordingPause();
    try (GistClient client = client();
        GistClient readOnly = client(READ_ONLY, 0, pause);
        GistClient oauth = client(OAUTH_DENIED, 0, pause);
        GistClient retrying = client(TestSupport.TOKEN, 2, pause)) {
      for (boolean async : new boolean[] {false, true}) {
        for (Object invalid : new Object[] {null, "", " "}) {
          assertLocalFailure(
              async,
              () -> client.roadmap().find(invalid),
              () -> client.roadmap().findAsync(invalid),
              "post_id is required");
        }
        for (String invalid : new String[] {".", ".."}) {
          assertLocalFailure(
              async,
              () -> client.roadmap().find(invalid),
              () -> client.roadmap().findAsync(invalid),
              "post_id is invalid");
        }

        Throwable missing = callFailure(
            async, () -> client.roadmap().find(8), () -> client.roadmap().findAsync(8));
        NotFoundError notFound = assertInstanceOf(NotFoundError.class, missing);
        assertApiError(
            missing, NotFoundError.class, 404, "not_found",
            "Couldn't find Public_roadmap", NOT_FOUND);
        assertTrue(notFound.getErrors().get(0).get("field").isNull());
        assertTrue(notFound.getErrors().get(0).get("value").isNull());
        assertNoSecrets(missing.getMessage(), TestSupport.TOKEN);

        Throwable encoded = callFailure(
            async,
            () -> client.roadmap().find("bad.id"),
            () -> client.roadmap().findAsync("bad.id"));
        assertApiError(
            encoded, UnprocessableEntityError.class, 422, "invalid_record",
            "Invalid Feedback parameters", INVALID_RECORD);

        JsonNode allowed = async
            ? await(readOnly.roadmap().findAsync(7))
            : readOnly.roadmap().find(7);
        assertJson(POST, allowed);

        Throwable denied = callFailure(
            async, () -> oauth.roadmap().find(7), () -> oauth.roadmap().findAsync(7));
        assertApiError(
            denied, PermissionError.class, 403, "action_forbidden",
            "Feedback access denied", FORBIDDEN);
        assertNoSecrets(denied.getMessage(), OAUTH_DENIED);

        pause.clear();
        JsonNode retried = async
            ? await(retrying.roadmap().findAsync(9))
            : retrying.roadmap().find(9);
        assertJson(THIRD_POST, retried);
        assertEquals(1, pause.delays.size());
        assertEquals(Duration.ofMillis(500), pause.delays.get(0));
        pause.clear();
      }
      assertTrue(pause.delays.isEmpty());
      for (GistClient instance : List.of(client, readOnly, oauth, retrying)) {
        assertNoSecrets(instance.toString(), TestSupport.TOKEN, READ_ONLY, OAUTH_DENIED);
        assertNoSecrets(instance.roadmap().toString(), TestSupport.TOKEN, READ_ONLY, OAUTH_DENIED);
      }
    }
    assertGetRequests("/roadmap/8", TestSupport.TOKEN, 2);
    assertGetRequests(encodedPath, TestSupport.TOKEN, 2);
    assertGetRequestsForToken("/roadmap/7", READ_ONLY, 2);
    assertGetRequestsForToken("/roadmap/7", OAUTH_DENIED, 2);
    assertGetRequests("/roadmap/9", TestSupport.TOKEN, 4);
    for (String path : List.of("/roadmap/8", encodedPath, "/roadmap/7", "/roadmap/9")) {
      assertNoQuery(path);
    }
    server.verify(0, anyRequestedFor(urlMatching("/(posts|ideas)(/.*)?$")));
    server.verify(12, anyRequestedFor(anyUrl()));
  }

  @Test
  void exposesStableRoadmapResourceWithoutLeakingCredentials() {
    try (GistClient client = GistClient.builder()
        .accessToken("secret-token-value")
        .build()) {
      Roadmap roadmap = client.roadmap();
      assertInstanceOf(Roadmap.class, roadmap);
      assertSame(roadmap, client.roadmap());
      assertFalse(client.toString().contains("secret-token-value"));
      assertFalse(roadmap.toString().contains("secret-token-value"));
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
              () -> client.roadmap().find(invalid),
              () -> client.roadmap().findAsync(invalid),
              "post_id is required");
        }
        for (String invalid : new String[] {".", ".."}) {
          assertLocalFailure(
              async,
              () -> client.roadmap().find(invalid),
              () -> client.roadmap().findAsync(invalid),
              "post_id is invalid");
        }
      }
    }
    server.verify(0, anyRequestedFor(anyUrl()));
  }

  @Test
  void percentEncodesRoadmapPostIdPathSegmentOnce() throws Exception {
    String path = "/roadmap/a%2Fb%20%2B%40%2Ev1";
    server.stubFor(get(urlEqualTo(path))
        .willReturn(aResponse().withStatus(200).withBody("{\"post\":" + POST + "}")));
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        JsonNode found = async
            ? await(client.roadmap().findAsync("a/b +@.v1"))
            : client.roadmap().find("a/b +@.v1");
        assertJson(POST, found);
      }
    }
    assertGetRequests(path, TestSupport.TOKEN, 2);
    assertNoQuery(path);
    server.verify(2, anyRequestedFor(anyUrl()));
  }

  @Test
  void mapsAuthenticationPermissionValidationNotFoundAndHttp200Failures() throws Exception {
    server.stubFor(get(urlEqualTo("/roadmap"))
        .withHeader("Authorization", equalTo("Bearer " + MISSING_TOKEN))
        .willReturn(aResponse().withStatus(401).withBody(AUTH_ERROR)));
    server.stubFor(get(urlEqualTo("/roadmap/47"))
        .withHeader("Authorization", equalTo("Bearer " + MISSING_TOKEN))
        .willReturn(aResponse().withStatus(401).withBody(AUTH_ERROR)));
    server.stubFor(get(urlEqualTo("/roadmap"))
        .withHeader("Authorization", equalTo("Bearer " + OAUTH_DENIED))
        .willReturn(aResponse().withStatus(403).withBody(FORBIDDEN)));
    server.stubFor(get(urlEqualTo("/roadmap?page=4"))
        .willReturn(aResponse().withStatus(404).withBody(NOT_FOUND)));
    server.stubFor(get(urlEqualTo("/roadmap?page=0"))
        .willReturn(aResponse().withStatus(422).withBody(INVALID_RECORD)));
    server.stubFor(get(urlEqualTo("/roadmap/0"))
        .willReturn(aResponse().withStatus(422).withBody(INVALID_RECORD)));
    server.stubFor(get(urlEqualTo("/roadmap?q=error200"))
        .willReturn(aResponse().withStatus(200).withBody(ERRORS_200)));
    server.stubFor(get(urlEqualTo("/roadmap/46"))
        .willReturn(aResponse().withStatus(200).withBody(ERRORS_200)));
    TestSupport.RecordingPause pause = new TestSupport.RecordingPause();
    try (GistClient client = client();
        GistClient missing = client(MISSING_TOKEN, 0, pause);
        GistClient oauth = client(OAUTH_DENIED, 0, pause)) {
      for (boolean async : new boolean[] {false, true}) {
        Throwable listAuth = callFailure(
            async, () -> missing.roadmap().list(), () -> missing.roadmap().listAsync());
        assertApiError(
            listAuth, AuthenticationError.class, 401, "authentication_failed",
            "Access token is missing in the request", AUTH_ERROR);

        Throwable findAuth = callFailure(
            async, () -> missing.roadmap().find(47), () -> missing.roadmap().findAsync(47));
        assertApiError(
            findAuth, AuthenticationError.class, 401, "authentication_failed",
            "Access token is missing in the request", AUTH_ERROR);

        Throwable oauthList = callFailure(
            async, () -> oauth.roadmap().list(), () -> oauth.roadmap().listAsync());
        assertApiError(
            oauthList, PermissionError.class, 403, "action_forbidden",
            "Feedback access denied", FORBIDDEN);

        Map<String, Object> missingPage = TestSupport.map("page", 4);
        Throwable listNotFound = callFailure(
            async,
            () -> client.roadmap().list(missingPage),
            () -> client.roadmap().listAsync(missingPage));
        assertApiError(
            listNotFound, NotFoundError.class, 404, "not_found",
            "Couldn't find Public_roadmap", NOT_FOUND);

        Map<String, Object> invalidPage = TestSupport.map("page", 0);
        Throwable listValidation = callFailure(
            async,
            () -> client.roadmap().list(invalidPage),
            () -> client.roadmap().listAsync(invalidPage));
        assertApiError(
            listValidation, UnprocessableEntityError.class, 422, "invalid_record",
            "Invalid Feedback parameters", INVALID_RECORD);

        Throwable findValidation = callFailure(
            async, () -> client.roadmap().find(0), () -> client.roadmap().findAsync(0));
        assertApiError(
            findValidation, UnprocessableEntityError.class, 422, "invalid_record",
            "Invalid Feedback parameters", INVALID_RECORD);

        Map<String, Object> errorPage = TestSupport.map("q", "error200");
        Throwable listError200 = callFailure(
            async,
            () -> client.roadmap().list(errorPage),
            () -> client.roadmap().listAsync(errorPage));
        assertApiError(
            listError200, UnprocessableEntityError.class, 200, null,
            "Something went wrong. Please try again later.", ERRORS_200);

        Throwable findError200 = callFailure(
            async, () -> client.roadmap().find(46), () -> client.roadmap().findAsync(46));
        assertApiError(
            findError200, UnprocessableEntityError.class, 200, null,
            "Something went wrong. Please try again later.", ERRORS_200);
      }
    }
    assertTrue(pause.delays.isEmpty());
    assertGetRequestsForToken("/roadmap", MISSING_TOKEN, 2);
    assertGetRequestsForToken("/roadmap", OAUTH_DENIED, 2);
    assertGetRequests("/roadmap/47", MISSING_TOKEN, 2);
    assertGetRequests("/roadmap?page=4", TestSupport.TOKEN, 2);
    assertGetRequests("/roadmap?page=0", TestSupport.TOKEN, 2);
    assertGetRequests("/roadmap/0", TestSupport.TOKEN, 2);
    assertGetRequests("/roadmap?q=error200", TestSupport.TOKEN, 2);
    assertGetRequests("/roadmap/46", TestSupport.TOKEN, 2);
    assertNoQuery("/roadmap/47");
    assertNoQuery("/roadmap/0");
    assertNoQuery("/roadmap/46");
    server.verify(16, anyRequestedFor(anyUrl()));
  }

  @Test
  void retriesGetListAndFindAndRateLimitedGetWithBoundedDelays() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      server.resetAll();
      TestSupport.RecordingPause pause = new TestSupport.RecordingPause();
      String listScenario = "roadmap-list-503-" + async;
      server.stubFor(get(urlEqualTo("/roadmap?q=retry"))
          .inScenario(listScenario)
          .whenScenarioStateIs(STARTED)
          .willSetStateTo("done")
          .willReturn(aResponse().withStatus(503).withBody(UNAVAILABLE)));
      server.stubFor(get(urlEqualTo("/roadmap?q=retry"))
          .inScenario(listScenario)
          .whenScenarioStateIs("done")
          .willReturn(aResponse().withStatus(200).withBody(
              "{\"roadmap\":[" + POST + "],\"total_count\":1,\"pages\":{}}")));
      String findScenario = "roadmap-find-503-" + async;
      server.stubFor(get(urlEqualTo("/roadmap/7"))
          .inScenario(findScenario)
          .whenScenarioStateIs(STARTED)
          .willSetStateTo("done")
          .willReturn(aResponse().withStatus(503).withBody(UNAVAILABLE)));
      server.stubFor(get(urlEqualTo("/roadmap/7"))
          .inScenario(findScenario)
          .whenScenarioStateIs("done")
          .willReturn(aResponse().withStatus(200).withBody("{\"post\":" + POST + "}")));
      String rateScenario = "roadmap-list-429-" + async;
      server.stubFor(get(urlEqualTo("/roadmap?q=rate"))
          .inScenario(rateScenario)
          .whenScenarioStateIs(STARTED)
          .willSetStateTo("done")
          .willReturn(aResponse().withStatus(429).withBody(RATE_LIMITED)));
      server.stubFor(get(urlEqualTo("/roadmap?q=rate"))
          .inScenario(rateScenario)
          .whenScenarioStateIs("done")
          .willReturn(aResponse().withStatus(200).withBody(
              "{\"roadmap\":[" + POST + "],\"total_count\":1,\"pages\":{}}")));
      try (GistClient client = client(TestSupport.TOKEN, 2, pause)) {
        Map<String, Object> listQuery = TestSupport.map("q", "retry");
        Page list = async
            ? awaitPage(client.roadmap().listAsync(listQuery))
            : client.roadmap().list(listQuery);
        assertEquals(1, list.size());
        assertJson(POST, list.get(0));
        assertEquals(1, pause.delays.size());
        assertEquals(Duration.ofMillis(500), pause.delays.get(0));
        pause.clear();

        JsonNode found = async
            ? await(client.roadmap().findAsync(7))
            : client.roadmap().find(7);
        assertJson(POST, found);
        assertEquals(1, pause.delays.size());
        assertEquals(Duration.ofMillis(500), pause.delays.get(0));
        pause.clear();

        Map<String, Object> rateQuery = TestSupport.map("q", "rate");
        Page rate = async
            ? awaitPage(client.roadmap().listAsync(rateQuery))
            : client.roadmap().list(rateQuery);
        assertEquals(1, rate.size());
        assertJson(POST, rate.get(0));
        assertEquals(1, pause.delays.size());
        assertEquals(Duration.ofSeconds(1), pause.delays.get(0));
        pause.clear();
        assertTrue(pause.delays.isEmpty());
      }
      server.verify(2, getRequestedFor(urlEqualTo("/roadmap?q=retry")));
      server.verify(2, getRequestedFor(urlEqualTo("/roadmap/7")));
      server.verify(2, getRequestedFor(urlEqualTo("/roadmap?q=rate")));
      server.verify(6, anyRequestedFor(anyUrl()));
    }
  }

  @Test
  void autoPagingStopsWhenRoadmapNextLinkRepeats() throws Exception {
    String page2Url = "https://api.getgist.com/roadmap?page=2";
    String page3Url = "https://api.getgist.com/roadmap?page=3";
    server.stubFor(get(urlEqualTo("/roadmap?page=1"))
        .willReturn(aResponse().withStatus(200).withBody(
            "{\"roadmap\":[" + POST + "],\"total_count\":3,"
                + "\"pages\":{\"next\":\"" + page2Url + "\"}}")));
    server.stubFor(get(urlEqualTo("/roadmap?page=2"))
        .willReturn(aResponse().withStatus(200).withBody(
            "{\"roadmap\":[" + SECOND_POST + "],\"total_count\":3,"
                + "\"pages\":{\"next\":\"" + page3Url + "\"}}")));
    server.stubFor(get(urlEqualTo("/roadmap?page=3"))
        .willReturn(aResponse().withStatus(200).withBody(
            "{\"roadmap\":[" + THIRD_POST + "],\"total_count\":3,"
                + "\"pages\":{\"next\":\"" + page2Url + "\"}}")));
    try (GistClient client = client()) {
      Page first = client.roadmap().list(TestSupport.map("page", 1));
      assertEquals(List.of(7), postIds(first.records()));
      assertTrue(first.hasNextPage());
      assertEquals(0, server.findAll(getRequestedFor(urlEqualTo("/roadmap?page=2"))).size());
      assertEquals(List.of(7, 8, 9), postIds(first.autoPagingIterable()));
    }
    assertGetRequests("/roadmap?page=1", TestSupport.TOKEN, 1);
    assertGetRequests("/roadmap?page=2", TestSupport.TOKEN, 1);
    assertGetRequests("/roadmap?page=3", TestSupport.TOKEN, 1);
    server.verify(3, anyRequestedFor(anyUrl()));
  }

  @Test
  void listNextLinksUseConfiguredOriginForForeignHosts() throws Exception {
    server.stubFor(get(urlEqualTo("/roadmap?page=1"))
        .willReturn(aResponse().withStatus(200).withBody(
            "{\"roadmap\":[" + POST + "],\"total_count\":2,"
                + "\"pages\":{\"next\":\"https://evil.example/roadmap?page=2\"}}")));
    server.stubFor(get(urlEqualTo("/roadmap?page=2"))
        .withHeader("Authorization", equalTo("Bearer tok"))
        .willReturn(aResponse().withStatus(200).withBody(
            "{\"roadmap\":[" + SECOND_POST + "],\"total_count\":2,\"pages\":{}}")));
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        Page first = async
            ? awaitPage(client.roadmap().listAsync(TestSupport.map("page", 1)))
            : client.roadmap().list(TestSupport.map("page", 1));
        Page second = nextPage(first, async);
        assertNotNull(second);
        assertEquals(List.of(8), postIds(second.records()));
        assertTrue(second.pages().isEmpty());
      }
    }
    assertGetRequests("/roadmap?page=1", TestSupport.TOKEN, 2);
    assertGetRequests("/roadmap?page=2", TestSupport.TOKEN, 2);
    server.verify(4, anyRequestedFor(anyUrl()));
  }

  @Test
  void listNextLinksRejectInvalidSchemesWithoutLeakingToken() throws Exception {
    server.stubFor(get(urlEqualTo("/roadmap?q=bad"))
        .willReturn(aResponse().withStatus(200).withBody(
            "{\"roadmap\":[" + POST + "],\"pages\":{\"next\":\"mailto:x\"}}")));
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        Page first = async
            ? awaitPage(client.roadmap().listAsync(TestSupport.map("q", "bad")))
            : client.roadmap().list(TestSupport.map("q", "bad"));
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
    assertGetRequests("/roadmap?q=bad", TestSupport.TOKEN, 2);
    server.verify(2, anyRequestedFor(anyUrl()));
  }

  @Test
  void listAsyncAndNextPageAsyncCancellationMarksFuturesCancelledWithoutReplay()
      throws Exception {
    TestSupport.RecordingPause listPause = new TestSupport.RecordingPause();
    try (LocalHttpFixture fixture = LocalHttpFixture.stallHeaders()) {
      try (GistClient client =
          TestSupport.clientBuilder(fixture.baseUrl(), 2, listPause).build()) {
        CompletableFuture<Page> future = client.roadmap().listAsync();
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
        "{\"roadmap\":[" + POST + "],\"pages\":{\"next\":\"/roadmap?page=2\"}}";
    try (ScriptedHttpFixture fixture = new ScriptedHttpFixture(
        ScriptedHttpFixture.respond(200, pageWithNext), ScriptedHttpFixture.stall())) {
      try (GistClient client =
          TestSupport.clientBuilder(fixture.baseUrl(), 2, pagePause).build()) {
        Page page = client.roadmap().list();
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
