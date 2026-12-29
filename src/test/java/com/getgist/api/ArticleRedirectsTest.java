package com.getgist.api;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.anyRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.anyUrl;
import static com.github.tomakehurst.wiremock.client.WireMock.delete;
import static com.github.tomakehurst.wiremock.client.WireMock.deleteRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.patch;
import static com.github.tomakehurst.wiremock.client.WireMock.patchRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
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
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.function.Executable;

/** Article redirects resource contract cases RES-311 through RES-320, sync and async. */
@ExtendWith(ExecutedCaseTracker.class)
class ArticleRedirectsTest {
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

  private static GistClient client(int maxRetries, TestSupport.RecordingPause pause) {
    return TestSupport.clientBuilder(server.baseUrl(), maxRetries, pause).build();
  }

  private static GistClient client() {
    return client(0, new TestSupport.RecordingPause());
  }

  private static GistClient clientWithToken(
      String token, int maxRetries, TestSupport.RecordingPause pause) {
    return GistClient.builder()
        .accessToken(token)
        .baseUrl(server.baseUrl())
        .openTimeout(Duration.ofSeconds(2))
        .readTimeout(Duration.ofSeconds(2))
        .maxRetries(maxRetries)
        .hooks(TestSupport.hooks(pause))
        .build();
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

  private static void assertLocalFailure(
      boolean async,
      Executable syncCall,
      Supplier<CompletableFuture<?>> asyncCall,
      String message) throws Exception {
    if (!async) {
      IllegalArgumentException error =
          assertThrows(IllegalArgumentException.class, syncCall);
      assertEquals(message, error.getMessage());
    } else {
      CompletableFuture<?> future = asyncCall.get();
      IllegalArgumentException error =
          assertInstanceOf(IllegalArgumentException.class, asyncFailure(future));
      assertEquals(message, error.getMessage());
    }
  }

  private static Throwable callFailure(
      boolean async, Executable syncCall, Supplier<CompletableFuture<JsonNode>> asyncCall)
      throws Exception {
    if (!async) {
      return assertThrows(Error.class, syncCall);
    }
    return asyncFailure(asyncCall.get());
  }

  private static void assertRedirectFields(
      JsonNode redirect, int id, int sourceId) {
    assertTrue(redirect.isObject());
    assertEquals(id, redirect.get("id").asInt());
    assertEquals(sourceId, redirect.get("source_id").asInt());
  }

  @Test
  @Tag("RES-311")
  void listRequestsQueryParamsAndReturnsPage() throws Exception {
    String first = "https://api.getgist.com/article_redirects?page=1&per_page=10";
    String last = "https://api.getgist.com/article_redirects?page=1&per_page=10";
    server.stubFor(get(urlEqualTo("/article_redirects?page=2&per_page=10"))
        .willReturn(aResponse().withStatus(200).withBody(
            "{\"redirects\":[{\"id\":8,\"source_id\":42}],\"total_count\":1,"
                + "\"page\":{\"first\":\"" + first + "\",\"last\":\"" + last + "\"}}")));
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        Map<String, Object> query = TestSupport.map("page", 2, "per_page", 10);
        Page page = async
            ? awaitPage(client.articleRedirects().listAsync(query))
            : client.articleRedirects().list(query);
        assertEquals(1, page.size());
        assertFalse(page.isEmpty());
        assertRedirectFields(page.get(0), 8, 42);
        assertEquals(first, page.pages().get("first").asText());
        assertEquals(last, page.pages().get("last").asText());
        assertFalse(page.hasNextPage());
      }
    }
    server.verify(2, getRequestedFor(urlEqualTo("/article_redirects?page=2&per_page=10"))
        .withHeader("Authorization", equalTo("Bearer tok"))
        .withHeader("Accept", equalTo("application/json")));
  }

  @Test
  @Tag("RES-312")
  void listPreservesLocaleAndLiteralQWhenFollowingNextPage() throws Exception {
    String nextUrl = "https://api.getgist.com/article_redirects"
        + "?locale=en&q=100%25+old&page=2&per_page=1";
    String firstQuery = "/article_redirects?locale=en&q=100%25+old&page=1&per_page=1";
    String secondQuery = "/article_redirects?locale=en&q=100%25+old&page=2&per_page=1";
    server.stubFor(get(urlEqualTo(firstQuery))
        .willReturn(aResponse().withStatus(200).withBody(
            "{\"redirects\":[{\"id\":8,\"source_id\":42}],\"total_count\":2,"
                + "\"page\":{\"next\":\"" + nextUrl + "\"}}")));
    server.stubFor(get(urlEqualTo(secondQuery))
        .willReturn(aResponse().withStatus(200).withBody(
            "{\"redirects\":[{\"id\":9,\"source_id\":43}],\"total_count\":2,"
                + "\"page\":{}}")));
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        Map<String, Object> query = TestSupport.map(
            "locale", "en", "q", "100% old", "page", 1, "per_page", 1);
        Page firstPage = async
            ? awaitPage(client.articleRedirects().listAsync(query))
            : client.articleRedirects().list(query);
        assertEquals(1, firstPage.size());
        assertRedirectFields(firstPage.get(0), 8, 42);
        assertEquals(nextUrl, firstPage.pages().get("next").asText());
        assertTrue(firstPage.hasNextPage());

        Page secondPage = nextPage(firstPage, async);
        assertNotNull(secondPage);
        assertEquals(1, secondPage.size());
        assertRedirectFields(secondPage.get(0), 9, 43);
        assertFalse(secondPage.hasNextPage());
      }
    }
    server.verify(2, getRequestedFor(urlEqualTo(firstQuery)));
    server.verify(2, getRequestedFor(urlEqualTo(secondQuery)));
  }

  @Test
  @Tag("RES-313")
  void findFetchesRedirectAndUnwrapsEnvelope() throws Exception {
    server.stubFor(get(urlEqualTo("/article_redirects/8"))
        .willReturn(aResponse().withStatus(200).withBody(
            "{\"redirect\":{\"id\":8,\"source_id\":42},\"extra\":\"ignored\"}")));
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        JsonNode redirect = async
            ? await(client.articleRedirects().findAsync(8))
            : client.articleRedirects().find(8);
        assertRedirectFields(redirect, 8, 42);
        assertEquals(2, redirect.size());
        assertNull(redirect.get("extra"));
      }
    }
    List<LoggedRequest> requests =
        server.findAll(getRequestedFor(urlEqualTo("/article_redirects/8")));
    assertEquals(2, requests.size());
    for (LoggedRequest request : requests) {
      assertEquals("Bearer tok", request.getHeader("Authorization"));
      assertFalse(request.containsHeader("Content-Type"));
    }
  }

  @Test
  @Tag("RES-314")
  void findRaisesNotFoundForForeignRule() throws Exception {
    String body = "{\"errors\":[{\"code\":\"not_found\",\"field\":\"id\","
        + "\"value\":\"999\",\"message\":\"Couldn't find Article redirect\"}]}";
    server.stubFor(get(urlEqualTo("/article_redirects/999"))
        .willReturn(aResponse().withStatus(404).withBody(body)));
    TestSupport.RecordingPause pause = new TestSupport.RecordingPause();
    try (GistClient client = client(2, pause)) {
      for (boolean async : new boolean[] {false, true}) {
        Throwable failure = callFailure(
            async,
            () -> client.articleRedirects().find(999),
            () -> client.articleRedirects().findAsync(999));
        NotFoundError error = assertInstanceOf(NotFoundError.class, failure);
        assertEquals(Integer.valueOf(404), error.getStatus());
        assertEquals("not_found", error.getCode());
        assertEquals("Couldn't find Article redirect", error.getMessage());
        assertEquals(1, error.getErrors().size());
        assertEquals("id", error.getErrors().get(0).get("field").asText());
        assertEquals("999", error.getErrors().get(0).get("value").asText());
        assertEquals(body, error.getBody());
      }
    }
    assertTrue(pause.delays.isEmpty());
    server.verify(2, getRequestedFor(urlEqualTo("/article_redirects/999")));
  }

  @Test
  @Tag("RES-315")
  void createPostsAttributesAndUnwrapsEnvelope() throws Exception {
    String body = "{\"from_url\":\"/article/42-old.md?ref=email\",\"locale\":\"en\","
        + "\"target_type\":\"article\",\"target_id\":71,\"anchor\":\"#tags\"}";
    for (boolean async : new boolean[] {false, true}) {
      server.resetAll();
      server.stubFor(post(urlEqualTo("/article_redirects"))
          .withRequestBody(equalTo(body))
          .willReturn(aResponse().withStatus(200).withBody("{\"redirect\":{\"id\":8}}")));
      Map<String, Object> attrs = TestSupport.map(
          "from_url", "/article/42-old.md?ref=email",
          "locale", "en",
          "target_type", "article",
          "target_id", 71,
          "anchor", "#tags");
      try (GistClient client = client()) {
        JsonNode redirect = async
            ? await(client.articleRedirects().createAsync(attrs))
            : client.articleRedirects().create(attrs);
        assertEquals(8, redirect.get("id").asInt());
        assertNull(redirect.get("redirect"));
      }
      server.verify(1, postRequestedFor(urlEqualTo("/article_redirects"))
          .withRequestBody(equalTo(body))
          .withHeader("Content-Type", equalTo("application/json"))
          .withHeader("Authorization", equalTo("Bearer tok")));
    }
  }

  @Test
  @Tag("RES-316")
  void createAcceptsUnicodeAndEncodedDotSource() throws Exception {
    String body = "{\"from_url\":\"/article/42-café%2Ev2.md/\",\"locale\":\"en\","
        + "\"target_type\":\"help_center\"}";
    String response = "{\"redirect\":{\"id\":8,\"from_url\":"
        + "\"https://help.example.org/en/article/42-caf%C3%A9%2Ev2\","
        + "\"locale\":\"en\",\"target_type\":\"help_center\",\"target_id\":null,"
        + "\"anchor\":null,\"target_title\":\"Help center\","
        + "\"to_url\":\"https://help.example.org/en\",\"status\":\"active\"}}";
    for (boolean async : new boolean[] {false, true}) {
      server.resetAll();
      server.stubFor(post(urlEqualTo("/article_redirects"))
          .withRequestBody(equalTo(body))
          .willReturn(aResponse().withStatus(200).withBody(response)));
      Map<String, Object> attrs = TestSupport.map(
          "from_url", "/article/42-café%2Ev2.md/",
          "locale", "en",
          "target_type", "help_center");
      try (GistClient client = client()) {
        JsonNode redirect = async
            ? await(client.articleRedirects().createAsync(attrs))
            : client.articleRedirects().create(attrs);
        assertEquals(8, redirect.get("id").asInt());
        assertEquals("https://help.example.org/en/article/42-caf%C3%A9%2Ev2",
            redirect.get("from_url").asText());
        assertEquals("help_center", redirect.get("target_type").asText());
        assertTrue(redirect.get("target_id").isNull());
        assertTrue(redirect.get("anchor").isNull());
      }
      server.verify(1, postRequestedFor(urlEqualTo("/article_redirects"))
          .withRequestBody(equalTo(body))
          .withHeader("Content-Type", equalTo("application/json")));
    }
  }

  @Test
  @Tag("RES-317")
  void updatePatchesDestinationAndUnwrapsEnvelope() throws Exception {
    String body = "{\"target_type\":\"collection\",\"target_id\":99}";
    String response = "{\"redirect\":{\"id\":8,\"target_type\":\"collection\","
        + "\"target_id\":99,\"anchor\":null}}";
    for (boolean async : new boolean[] {false, true}) {
      server.resetAll();
      server.stubFor(patch(urlEqualTo("/article_redirects/8"))
          .withRequestBody(equalTo(body))
          .willReturn(aResponse().withStatus(200).withBody(response)));
      Map<String, Object> attrs = TestSupport.map(
          "target_type", "collection", "target_id", 99);
      try (GistClient client = client()) {
        JsonNode redirect = async
            ? await(client.articleRedirects().updateAsync(8, attrs))
            : client.articleRedirects().update(8, attrs);
        assertEquals(8, redirect.get("id").asInt());
        assertEquals("collection", redirect.get("target_type").asText());
        assertEquals(99, redirect.get("target_id").asInt());
        assertTrue(redirect.get("anchor").isNull());
      }
      server.verify(1, patchRequestedFor(urlEqualTo("/article_redirects/8"))
          .withRequestBody(equalTo(body))
          .withHeader("Content-Type", equalTo("application/json"))
          .withHeader("Authorization", equalTo("Bearer tok")));
    }
  }

  @Test
  @Tag("RES-318")
  void updateSourceEditRaisesUnprocessableEntity() throws Exception {
    String body = "{\"from_url\":\"/article/42-new\",\"locale\":\"en\"}";
    String errors = "[{\"code\":\"not_valid\",\"field\":\"from_url\",\"value\":null,"
        + "\"message\":\"Unsupported field\"}]";
    TestSupport.RecordingPause pause = new TestSupport.RecordingPause();
    for (boolean async : new boolean[] {false, true}) {
      server.resetAll();
      server.stubFor(patch(urlEqualTo("/article_redirects/8"))
          .withRequestBody(equalTo(body))
          .willReturn(aResponse().withStatus(422)
              .withBody("{\"errors\":" + errors + "}")));
      Map<String, Object> attrs = TestSupport.map(
          "from_url", "/article/42-new", "locale", "en");
      try (GistClient client = client(2, pause)) {
        Throwable failure = callFailure(
            async,
            () -> client.articleRedirects().update(8, attrs),
            () -> client.articleRedirects().updateAsync(8, attrs));
        UnprocessableEntityError error =
            assertInstanceOf(UnprocessableEntityError.class, failure);
        assertEquals(Integer.valueOf(422), error.getStatus());
        assertEquals("not_valid", error.getCode());
        assertEquals("Unsupported field", error.getMessage());
        assertEquals(1, error.getErrors().size());
        assertEquals("from_url", error.getErrors().get(0).get("field").asText());
        assertTrue(error.getErrors().get(0).get("value").isNull());
      }
      server.verify(1, patchRequestedFor(urlEqualTo("/article_redirects/8"))
          .withRequestBody(equalTo(body)));
    }
    assertTrue(pause.delays.isEmpty());
  }

  @Test
  @Tag("RES-319")
  void deleteSendsBodylessDeleteAndReturnsWholeBody() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      server.resetAll();
      server.stubFor(delete(urlEqualTo("/article_redirects/8"))
          .willReturn(aResponse().withStatus(200)
              .withBody("{\"id\":8,\"deleted\":true}")));
      try (GistClient client = client()) {
        JsonNode result = async
            ? await(client.articleRedirects().deleteAsync(8))
            : client.articleRedirects().delete(8);
        assertEquals(2, result.size());
        assertEquals(8, result.get("id").asInt());
        assertTrue(result.get("deleted").asBoolean());
        assertNull(result.get("message"));
      }
      List<LoggedRequest> requests =
          server.findAll(deleteRequestedFor(urlEqualTo("/article_redirects/8")));
      assertEquals(1, requests.size());
      assertEquals("", requests.get(0).getBodyAsString());
      assertFalse(requests.get(0).containsHeader("Content-Type"));
      assertEquals("Bearer tok", requests.get(0).getHeader("Authorization"));
    }
  }

  @Test
  @Tag("RES-320")
  void deleteReadOnlyKeyRaisesPermissionError() throws Exception {
    String body = "{\"errors\":[{\"code\":\"action_forbidden\","
        + "\"message\":\"This API key is read only\"}]}";
    for (boolean async : new boolean[] {false, true}) {
      server.resetAll();
      server.stubFor(delete(urlEqualTo("/article_redirects/8"))
          .willReturn(aResponse().withStatus(403).withBody(body)));
      TestSupport.RecordingPause pause = new TestSupport.RecordingPause();
      try (GistClient client = clientWithToken("read-only-key", 2, pause)) {
        Throwable failure = callFailure(
            async,
            () -> client.articleRedirects().delete(8),
            () -> client.articleRedirects().deleteAsync(8));
        PermissionError error = assertInstanceOf(PermissionError.class, failure);
        assertEquals(Integer.valueOf(403), error.getStatus());
        assertEquals("action_forbidden", error.getCode());
        assertEquals("This API key is read only", error.getMessage());
      }
      List<LoggedRequest> requests =
          server.findAll(deleteRequestedFor(urlEqualTo("/article_redirects/8")));
      assertEquals(1, requests.size());
      assertEquals("", requests.get(0).getBodyAsString());
      assertFalse(requests.get(0).containsHeader("Content-Type"));
      assertEquals("Bearer read-only-key", requests.get(0).getHeader("Authorization"));
      assertTrue(pause.delays.isEmpty());
    }
  }

  @Test
  void localValidationRejectsInvalidIdsBeforeIo() throws Exception {
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        for (Object invalid : new Object[] {null, "", " "}) {
          String message = "id is required";
          assertLocalFailure(
              async,
              () -> client.articleRedirects().find(invalid),
              () -> client.articleRedirects().findAsync(invalid),
              message);
          assertLocalFailure(
              async,
              () -> client.articleRedirects().update(invalid, TestSupport.map("target_type", "help_center")),
              () -> client.articleRedirects().updateAsync(invalid, TestSupport.map("target_type", "help_center")),
              message);
          assertLocalFailure(
              async,
              () -> client.articleRedirects().delete(invalid),
              () -> client.articleRedirects().deleteAsync(invalid),
              message);
        }
        for (String invalid : new String[] {".", ".."}) {
          String message = "id is invalid";
          assertLocalFailure(
              async,
              () -> client.articleRedirects().find(invalid),
              () -> client.articleRedirects().findAsync(invalid),
              message);
          assertLocalFailure(
              async,
              () -> client.articleRedirects().update(invalid, TestSupport.map("target_type", "help_center")),
              () -> client.articleRedirects().updateAsync(invalid, TestSupport.map("target_type", "help_center")),
              message);
          assertLocalFailure(
              async,
              () -> client.articleRedirects().delete(invalid),
              () -> client.articleRedirects().deleteAsync(invalid),
              message);
        }
      }
    }
    server.verify(0, anyRequestedFor(anyUrl()));
  }

  @Test
  void idsAreEncodedAndIntegerAndStringIdsAreAccepted() throws Exception {
    server.stubFor(get(urlEqualTo("/article_redirects/a%2Fb%2Ec"))
        .willReturn(aResponse().withStatus(200).withBody("{\"redirect\":{\"id\":\"a/b.c\"}}")));
    server.stubFor(get(urlEqualTo("/article_redirects/7"))
        .willReturn(aResponse().withStatus(200).withBody("{\"redirect\":{\"id\":7}}")));
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        JsonNode encoded = async
            ? await(client.articleRedirects().findAsync("a/b.c"))
            : client.articleRedirects().find("a/b.c");
        assertEquals("a/b.c", encoded.get("id").asText());
        JsonNode numeric = async
            ? await(client.articleRedirects().findAsync(7))
            : client.articleRedirects().find(7);
        assertEquals(7, numeric.get("id").asInt());
      }
    }
    server.verify(2, getRequestedFor(urlEqualTo("/article_redirects/a%2Fb%2Ec")));
    server.verify(2, getRequestedFor(urlEqualTo("/article_redirects/7")));
  }

  @Test
  void queryAttributesAndCallerInputsAreNotMutated() throws Exception {
    Map<String, Object> attrs = new LinkedHashMap<>();
    attrs.put("from_url", "/article/42-old");
    attrs.put("locale", "en");
    attrs.put("target_type", "article");
    attrs.put("target_id", 71);
    Map<String, Object> nested = new LinkedHashMap<>();
    nested.put("flag", false);
    List<String> items = new ArrayList<>(List.of("a", "b"));
    nested.put("items", items);
    attrs.put("metadata", nested);
    Map<String, Object> attrsSnapshot = new LinkedHashMap<>(attrs);
    Map<String, Object> query = TestSupport.map(
        "locale", "en", "q", "100% old", "page", 2, "per_page", 10, "unused", null);
    Map<String, Object> querySnapshot = new LinkedHashMap<>(query);
    String expectedBody = "{\"from_url\":\"/article/42-old\",\"locale\":\"en\","
        + "\"target_type\":\"article\",\"target_id\":71,"
        + "\"metadata\":{\"flag\":false,\"items\":[\"a\",\"b\"]}}";
    server.stubFor(get(urlEqualTo("/article_redirects?locale=en&q=100%25+old&page=2&per_page=10"))
        .willReturn(aResponse().withStatus(200).withBody("{\"redirects\":[]}")));
    server.stubFor(post(urlEqualTo("/article_redirects"))
        .willReturn(aResponse().withStatus(200).withBody("{\"redirect\":{\"id\":8}}")));
    server.stubFor(patch(urlEqualTo("/article_redirects/8"))
        .willReturn(aResponse().withStatus(200).withBody("{\"redirect\":{\"id\":8}}")));
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        Page page = async
            ? awaitPage(client.articleRedirects().listAsync(query))
            : client.articleRedirects().list(query);
        assertEquals(0, page.size());
        JsonNode created = async
            ? await(client.articleRedirects().createAsync(attrs))
            : client.articleRedirects().create(attrs);
        assertEquals(8, created.get("id").asInt());
        JsonNode updated = async
            ? await(client.articleRedirects().updateAsync(8, attrs))
            : client.articleRedirects().update(8, attrs);
        assertEquals(8, updated.get("id").asInt());
      }
    }
    assertEquals(querySnapshot, query);
    assertEquals(attrsSnapshot, attrs);
    assertEquals(5, attrs.size());
    assertSame(nested, attrs.get("metadata"));
    assertSame(items, nested.get("items"));
    assertEquals(List.of("a", "b"), items);
    server.verify(2, postRequestedFor(urlEqualTo("/article_redirects"))
        .withRequestBody(equalTo(expectedBody))
        .withHeader("Content-Type", equalTo("application/json")));
    server.verify(2, patchRequestedFor(urlEqualTo("/article_redirects/8"))
        .withRequestBody(equalTo(expectedBody))
        .withHeader("Content-Type", equalTo("application/json")));
  }

  @Test
  void listWithoutParamsOmitsQuestionMarkAndEmptyResponsesGiveEmptyPages() throws Exception {
    server.stubFor(get(urlEqualTo("/article_redirects"))
        .willReturn(aResponse().withStatus(200).withBody("{\"redirects\":[]}")));
    try (GistClient client = client()) {
      assertEquals(0, client.articleRedirects().list().size());
      assertEquals(0, client.articleRedirects().listAsync().get(5, TimeUnit.SECONDS).size());
    }
    server.verify(2, getRequestedFor(urlEqualTo("/article_redirects")));
  }

  @Test
  void http200ErrorsBodyRaisesUnprocessableEntity() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      server.resetAll();
      server.stubFor(post(urlEqualTo("/article_redirects"))
          .willReturn(aResponse().withStatus(200).withBody("{\"errors\":[\"x\"]}")));
      try (GistClient client = client()) {
        Throwable failure = callFailure(
            async,
            () -> client.articleRedirects().create(TestSupport.map("from_url", "/article/1", "locale", "en", "target_type", "help_center")),
            () -> client.articleRedirects().createAsync(TestSupport.map("from_url", "/article/1", "locale", "en", "target_type", "help_center")));
        UnprocessableEntityError error =
            assertInstanceOf(UnprocessableEntityError.class, failure);
        assertEquals(Integer.valueOf(200), error.getStatus());
        assertEquals("x", error.getMessage());
      }
      server.verify(1, postRequestedFor(urlEqualTo("/article_redirects")));
    }
    for (boolean async : new boolean[] {false, true}) {
      server.resetAll();
      server.stubFor(delete(urlEqualTo("/article_redirects/8"))
          .willReturn(aResponse().withStatus(200).withBody("{\"errors\":[\"y\"]}")));
      try (GistClient client = client()) {
        Throwable failure = callFailure(
            async,
            () -> client.articleRedirects().delete(8),
            () -> client.articleRedirects().deleteAsync(8));
        UnprocessableEntityError error =
            assertInstanceOf(UnprocessableEntityError.class, failure);
        assertEquals(Integer.valueOf(200), error.getStatus());
        assertEquals("y", error.getMessage());
      }
      server.verify(1, deleteRequestedFor(urlEqualTo("/article_redirects/8")));
    }
  }

  @Test
  void lostWriteResponsesMakeOneAttempt() throws Exception {
    String[] methods = {"create", "update", "delete"};
    for (String method : methods) {
      for (boolean async : new boolean[] {false, true}) {
        TestSupport.RecordingPause pause = new TestSupport.RecordingPause();
        try (LocalHttpFixture fixture = LocalHttpFixture.closeWithoutResponse()) {
          try (GistClient client = TestSupport.clientBuilder(fixture.baseUrl(), 2, pause).build()) {
            Throwable failure;
            switch (method) {
              case "create":
                failure = callFailure(
                    async,
                    () -> client.articleRedirects().create(TestSupport.map(
                        "from_url", "/article/42-old", "locale", "en", "target_type", "help_center")),
                    () -> client.articleRedirects().createAsync(TestSupport.map(
                        "from_url", "/article/42-old", "locale", "en", "target_type", "help_center")));
                break;
              case "update":
                failure = callFailure(
                    async,
                    () -> client.articleRedirects().update(8, TestSupport.map("target_type", "help_center")),
                    () -> client.articleRedirects().updateAsync(8, TestSupport.map("target_type", "help_center")));
                break;
              default:
                failure = callFailure(
                    async,
                    () -> client.articleRedirects().delete(8),
                    () -> client.articleRedirects().deleteAsync(8));
                break;
            }
            ConnectionError error = assertInstanceOf(ConnectionError.class, failure);
            assertNotNull(error.getCause());
            assertEquals(1, fixture.connectionCount(), method + " replayed after a lost response");
            assertEquals(1, fixture.requests().size(), method + " request count");
            String request = fixture.requests().get(0);
            if ("delete".equals(method)) {
              assertTrue(request.startsWith("DELETE /article_redirects/8 "));
            } else if ("create".equals(method)) {
              assertTrue(request.startsWith("POST /article_redirects "));
            } else {
              assertTrue(request.startsWith("PATCH /article_redirects/8 "));
            }
            assertTrue(pause.delays.isEmpty());
          }
        }
      }
    }
  }
}
