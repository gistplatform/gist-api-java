package com.getgist.api;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.patch;
import static com.github.tomakehurst.wiremock.client.WireMock.patchRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.verification.LoggedRequest;
import java.time.Duration;
import java.util.ArrayList;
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

/** Help center resource contract cases RES-325 through RES-328, sync and async. */
@ExtendWith(ExecutedCaseTracker.class)
class HelpCenterTest {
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

  private static Throwable asyncFailure(CompletableFuture<?> future) throws Exception {
    try {
      future.get(5, TimeUnit.SECONDS);
      throw new AssertionError("Expected async failure");
    } catch (ExecutionException e) {
      return e.getCause();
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

  @Test
  @Tag("RES-325")
  void contentsRequestsHomeItemsWithQueryParamsAndReturnsItemsList() throws Exception {
    String url = "https://api.getgist.com/help_center/contents"
        + "?language=en&page=1&per_page=20";
    server.stubFor(get(urlEqualTo("/help_center/contents?language=en&page=1&per_page=20"))
        .willReturn(aResponse().withStatus(200).withBody(
            "{\"items\":[{"
                + "\"type\":\"collection\",\"id\":42,\"name\":\"Guides\",\"position\":1},"
                + "{\"type\":\"collection\",\"id\":57,\"name\":\"Help\",\"position\":2}],"
                + "\"page\":{\"first\":\"" + url + "\",\"last\":\"" + url + "\"}}")));
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        Map<String, Object> query = TestSupport.map(
            "language", "en", "page", 1, "per_page", 20);
        Page page = async
            ? awaitPage(client.helpCenter().contentsAsync(query))
            : client.helpCenter().contents(query);
        assertEquals(2, page.size());
        JsonNode first = page.get(0);
        assertEquals("collection", first.get("type").asText());
        assertTrue(first.get("id").isNumber());
        assertEquals(42, first.get("id").asInt());
        assertEquals("Guides", first.get("name").asText());
        assertEquals(1, first.get("position").asInt());
        JsonNode second = page.get(1);
        assertEquals("collection", second.get("type").asText());
        assertEquals(57, second.get("id").asInt());
        assertEquals("Help", second.get("name").asText());
        assertEquals(2, second.get("position").asInt());
        assertEquals(url, page.pages().get("first").asText());
        assertEquals(url, page.pages().get("last").asText());
      }
    }
    List<LoggedRequest> requests = server.findAll(getRequestedFor(
        urlEqualTo("/help_center/contents?language=en&page=1&per_page=20")));
    assertEquals(2, requests.size());
    for (LoggedRequest request : requests) {
      assertEquals("Bearer tok", request.getHeader("Authorization"));
      assertEquals("application/json", request.getHeader("Accept"));
      assertFalse(request.containsHeader("Content-Type"));
    }
  }

