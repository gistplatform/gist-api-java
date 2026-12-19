package com.getgist.api;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.urlMatching;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.github.tomakehurst.wiremock.WireMockServer;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

/** conversations.search public POST paging seam: body, query, markers, retries and cursor links. */
@ExtendWith(ExecutedCaseTracker.class)
class ConversationsSearchTest {
  private static final String FAILURE =
      "{\"errors\":[\"Something went wrong. Please try again later.\"]}";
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

  private static GistClient client(String baseUrl, int maxRetries, TestSupport.RecordingPause pause) {
    return TestSupport.clientBuilder(baseUrl, maxRetries, pause).build();
  }

  private static Page search(
      GistClient client, Object filter, Map<String, ?> params, boolean async) throws Exception {
    if (!async) {
      return params == null
          ? client.conversations().search(filter)
          : client.conversations().search(filter, params);
    }
    CompletableFuture<Page> future = params == null
        ? client.conversations().searchAsync(filter)
        : client.conversations().searchAsync(filter, params);
    return future.get(5, TimeUnit.SECONDS);
  }

  private static Page fetchNext(Page page, boolean async) throws Exception {
    if (!async) {
      return page.nextPage();
    }
    return page.nextPageAsync().get(5, TimeUnit.SECONDS);
  }

  private static Map<String, Object> filterBlock() {
    Map<String, Object> block = new LinkedHashMap<>();
    block.put("key", "state");
    block.put("operator", "=");
    block.put("value", "open");
    return block;
  }

  @Test
  void searchDefaultsFilterQueryToEmptyArrayForSyncAndAsync() throws Exception {
    server.stubFor(post(urlEqualTo("/conversations/search"))
        .willReturn(aResponse().withStatus(200)
            .withBody("{\"conversations\":[{\"id\":1}],\"pages\":{}}")));
    try (GistClient client = client(server.baseUrl(), 0, new TestSupport.RecordingPause())) {
      for (boolean async : new boolean[] {false, true}) {
        Page page = async
            ? client.conversations().searchAsync().get(5, TimeUnit.SECONDS)
            : client.conversations().search();
        assertEquals(1, page.size());
        assertEquals(1, page.get(0).get("id").asInt());
        assertFalse(page.hasNextPage());
      }
    }
    server.verify(2, postRequestedFor(urlEqualTo("/conversations/search"))
        .withRequestBody(equalTo("{\"filter_query\":[]}"))
        .withHeader("Content-Type", equalTo("application/json")));
    server.verify(0, getRequestedFor(urlMatching(".*")));
  }

  @Test
  void singleMapArgumentSendsQueryOptionsWithEmptyFilter() throws Exception {
    server.stubFor(post(urlEqualTo("/conversations/search?per_page=5"))
        .willReturn(aResponse().withStatus(200)
            .withBody("{\"conversations\":[{\"id\":1}],\"pages\":{}}")));
    try (GistClient client = client(server.baseUrl(), 0, new TestSupport.RecordingPause())) {
      for (boolean async : new boolean[] {false, true}) {
        Page page = async
            ? client.conversations().searchAsync(Map.of("per_page", 5)).get(5, TimeUnit.SECONDS)
            : client.conversations().search(Map.of("per_page", 5));
        assertEquals(1, page.size());
        assertEquals(1, page.get(0).get("id").asInt());
        assertFalse(page.hasNextPage());
      }
    }
    server.verify(2, postRequestedFor(urlEqualTo("/conversations/search?per_page=5"))
        .withRequestBody(equalTo("{\"filter_query\":[]}"))
        .withHeader("Content-Type", equalTo("application/json")));
    server.verify(0, getRequestedFor(urlMatching(".*")));
  }

  @Test
  void searchPostsFilterQueryAndQueryParamsForSyncAndAsync() throws Exception {
    List<Map<String, Object>> filter = new ArrayList<>();
    filter.add(filterBlock());
    Map<String, Object> params = TestSupport.map(
        "page", 2,
        "per_page", 1,
        "order", "asc",
        "order_by", "updated_at",
        "status", "open",
        "starting_after", "abc",
        "unused", null);
    String target = "/conversations/search?page=2&per_page=1&order=asc"
        + "&order_by=updated_at&status=open&starting_after=abc";
    String body = "{\"filter_query\":[{\"key\":\"state\",\"operator\":\"=\",\"value\":\"open\"}]}";
    for (boolean async : new boolean[] {false, true}) {
      server.resetAll();
      server.stubFor(post(urlEqualTo(target))
          .willReturn(aResponse().withStatus(200)
              .withBody("{\"conversations\":[{\"id\":2}],\"pages\":{}}")));
      try (GistClient client = client(server.baseUrl(), 0, new TestSupport.RecordingPause())) {
        Page page = search(client, filter, params, async);
        assertEquals(1, page.size());
        assertEquals(2, page.get(0).get("id").asInt());
      }
      server.verify(1, postRequestedFor(urlEqualTo(target))
          .withRequestBody(equalTo(body))
          .withHeader("Content-Type", equalTo("application/json")));
      server.verify(0, getRequestedFor(urlMatching(".*")));
    }
  }