  @Test
  @Tag("RES-326")
  void contentsReturnsEmptyListForEmptyHome() throws Exception {
    server.stubFor(get(urlEqualTo("/help_center/contents"))
        .willReturn(aResponse().withStatus(200).withBody("{\"items\":[],\"page\":{}}")));
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        Page page = async
            ? awaitPage(client.helpCenter().contentsAsync())
            : client.helpCenter().contents();
        assertTrue(page.isEmpty());
        assertEquals(0, page.size());
        assertTrue(page.pages().isEmpty());
        assertFalse(page.hasNextPage());
      }
    }
    server.verify(2, getRequestedFor(urlEqualTo("/help_center/contents")));
  }

  @Test
  @Tag("RES-327")
  void updateContentsPatchesJsonAndReturnsWholeSuccessBody() throws Exception {
    String body = "{\"order\":[\"collection_42\",\"collection_57\"]}";
    for (boolean async : new boolean[] {false, true}) {
      server.resetAll();
      server.stubFor(patch(urlEqualTo("/help_center/contents"))
          .withRequestBody(equalTo(body))
          .willReturn(aResponse().withStatus(200).withBody("{\"success\":true}")));
      Map<String, Object> changes = TestSupport.map(
          "order", List.of("collection_42", "collection_57"));
      try (GistClient client = client()) {
        JsonNode result = async
            ? await(client.helpCenter().updateContentsAsync(changes))
            : client.helpCenter().updateContents(changes);
        assertEquals(1, result.size());
        assertTrue(result.get("success").asBoolean());
      }
      server.verify(1, patchRequestedFor(urlEqualTo("/help_center/contents"))
          .withRequestBody(equalTo(body))
          .withHeader("Content-Type", equalTo("application/json"))
          .withHeader("Authorization", equalTo("Bearer tok")));
    }
  }

  @Test
  @Tag("RES-328")
  void updateContentsOrdersAndRemovesHomeCollectionsAndRejectsArticles() throws Exception {
    String orderBody = "{\"order\":[\"collection_42\",\"collection_57\"]}";
    String removeBody = "{\"remove\":[\"collection_57\"]}";
    String rejectBody = "{\"order\":[\"article_7\"]}";
    String message = "Only collections can be removed or placed on home";
    Map<String, Object> order = TestSupport.map(
        "order", List.of("collection_42", "collection_57"));
    Map<String, Object> remove = TestSupport.map("remove", List.of("collection_57"));
    Map<String, Object> reject = TestSupport.map("order", List.of("article_7"));
    for (boolean async : new boolean[] {false, true}) {
      server.resetAll();
      server.stubFor(patch(urlEqualTo("/help_center/contents"))
          .withRequestBody(equalTo(orderBody))
          .willReturn(aResponse().withStatus(200).withBody("{\"success\":true}")));
      server.stubFor(patch(urlEqualTo("/help_center/contents"))
          .withRequestBody(equalTo(removeBody))
          .willReturn(aResponse().withStatus(200).withBody("{\"success\":true}")));
      server.stubFor(patch(urlEqualTo("/help_center/contents"))
          .withRequestBody(equalTo(rejectBody))
          .willReturn(aResponse().withStatus(422).withBody("{\"message\":\"" + message + "\"}")));
      try (GistClient client = client()) {
        JsonNode ordered = async
            ? await(client.helpCenter().updateContentsAsync(order))
            : client.helpCenter().updateContents(order);
        assertEquals(1, ordered.size());
        assertTrue(ordered.get("success").asBoolean());
        JsonNode removed = async
            ? await(client.helpCenter().updateContentsAsync(remove))
            : client.helpCenter().updateContents(remove);
        assertEquals(1, removed.size());
        assertTrue(removed.get("success").asBoolean());
        Throwable failure = callFailure(
            async,
            () -> client.helpCenter().updateContents(reject),
            () -> client.helpCenter().updateContentsAsync(reject));
        UnprocessableEntityError error =
            assertInstanceOf(UnprocessableEntityError.class, failure);
        assertEquals(Integer.valueOf(422), error.getStatus());
        assertEquals(message, error.getMessage());
        assertTrue(error.getErrors().isEmpty());
      }
      server.verify(1, patchRequestedFor(urlEqualTo("/help_center/contents"))
          .withRequestBody(equalTo(orderBody)));
      server.verify(1, patchRequestedFor(urlEqualTo("/help_center/contents"))
          .withRequestBody(equalTo(removeBody)));
      server.verify(1, patchRequestedFor(urlEqualTo("/help_center/contents"))
          .withRequestBody(equalTo(rejectBody)));
    }
  }

  @Test
  void contentsPreservesLanguageWhenFollowingNextPage() throws Exception {
    String nextUrl = "https://api.getgist.com/help_center/contents"
        + "?language=en&page=2&per_page=1";
    String firstQuery = "/help_center/contents?language=en&page=1&per_page=1";
    String secondQuery = "/help_center/contents?language=en&page=2&per_page=1";
    server.stubFor(get(urlEqualTo(firstQuery))
        .willReturn(aResponse().withStatus(200).withBody(
            "{\"items\":[{\"type\":\"collection\",\"id\":42,\"name\":\"Guides\","
                + "\"position\":1}],\"page\":{\"next\":\"" + nextUrl + "\"}}")));
    server.stubFor(get(urlEqualTo(secondQuery))
        .willReturn(aResponse().withStatus(200).withBody(
            "{\"items\":[{\"type\":\"collection\",\"id\":57,\"name\":\"Help\","
                + "\"position\":2}],\"page\":{}}")));
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        Map<String, Object> query = TestSupport.map(
            "language", "en", "page", 1, "per_page", 1);
        Page firstPage = async
            ? awaitPage(client.helpCenter().contentsAsync(query))
            : client.helpCenter().contents(query);
        assertEquals(1, firstPage.size());
        assertEquals(42, firstPage.get(0).get("id").asInt());
        assertEquals(nextUrl, firstPage.pages().get("next").asText());
        assertTrue(firstPage.hasNextPage());
        Page secondPage = async
            ? firstPage.nextPageAsync().get(5, TimeUnit.SECONDS)
            : firstPage.nextPage();
        assertEquals(1, secondPage.size());
        assertEquals(57, secondPage.get(0).get("id").asInt());
        assertFalse(secondPage.hasNextPage());
      }
    }
    server.verify(2, getRequestedFor(urlEqualTo(firstQuery)));
    server.verify(2, getRequestedFor(urlEqualTo(secondQuery)));
  }

  @Test
  void updateContentsRejectsMixedActionsWithFlatUnprocessableEntity() throws Exception {
    String body = "{\"order\":[\"collection_42\"],\"move\":[\"collection_57\"]}";
    String message =
        "Supply one array of order, move or remove and optional position for move only";
    String errorBody = "{\"message\":\"" + message + "\"}";
    Map<String, Object> changes = TestSupport.map(
        "order", List.of("collection_42"), "move", List.of("collection_57"));
    for (boolean async : new boolean[] {false, true}) {
      server.resetAll();
      server.stubFor(patch(urlEqualTo("/help_center/contents"))
          .withRequestBody(equalTo(body))
          .willReturn(aResponse().withStatus(422).withBody(errorBody)));
      try (GistClient client = client()) {
        Throwable failure = callFailure(
            async,
            () -> client.helpCenter().updateContents(changes),
            () -> client.helpCenter().updateContentsAsync(changes));
        UnprocessableEntityError error =
            assertInstanceOf(UnprocessableEntityError.class, failure);
        assertEquals(Integer.valueOf(422), error.getStatus());
        assertEquals(message, error.getMessage());
        assertTrue(error.getErrors().isEmpty());
        assertEquals(errorBody, error.getBody());
      }
      server.verify(1, patchRequestedFor(urlEqualTo("/help_center/contents"))
          .withRequestBody(equalTo(body)));
    }
  }

  @Test
  void updateContentsReturnsWholeBodyWithUnknownFieldsAndRaisesOnHttp200ErrorsBody()
      throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      server.resetAll();
      server.stubFor(patch(urlEqualTo("/help_center/contents"))
          .willReturn(aResponse().withStatus(200)
              .withBody("{\"success\":false,\"message\":\"kept\",\"extra\":{\"n\":1}}")));
      Map<String, Object> changes = TestSupport.map("order", List.of("collection_42"));
      try (GistClient client = client()) {
        JsonNode result = async
            ? await(client.helpCenter().updateContentsAsync(changes))
            : client.helpCenter().updateContents(changes);
        assertEquals(3, result.size());
        assertFalse(result.get("success").asBoolean());
        assertEquals("kept", result.get("message").asText());
        assertEquals(1, result.get("extra").get("n").asInt());
      }
      server.resetAll();
      server.stubFor(patch(urlEqualTo("/help_center/contents"))
          .willReturn(aResponse().withStatus(200).withBody("{\"errors\":[\"x\"]}")));
      try (GistClient client = client()) {
        Throwable failure = callFailure(
            async,
            () -> client.helpCenter().updateContents(changes),
            () -> client.helpCenter().updateContentsAsync(changes));
        UnprocessableEntityError error =
            assertInstanceOf(UnprocessableEntityError.class, failure);
        assertEquals(Integer.valueOf(200), error.getStatus());
        assertEquals("x", error.getMessage());
      }
      server.verify(1, patchRequestedFor(urlEqualTo("/help_center/contents")));
    }
  }

  @Test
  void readOnlyKeyCanReadHomeContentsButUpdateIsForbidden() throws Exception {
    TestSupport.RecordingPause pause = new TestSupport.RecordingPause();
    server.stubFor(get(urlEqualTo("/help_center/contents"))
        .willReturn(aResponse().withStatus(200).withBody(
            "{\"items\":[{\"type\":\"collection\",\"id\":42,\"name\":\"Guides\","
                + "\"position\":1}],\"page\":{}}")));
    try (GistClient client = clientWithToken("read-only-key", 2, pause)) {
      for (boolean async : new boolean[] {false, true}) {
        Page page = async
            ? awaitPage(client.helpCenter().contentsAsync())
            : client.helpCenter().contents();
        assertEquals(1, page.size());
        assertEquals(42, page.get(0).get("id").asInt());
      }
    }
    server.verify(2, getRequestedFor(urlEqualTo("/help_center/contents"))
        .withHeader("Authorization", equalTo("Bearer read-only-key")));
    String errorBody = "{\"errors\":[{\"code\":\"action_forbidden\","
        + "\"message\":\"This API key is read only\"}]}";
    for (boolean async : new boolean[] {false, true}) {
      server.resetAll();
      server.stubFor(patch(urlEqualTo("/help_center/contents"))
          .willReturn(aResponse().withStatus(403).withBody(errorBody)));
      try (GistClient client = clientWithToken("read-only-key", 2, pause)) {
        Throwable failure = callFailure(
            async,
            () -> client.helpCenter().updateContents(
                TestSupport.map("order", List.of("collection_42"))),
            () -> client.helpCenter().updateContentsAsync(
                TestSupport.map("order", List.of("collection_42"))));
        PermissionError error = assertInstanceOf(PermissionError.class, failure);
        assertEquals(Integer.valueOf(403), error.getStatus());
        assertEquals("action_forbidden", error.getCode());
        assertEquals("This API key is read only", error.getMessage());
      }
      List<LoggedRequest> requests =
          server.findAll(patchRequestedFor(urlEqualTo("/help_center/contents")));
      assertEquals(1, requests.size());
      assertEquals("Bearer read-only-key", requests.get(0).getHeader("Authorization"));
      assertTrue(pause.delays.isEmpty());
    }
  }

  @Test
  void updateContentsPreservesEntriesOrderAndCallerInput() throws Exception {
    Map<String, Object> entry = TestSupport.map("type", "collection", "id", 57);
    List<Object> entries = new ArrayList<>(List.of("collection_42", entry));
    Map<String, Object> changes = TestSupport.map("move", entries, "position", 2);
    String body = "{\"move\":[\"collection_42\",{\"type\":\"collection\",\"id\":57}],"
        + "\"position\":2}";
    server.stubFor(patch(urlEqualTo("/help_center/contents"))
        .withRequestBody(equalTo(body))
        .willReturn(aResponse().withStatus(200).withBody("{\"success\":true}")));
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        JsonNode result = async
            ? await(client.helpCenter().updateContentsAsync(changes))
            : client.helpCenter().updateContents(changes);
        assertTrue(result.get("success").asBoolean());
      }
    }
    assertEquals(2, entries.size());
    assertEquals("collection_42", entries.get(0));
    assertSame(entry, entries.get(1));
    assertSame(entries, changes.get("move"));
    assertEquals(Integer.valueOf(2), changes.get("position"));
    server.verify(2, patchRequestedFor(urlEqualTo("/help_center/contents"))
        .withRequestBody(equalTo(body))
        .withHeader("Content-Type", equalTo("application/json")));
  }

  @Test
  void lostUpdateContentsResponseMakesOneAttempt() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      TestSupport.RecordingPause pause = new TestSupport.RecordingPause();
      try (LocalHttpFixture fixture = LocalHttpFixture.closeWithoutResponse()) {
        try (GistClient client =
            TestSupport.clientBuilder(fixture.baseUrl(), 2, pause).build()) {
          Throwable failure = callFailure(
              async,
              () -> client.helpCenter().updateContents(
                  TestSupport.map("order", List.of("collection_42"))),
              () -> client.helpCenter().updateContentsAsync(
                  TestSupport.map("order", List.of("collection_42"))));
          ConnectionError error = assertInstanceOf(ConnectionError.class, failure);
          assertNotNull(error.getCause());
          assertEquals(1, fixture.connectionCount());
          assertEquals(1, fixture.requests().size());
          assertTrue(fixture.requests().get(0).startsWith("PATCH /help_center/contents "));
          assertTrue(pause.delays.isEmpty());
        }
      }
    }
  }
}