  @Test
  void searchNextPageRepostsSnapshottedBodyAndKeepsQuery() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      server.resetAll();
      String nextUrl = "https://evil.example/conversations/search"
          + "?page=2&starting_after=abc&order_by=updated_at";
      server.stubFor(post(urlEqualTo("/conversations/search?per_page=1"))
          .willReturn(aResponse().withStatus(200).withBody(
              "{\"conversations\":[{\"id\":1}],\"pages\":{\"next\":\"" + nextUrl + "\"}}")));
      server.stubFor(post(urlEqualTo("/conversations/search?page=2&starting_after=abc&order_by=updated_at"))
          .willReturn(aResponse().withStatus(200)
              .withBody("{\"conversations\":[{\"id\":2}],\"pages\":{}}")));
      List<Map<String, Object>> filter = new ArrayList<>();
      filter.add(filterBlock());
      Map<String, Object> params = TestSupport.map("per_page", 1);
      String originalBody =
          "{\"filter_query\":[{\"key\":\"state\",\"operator\":\"=\",\"value\":\"open\"}]}";
      try (GistClient client = client(server.baseUrl(), 0, new TestSupport.RecordingPause())) {
        Page page = search(client, filter, params, async);
        filter.get(0).put("value", "pending");
        filter.add(filterBlock());
        Page second = fetchNext(page, async);
        assertEquals(1, second.size());
        assertEquals(2, second.get(0).get("id").asInt());
        assertFalse(second.hasNextPage());
      }
      server.verify(1, postRequestedFor(urlEqualTo("/conversations/search?per_page=1"))
          .withRequestBody(equalTo(originalBody))
          .withHeader("Content-Type", equalTo("application/json")));
      server.verify(1, postRequestedFor(
          urlEqualTo("/conversations/search?page=2&starting_after=abc&order_by=updated_at"))
          .withRequestBody(equalTo(originalBody))
          .withHeader("Content-Type", equalTo("application/json")));
      server.verify(0, getRequestedFor(urlMatching(".*")));
    }
  }

  @Test
  void searchPreservesOpaqueCursorInNextPageLink() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      String nextLink =
          "/conversations/search?starting_after=abc%2Fdef&order_by=updated_at&page=2";
      try (ScriptedHttpFixture fixture = new ScriptedHttpFixture(
          ScriptedHttpFixture.respond(200, "{\"conversations\":[{\"id\":1}],\"pages\":{\"next\":\""
              + nextLink + "\"}}"),
          ScriptedHttpFixture.respond(200, "{\"conversations\":[{\"id\":2}],\"pages\":{}}"))) {
        try (GistClient client = client(
            fixture.baseUrl(), 0, new TestSupport.RecordingPause())) {
          Page page = async
              ? client.conversations().searchAsync().get(5, TimeUnit.SECONDS)
              : client.conversations().search();
          Page second = fetchNext(page, async);
          assertEquals(2, second.get(0).get("id").asInt());
        }
        List<String> requests = fixture.requests();
        assertEquals(2, requests.size());
        assertTrue(requests.get(1).startsWith(
            "POST /conversations/search?starting_after=abc%2Fdef&order_by=updated_at&page=2 HTTP/1.1"));
        assertTrue(requests.get(1).endsWith("{\"filter_query\":[]}"));
      }
    }
  }

  @Test
  void searchEmptyConversationsObjectReturnsEmptyPage() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      server.resetAll();
      server.stubFor(post(urlEqualTo("/conversations/search"))
          .willReturn(aResponse().withStatus(200).withBody("{\"conversations\":{}}")));
      try (GistClient client = client(server.baseUrl(), 0, new TestSupport.RecordingPause())) {
        Page page = async
            ? client.conversations().searchAsync().get(5, TimeUnit.SECONDS)
            : client.conversations().search();
        assertTrue(page.isEmpty());
        assertEquals(0, page.pages().size());
        Page next = async
            ? page.nextPageAsync().get(5, TimeUnit.SECONDS)
            : page.nextPage();
        assertEquals(null, next);
      }
      server.verify(1, postRequestedFor(urlEqualTo("/conversations/search")));
    }
  }

  @Test
  void searchDoesNotRetryPost503() throws Exception {
    server.stubFor(post(urlEqualTo("/conversations/search"))
        .willReturn(aResponse().withStatus(503)
            .withBody("{\"status\":\"error\",\"errors\":\"Unavailable\"}")));
    for (boolean async : new boolean[] {false, true}) {
      TestSupport.RecordingPause pause = new TestSupport.RecordingPause();
      try (GistClient client = client(server.baseUrl(), 2, pause)) {
        if (!async) {
          ServerError error = assertThrows(
              ServerError.class, () -> client.conversations().search());
          assertEquals("Unavailable", error.getMessage());
          assertEquals(Integer.valueOf(503), error.getStatus());
        } else {
          try {
            client.conversations().searchAsync().get(5, TimeUnit.SECONDS);
            throw new AssertionError("Expected async 503 failure");
          } catch (ExecutionException e) {
            ServerError error = assertInstanceOf(ServerError.class, e.getCause());
            assertEquals("Unavailable", error.getMessage());
            assertEquals(Integer.valueOf(503), error.getStatus());
          }
        }
        assertTrue(pause.delays.isEmpty());
      }
    }
    server.verify(2, postRequestedFor(urlEqualTo("/conversations/search")));
  }

  @Test
  @Tag("CORE-039")
  void searchHttp200ErrorsAreNotRetriedOnPost() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      server.resetAll();
      server.stubFor(post(urlEqualTo("/conversations/search"))
          .willReturn(aResponse().withStatus(200).withBody(FAILURE)));
      TestSupport.RecordingPause pause = new TestSupport.RecordingPause();
      try (GistClient client = client(server.baseUrl(), 2, pause)) {
        if (!async) {
          UnprocessableEntityError error = assertThrows(
              UnprocessableEntityError.class, () -> client.conversations().search());
          assertEquals("Something went wrong. Please try again later.", error.getMessage());
          assertEquals(Integer.valueOf(200), error.getStatus());
          assertEquals(FAILURE, error.getBody());
          assertTrue(error.getErrors().isEmpty());
        } else {
          try {
            client.conversations().searchAsync().get(5, TimeUnit.SECONDS);
            throw new AssertionError("Expected async 200 error");
          } catch (ExecutionException e) {
            UnprocessableEntityError error =
                assertInstanceOf(UnprocessableEntityError.class, e.getCause());
            assertEquals("Something went wrong. Please try again later.", error.getMessage());
            assertEquals(Integer.valueOf(200), error.getStatus());
            assertEquals(FAILURE, error.getBody());
            assertTrue(error.getErrors().isEmpty());
          }
        }
        assertTrue(pause.delays.isEmpty());
      }
      server.verify(1, postRequestedFor(urlEqualTo("/conversations/search")));
    }
  }

  @Test
  void searchNextPageHttp200ErrorsCheckMarkerAndDoNotRetry() throws Exception {
    server.stubFor(post(urlEqualTo("/conversations/search"))
        .willReturn(aResponse().withStatus(200).withBody(
            "{\"conversations\":[{\"id\":1}],\"pages\":{\"next\":\"/conversations/search?page=2\"}}")));
    server.stubFor(post(urlEqualTo("/conversations/search?page=2"))
        .willReturn(aResponse().withStatus(200).withBody(FAILURE)));
    TestSupport.RecordingPause pause = new TestSupport.RecordingPause();
    try (GistClient client = client(server.baseUrl(), 2, pause)) {
      Page page = client.conversations().search();
      assertThrows(UnprocessableEntityError.class, page::nextPage);
      try {
        page.nextPageAsync().get(5, TimeUnit.SECONDS);
        throw new AssertionError("Expected async next page error");
      } catch (ExecutionException e) {
        assertInstanceOf(UnprocessableEntityError.class, e.getCause());
      }
    }
    assertTrue(pause.delays.isEmpty());
    server.verify(2, postRequestedFor(urlEqualTo("/conversations/search?page=2")));
  }
}
