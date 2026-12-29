package com.getgist.api;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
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
import static com.github.tomakehurst.wiremock.client.WireMock.urlMatching;
import static com.github.tomakehurst.wiremock.stubbing.Scenario.STARTED;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.github.tomakehurst.wiremock.WireMockServer;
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

/** Conversations resource through the public GistClient: inventory, sync/async, markers and validation. */
@ExtendWith(ExecutedCaseTracker.class)
class ConversationsTest {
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

  private static Throwable callFailure(
      boolean async, Executable syncCall, Supplier<? extends CompletableFuture<?>> asyncCall)
      throws Exception {
    if (!async) {
      return assertThrows(Error.class, syncCall);
    }
    return asyncFailure(asyncCall.get());
  }

  private static Page awaitPage(CompletableFuture<Page> future) throws Exception {
    return future.get(5, TimeUnit.SECONDS);
  }

  private static JsonNode await(CompletableFuture<JsonNode> future) throws Exception {
    return future.get(5, TimeUnit.SECONDS);
  }

  private static Page nextPage(Page page, boolean async) throws Exception {
    return async ? awaitPage(page.nextPageAsync()) : page.nextPage();
  }

  private static Throwable asyncFailure(CompletableFuture<?> future) throws Exception {
    try {
      future.get(5, TimeUnit.SECONDS);
      throw new AssertionError("Expected async failure");
    } catch (ExecutionException e) {
      return e.getCause();
    }
  }

  private static void assertJson(String expected, JsonNode actual) throws Exception {
    assertEquals(Json.parse(expected), actual);
  }

  private static void assertNoRequests() {
    server.verify(0, getRequestedFor(urlMatching(".*")));
    server.verify(0, postRequestedFor(urlMatching(".*")));
    server.verify(0, patchRequestedFor(urlMatching(".*")));
    server.verify(0, deleteRequestedFor(urlMatching(".*")));
  }

  private static void assertInvalidId(boolean async, Supplier<?> call, String expectedMessage)
      throws Exception {
    if (!async) {
      IllegalArgumentException error =
          assertThrows(IllegalArgumentException.class, () -> call.get());
      assertEquals(expectedMessage, error.getMessage());
    } else {
      Object result = call.get();
      CompletableFuture<?> future =
          assertInstanceOf(CompletableFuture.class, result, "Async call must return a future");
      Throwable failure = asyncFailure(future);
      IllegalArgumentException error =
          assertInstanceOf(IllegalArgumentException.class, failure);
      assertEquals(expectedMessage, error.getMessage());
    }
  }

  private static Map<String, Object> filterBlock() {
    Map<String, Object> block = new LinkedHashMap<>();
    block.put("field", "state");
    block.put("operator", "=");
    block.put("value", "open");
    return block;
  }

  private static List<Map<String, Object>> filter() {
    List<Map<String, Object>> filter = new ArrayList<>();
    filter.add(filterBlock());
    return filter;
  }

  @Test
  @Tag("RES-101")
  void listRequestsQueryParamsAndReturnsList() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      server.resetAll();
      server.stubFor(get(urlEqualTo("/conversations?status=open&page=2"))
          .willReturn(aResponse().withStatus(200).withBody(
              "{\"conversations\":[{\"id\":1,\"status\":\"open\"}],\"pages\":{}}")));
      Map<String, Object> query = TestSupport.map("status", "open", "page", 2);
      try (GistClient client = client()) {
        Page page = async
            ? awaitPage(client.conversations().listAsync(query))
            : client.conversations().list(query);
        assertEquals(1, page.size());
        assertJson("{\"id\":1,\"status\":\"open\"}", page.get(0));
        assertJson("{}", page.pages());
      }
      assertEquals(TestSupport.map("status", "open", "page", 2), query);
      server.verify(1, getRequestedFor(urlEqualTo("/conversations?status=open&page=2")));
    }
  }

  @Test
  @Tag("RES-102")
  void listTreatsEmptyConversationsObjectAsEmptyList() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      server.resetAll();
      server.stubFor(get(urlEqualTo("/conversations"))
          .willReturn(aResponse().withStatus(200).withBody("{\"conversations\":{}}")));
      try (GistClient client = client()) {
        Page page = async
            ? awaitPage(client.conversations().listAsync())
            : client.conversations().list();
        assertInstanceOf(Page.class, page);
        assertEquals(0, page.size());
        assertTrue(page.isEmpty());
        assertTrue(page.records().isEmpty());
      }
      server.verify(1, getRequestedFor(urlEqualTo("/conversations")));
    }
  }

  @Test
  @Tag("RES-103")
  void listSendsStartingAfterAndOrderByParams() throws Exception {
    String target = "/conversations?starting_after=abc&order_by=updated_at";
    for (boolean async : new boolean[] {false, true}) {
      server.resetAll();
      server.stubFor(get(urlEqualTo(target))
          .willReturn(aResponse().withStatus(200).withBody(
              "{\"conversations\":[{\"id\":2}],\"pages\":{}}")));
      Map<String, Object> query = TestSupport.map("starting_after", "abc", "order_by", "updated_at");
      try (GistClient client = client()) {
        Page page = async
            ? awaitPage(client.conversations().listAsync(query))
            : client.conversations().list(query);
        assertEquals(1, page.size());
        assertJson("{\"id\":2}", page.get(0));
      }
      server.verify(1, getRequestedFor(urlEqualTo(target)));
    }
  }

  @Test
  @Tag("RES-104")
  void searchPostsFilterQueryWithQueryParams() throws Exception {
    String target = "/conversations/search?per_page=1";
    String body = "{\"filter_query\":[{\"field\":\"state\",\"operator\":\"=\",\"value\":\"open\"}]}";
    for (boolean async : new boolean[] {false, true}) {
      server.resetAll();
      server.stubFor(post(urlEqualTo(target))
          .willReturn(aResponse().withStatus(200)
              .withBody("{\"conversations\":[{\"id\":1}],\"pages\":{}}")));
      try (GistClient client = client()) {
        Map<String, Object> params = TestSupport.map("per_page", 1);
        Page page = async
            ? awaitPage(client.conversations().searchAsync(filter(), params))
            : client.conversations().search(filter(), params);
        assertEquals(1, page.size());
        assertJson("{\"id\":1}", page.get(0));
      }
      server.verify(1, postRequestedFor(urlEqualTo(target))
          .withRequestBody(equalTo(body))
          .withHeader("Content-Type", equalTo("application/json")));
    }
  }

  @Test
  @Tag("RES-105")
  void searchDefaultsFilterQueryToEmptyArray() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      server.resetAll();
      server.stubFor(post(urlEqualTo("/conversations/search"))
          .willReturn(aResponse().withStatus(200)
              .withBody("{\"conversations\":[],\"pages\":{}}")));
      try (GistClient client = client()) {
        Page page = async
            ? awaitPage(client.conversations().searchAsync())
            : client.conversations().search();
        assertEquals(0, page.size());
      }
      server.verify(1, postRequestedFor(urlEqualTo("/conversations/search"))
          .withRequestBody(equalTo("{\"filter_query\":[]}")));
    }
  }

  @Test
  @Tag("RES-106")
  void searchNextPageRepostsSameBody() throws Exception {
    String filterBody =
        "{\"filter_query\":[{\"field\":\"state\",\"operator\":\"=\",\"value\":\"open\"}]}";
    String nextUrl = "https://api.getgist.com/conversations/search?page=2&per_page=1";
    for (boolean async : new boolean[] {false, true}) {
      server.resetAll();
      server.stubFor(post(urlEqualTo("/conversations/search?per_page=1"))
          .willReturn(aResponse().withStatus(200).withBody(
              "{\"conversations\":[{\"id\":1}],\"pages\":{\"next\":\"" + nextUrl + "\"}}")));
      server.stubFor(post(urlEqualTo("/conversations/search?page=2&per_page=1"))
          .willReturn(aResponse().withStatus(200).withBody(
              "{\"conversations\":[{\"id\":2}],\"pages\":{}}")));
      List<Map<String, Object>> filter = filter();
      Map<String, Object> params = TestSupport.map("per_page", 1);
      try (GistClient client = client()) {
        Page first = async
            ? awaitPage(client.conversations().searchAsync(filter, params))
            : client.conversations().search(filter, params);
        filter.get(0).put("value", "closed");
        filter.add(filterBlock());
        params.put("per_page", 99);
        Page second = nextPage(first, async);
        assertInstanceOf(Page.class, second);
        assertEquals(1, second.size());
        assertJson("{\"id\":2}", second.get(0));
      }
      server.verify(1, postRequestedFor(urlEqualTo("/conversations/search?per_page=1"))
          .withRequestBody(equalTo(filterBody)));
      server.verify(1, postRequestedFor(urlEqualTo("/conversations/search?page=2&per_page=1"))
          .withRequestBody(equalTo(filterBody))
          .withHeader("Content-Type", equalTo("application/json")));
    }
  }

  @Test
  @Tag("RES-107")
  void searchAutoPagesOverPost() throws Exception {
    String nextUrl = "https://api.getgist.com/conversations/search?page=2&per_page=1";
    for (boolean async : new boolean[] {false, true}) {
      server.resetAll();
      server.stubFor(post(urlEqualTo("/conversations/search?per_page=1"))
          .willReturn(aResponse().withStatus(200).withBody(
              "{\"conversations\":[{\"id\":1}],\"pages\":{\"next\":\"" + nextUrl + "\"}}")));
      server.stubFor(post(urlEqualTo("/conversations/search?page=2&per_page=1"))
          .willReturn(aResponse().withStatus(200).withBody(
              "{\"conversations\":[{\"id\":2}],\"pages\":{}}")));
      List<Map<String, Object>> filter = filter();
      Map<String, Object> params = TestSupport.map("per_page", 1);
      try (GistClient client = client()) {
        Page page = async
            ? awaitPage(client.conversations().searchAsync(filter, params))
            : client.conversations().search(filter, params);
        List<Integer> ids = new ArrayList<>();
        if (!async) {
          for (JsonNode record : page.autoPagingIterable()) {
            ids.add(record.get("id").asInt());
          }
        } else {
          Page current = page;
          while (current != null) {
            for (JsonNode record : current) {
              ids.add(record.get("id").asInt());
            }
            current = current.hasNextPage() ? awaitPage(current.nextPageAsync()) : null;
          }
        }
        assertEquals(List.of(1, 2), ids);
      }
      server.verify(1, postRequestedFor(urlEqualTo("/conversations/search?per_page=1")));
      server.verify(1, postRequestedFor(urlEqualTo("/conversations/search?page=2&per_page=1")));
    }
  }

  @Test
  @Tag("RES-108")
  void searchFollowsCursorLinkWithSameBody() throws Exception {
    String nextUrl = "https://api.getgist.com/conversations/search?starting_after=xyz";
    for (boolean async : new boolean[] {false, true}) {
      server.resetAll();
      server.stubFor(post(urlEqualTo("/conversations/search"))
          .willReturn(aResponse().withStatus(200).withBody(
              "{\"conversations\":[{\"id\":1}],\"pages\":{\"next\":\"" + nextUrl + "\"}}")));
      server.stubFor(post(urlEqualTo("/conversations/search?starting_after=xyz"))
          .willReturn(aResponse().withStatus(200).withBody(
              "{\"conversations\":[{\"id\":2}],\"pages\":{}}")));
      try (GistClient client = client()) {
        Page first = async
            ? awaitPage(client.conversations().searchAsync())
            : client.conversations().search();
        Page second = nextPage(first, async);
        assertEquals(1, second.size());
        assertJson("{\"id\":2}", second.get(0));
      }
      server.verify(1, postRequestedFor(urlEqualTo("/conversations/search?starting_after=xyz"))
          .withRequestBody(equalTo("{\"filter_query\":[]}"))
          .withHeader("Content-Type", equalTo("application/json")));
    }
  }

  @Test
  @Tag("RES-109")
  void searchPostsForeignNextLinkAgainstBaseUrl() throws Exception {
    String nextUrl = "https://evil.example/conversations/search?page=2";
    for (boolean async : new boolean[] {false, true}) {
      server.resetAll();
      server.stubFor(post(urlEqualTo("/conversations/search"))
          .willReturn(aResponse().withStatus(200).withBody(
              "{\"conversations\":[{\"id\":1}],\"pages\":{\"next\":\"" + nextUrl + "\"}}")));
      server.stubFor(post(urlEqualTo("/conversations/search?page=2"))
          .willReturn(aResponse().withStatus(200).withBody(
              "{\"conversations\":[{\"id\":2}],\"pages\":{}}")));
      try (GistClient client = client()) {
        Page first = async
            ? awaitPage(client.conversations().searchAsync())
            : client.conversations().search();
        Page second = nextPage(first, async);
        assertEquals(1, second.size());
        assertJson("{\"id\":2}", second.get(0));
      }
      server.verify(1, postRequestedFor(urlEqualTo("/conversations/search?page=2"))
          .withRequestBody(equalTo("{\"filter_query\":[]}")));
      server.verify(0, postRequestedFor(urlEqualTo("/conversations/search?page=2"))
          .withHeader("Host", equalTo("evil.example")));
    }
  }

  @Test
  @Tag("RES-110")
  void searchDoesNotRetry503() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      server.resetAll();
      server.stubFor(post(urlEqualTo("/conversations/search"))
          .willReturn(aResponse().withStatus(503)
              .withBody("{\"status\":\"error\",\"errors\":\"Unavailable\"}")));
      TestSupport.RecordingPause pause = new TestSupport.RecordingPause();
      try (GistClient client = client(2, pause)) {
        if (!async) {
          ServerError error = assertThrows(
              ServerError.class, () -> client.conversations().search());
          assertEquals(503, error.getStatus());
          assertEquals("Unavailable", error.getMessage());
        } else {
          Throwable failure = asyncFailure(client.conversations().searchAsync());
          ServerError error = assertInstanceOf(ServerError.class, failure);
          assertEquals(503, error.getStatus());
          assertEquals("Unavailable", error.getMessage());
        }
        assertTrue(pause.delays.isEmpty());
      }
      server.verify(1, postRequestedFor(urlEqualTo("/conversations/search")));
    }
  }

  @Test
  @Tag("RES-111")
  void searchTreatsEmptyConversationsObjectAsEmptyList() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      server.resetAll();
      server.stubFor(post(urlEqualTo("/conversations/search"))
          .willReturn(aResponse().withStatus(200).withBody("{\"conversations\":{}}")));
      try (GistClient client = client()) {
        Page page = async
            ? awaitPage(client.conversations().searchAsync())
            : client.conversations().search();
        assertInstanceOf(Page.class, page);
        assertTrue(page.isEmpty());
        assertTrue(page.records().isEmpty());
      }
      server.verify(1, postRequestedFor(urlEqualTo("/conversations/search")));
    }
  }

  @Test
  @Tag("RES-112")
  void findFetchesByAndUnwrapsConversation() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      server.resetAll();
      server.stubFor(get(urlEqualTo("/conversations/5"))
          .willReturn(aResponse().withStatus(200)
              .withBody("{\"conversation\":{\"id\":5,\"title\":\"Help\"}}")));
      try (GistClient client = client()) {
        JsonNode result = async
            ? await(client.conversations().findAsync(5))
            : client.conversations().find(5);
        assertJson("{\"id\":5,\"title\":\"Help\"}", result);
      }
      server.verify(1, getRequestedFor(urlEqualTo("/conversations/5")));
    }
  }

  @Test
  @Tag("RES-113")
  void findRejectsNullIdBeforeIo() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      server.resetAll();
      try (GistClient client = client()) {
        assertInvalidId(async,
            () -> async ? (Object) client.conversations().findAsync(null)
                : client.conversations().find(null),
            "id is required");
      }
      assertNoRequests();
    }
  }

  @Test
  @Tag("RES-114")
  void createPostsAttributesAndUnwrapsConversation() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      server.resetAll();
      server.stubFor(post(urlEqualTo("/conversations"))
          .willReturn(aResponse().withStatus(201)
              .withBody("{\"conversation\":{\"id\":3,\"subject\":\"Help\"}}")));
      Map<String, Object> attrs = TestSupport.map("subject", "Help");
      try (GistClient client = client()) {
        JsonNode result = async
            ? await(client.conversations().createAsync(attrs))
            : client.conversations().create(attrs);
        assertJson("{\"id\":3,\"subject\":\"Help\"}", result);
      }
      assertEquals(TestSupport.map("subject", "Help"), attrs);
      server.verify(1, postRequestedFor(urlEqualTo("/conversations"))
          .withRequestBody(equalTo("{\"subject\":\"Help\"}"))
          .withHeader("Content-Type", equalTo("application/json")));
    }
  }

  @Test
  @Tag("RES-115")
  void updatePatchesAttributesAndUnwrapsConversation() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      server.resetAll();
      server.stubFor(patch(urlEqualTo("/conversations/5"))
          .willReturn(aResponse().withStatus(200)
              .withBody("{\"conversation\":{\"id\":5,\"title\":\"Renamed\"}}")));
      Map<String, Object> attrs = TestSupport.map("title", "Renamed");
      try (GistClient client = client()) {
        JsonNode result = async
            ? await(client.conversations().updateAsync(5, attrs))
            : client.conversations().update(5, attrs);
        assertJson("{\"id\":5,\"title\":\"Renamed\"}", result);
      }
      server.verify(1, patchRequestedFor(urlEqualTo("/conversations/5"))
          .withRequestBody(equalTo("{\"title\":\"Renamed\"}"))
          .withHeader("Content-Type", equalTo("application/json")));
    }
  }

  @Test
  @Tag("RES-116")
  void updateRejectsNullIdBeforeIo() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      server.resetAll();
      try (GistClient client = client()) {
        Map<String, Object> attrs = TestSupport.map("title", "x");
        assertInvalidId(async,
            () -> async ? (Object) client.conversations().updateAsync(null, attrs)
                : client.conversations().update(null, attrs),
            "id is required");
      }
      assertNoRequests();
    }
  }

  @Test
  @Tag("RES-117")
  void updateSendsSnoozeStateAttributes() throws Exception {
    String body = "{\"state\":\"snoozed\",\"snooze_until\":1800000000,\"teammate_id\":9}";
    for (boolean async : new boolean[] {false, true}) {
      server.resetAll();
      server.stubFor(patch(urlEqualTo("/conversations/5"))
          .willReturn(aResponse().withStatus(200)
              .withBody("{\"conversation\":{\"id\":5,\"state\":\"snoozed\"}}")));
      Map<String, Object> attrs = TestSupport.map(
          "state", "snoozed", "snooze_until", 1800000000L, "teammate_id", 9);
      try (GistClient client = client()) {
        JsonNode result = async
            ? await(client.conversations().updateAsync(5, attrs))
            : client.conversations().update(5, attrs);
        assertJson("{\"id\":5,\"state\":\"snoozed\"}", result);
      }
      server.verify(1, patchRequestedFor(urlEqualTo("/conversations/5"))
          .withRequestBody(equalTo(body)));
    }
  }

  @Test
  @Tag("RES-118")
  void deleteDeletesConversationAndUnwrapsEnvelope() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      server.resetAll();
      server.stubFor(delete(urlEqualTo("/conversations/5"))
          .willReturn(aResponse().withStatus(200)
              .withBody("{\"conversation\":{\"id\":5,\"deleted\":true}}")));
      try (GistClient client = client()) {
        JsonNode result = async
            ? await(client.conversations().deleteAsync(5))
            : client.conversations().delete(5);
        assertJson("{\"id\":5,\"deleted\":true}", result);
      }
      server.verify(1, deleteRequestedFor(urlEqualTo("/conversations/5")));
    }
  }

  @Test
  @Tag("RES-119")
  void messagesListsMessagesWithQueryParams() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      server.resetAll();
      server.stubFor(get(urlEqualTo("/conversations/5/messages?page=3"))
          .willReturn(aResponse().withStatus(200).withBody(
              "{\"messages\":[{\"id\":11,\"body\":\"Hi\"}],\"pages\":{}}")));
      Map<String, Object> query = TestSupport.map("page", 3);
      try (GistClient client = client()) {
        Page page = async
            ? awaitPage(client.conversations().messagesAsync(5, query))
            : client.conversations().messages(5, query);
        assertEquals(1, page.size());
        assertJson("{\"id\":11,\"body\":\"Hi\"}", page.get(0));
      }
      server.verify(1, getRequestedFor(urlEqualTo("/conversations/5/messages?page=3")));
    }
  }

  @Test
  @Tag("RES-120")
  void messagesRejectsNullIdBeforeIo() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      server.resetAll();
      try (GistClient client = client()) {
        assertInvalidId(async,
            () -> async ? (Object) client.conversations().messagesAsync(null)
                : client.conversations().messages(null),
            "id is required");
      }
      assertNoRequests();
    }
  }

  @Test
  @Tag("RES-121")
  void replyPostsMessageAndUnwrapsEnvelope() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      server.resetAll();
      server.stubFor(post(urlEqualTo("/conversations/5/messages"))
          .willReturn(aResponse().withStatus(201)
              .withBody("{\"message\":{\"id\":12,\"body\":\"Hello\"}}")));
      Map<String, Object> attrs = TestSupport.map("body", "Hello");
      try (GistClient client = client()) {
        JsonNode result = async
            ? await(client.conversations().replyAsync(5, attrs))
            : client.conversations().reply(5, attrs);
        assertJson("{\"id\":12,\"body\":\"Hello\"}", result);
      }
      server.verify(1, postRequestedFor(urlEqualTo("/conversations/5/messages"))
          .withRequestBody(equalTo("{\"body\":\"Hello\"}"))
          .withHeader("Content-Type", equalTo("application/json")));
    }
  }

  @Test
  @Tag("RES-122")
  void replyRejectsBlankIdBeforeIo() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      server.resetAll();
      try (GistClient client = client()) {
        Map<String, Object> attrs = TestSupport.map("body", "Hello");
        assertInvalidId(async,
            () -> async ? (Object) client.conversations().replyAsync("", attrs)
                : client.conversations().reply("", attrs),
            "id is required");
      }
      assertNoRequests();
    }
  }

  @Test
  @Tag("RES-123")
  void replySendsKeywordFormBody() throws Exception {
    String body = "{\"message_type\":\"note\",\"body\":\"x\"}";
    for (boolean async : new boolean[] {false, true}) {
      server.resetAll();
      server.stubFor(post(urlEqualTo("/conversations/5/messages"))
          .willReturn(aResponse().withStatus(201).withBody("{\"message\":{\"id\":12}}")));
      try (GistClient client = client()) {
        Map<String, Object> attrs = TestSupport.map("message_type", "note", "body", "x");
        JsonNode result = async
            ? await(client.conversations().replyAsync(5, attrs))
            : client.conversations().reply(5, attrs);
        assertJson("{\"id\":12}", result);
      }
      server.verify(1, postRequestedFor(urlEqualTo("/conversations/5/messages"))
          .withRequestBody(equalTo(body)));
    }
  }

  @Test
  @Tag("RES-124")
  void replySendsPositionalMapAsMessageBody() throws Exception {
    String body = "{\"message_type\":\"note\",\"body\":\"x\"}";
    for (boolean async : new boolean[] {false, true}) {
      server.resetAll();
      server.stubFor(post(urlEqualTo("/conversations/5/messages"))
          .willReturn(aResponse().withStatus(201).withBody("{\"message\":{\"id\":12}}")));
      try (GistClient client = client()) {
        Map<String, Object> attrs = TestSupport.map("message_type", "note", "body", "x");
        JsonNode result = async
            ? await(client.conversations().replyAsync(5, attrs))
            : client.conversations().reply(5, attrs);
        assertJson("{\"id\":12}", result);
      }
      server.verify(1, postRequestedFor(urlEqualTo("/conversations/5/messages"))
          .withRequestBody(equalTo(body)));
    }
  }

  @Test
  @Tag("RES-125")
  void replySendsStringKeyedMapAsMessageBody() throws Exception {
    String body = "{\"message_type\":\"note\",\"body\":\"x\"}";
    for (boolean async : new boolean[] {false, true}) {
      server.resetAll();
      server.stubFor(post(urlEqualTo("/conversations/5/messages"))
          .willReturn(aResponse().withStatus(201).withBody("{\"message\":{\"id\":12}}")));
      try (GistClient client = client()) {
        Map<String, Object> attrs = new LinkedHashMap<>();
        attrs.put("message_type", "note");
        attrs.put("body", "x");
        JsonNode result = async
            ? await(client.conversations().replyAsync(5, attrs))
            : client.conversations().reply(5, attrs);
        assertJson("{\"id\":12}", result);
      }
      server.verify(1, postRequestedFor(urlEqualTo("/conversations/5/messages"))
          .withRequestBody(equalTo(body)));
    }
  }

  @Test
  @Tag("RES-126")
  void assignPatchesAssignEndpoint() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      server.resetAll();
      server.stubFor(patch(urlEqualTo("/conversations/5/assign"))
          .willReturn(aResponse().withStatus(200)
              .withBody("{\"conversation\":{\"id\":5,\"assignee_id\":9}}")));
      Map<String, Object> attrs = TestSupport.map("teammate_id", 9);
      try (GistClient client = client()) {
        JsonNode result = async
            ? await(client.conversations().assignAsync(5, attrs))
            : client.conversations().assign(5, attrs);
        assertJson("{\"id\":5,\"assignee_id\":9}", result);
      }
      server.verify(1, patchRequestedFor(urlEqualTo("/conversations/5/assign"))
          .withRequestBody(equalTo("{\"teammate_id\":9}"))
          .withHeader("Content-Type", equalTo("application/json")));
    }
  }

  @Test
  @Tag("RES-127")
  void assignMergesPositionalMapAttributes() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      server.resetAll();
      server.stubFor(patch(urlEqualTo("/conversations/5/assign"))
          .willReturn(aResponse().withStatus(200)
              .withBody("{\"conversation\":{\"id\":5,\"assignee_id\":3}}")));
      Map<String, Object> attrs = TestSupport.map("teammate_id", 9, "assignee_id", 3);
      try (GistClient client = client()) {
        JsonNode result = async
            ? await(client.conversations().assignAsync(5, attrs))
            : client.conversations().assign(5, attrs);
        assertJson("{\"id\":5,\"assignee_id\":3}", result);
      }
      server.verify(1, patchRequestedFor(urlEqualTo("/conversations/5/assign"))
          .withRequestBody(equalTo("{\"teammate_id\":9,\"assignee_id\":3}")));
    }
  }

  @Test
  @Tag("RES-128")
  void unassignForcesNullAssigneeIdWithoutMutatingInput() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      server.resetAll();
      server.stubFor(patch(urlEqualTo("/conversations/5/assign"))
          .willReturn(aResponse().withStatus(200)
              .withBody("{\"conversation\":{\"id\":5,\"assignee_id\":null}}")));
      Map<String, Object> attrs = TestSupport.map("teammate_id", 9, "assignee_id", 3);
      try (GistClient client = client()) {
        JsonNode result = async
            ? await(client.conversations().unassignAsync(5, attrs))
            : client.conversations().unassign(5, attrs);
        assertJson("{\"id\":5,\"assignee_id\":null}", result);
      }
      assertEquals(TestSupport.map("teammate_id", 9, "assignee_id", 3), attrs);
      server.verify(1, patchRequestedFor(urlEqualTo("/conversations/5/assign"))
          .withRequestBody(equalTo("{\"teammate_id\":9,\"assignee_id\":null}"))
          .withHeader("Content-Type", equalTo("application/json")));
    }
  }

  @Test
  @Tag("RES-129")
  void prioritizePatchesPriorityEndpoint() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      server.resetAll();
      server.stubFor(patch(urlEqualTo("/conversations/5/priority"))
          .willReturn(aResponse().withStatus(200)
              .withBody("{\"conversation\":{\"id\":5,\"priority\":\"high\"}}")));
      Map<String, Object> attrs = TestSupport.map("priority", "high");
      try (GistClient client = client()) {
        JsonNode result = async
            ? await(client.conversations().prioritizeAsync(5, attrs))
            : client.conversations().prioritize(5, attrs);
        assertJson("{\"id\":5,\"priority\":\"high\"}", result);
      }
      server.verify(1, patchRequestedFor(urlEqualTo("/conversations/5/priority"))
          .withRequestBody(equalTo("{\"priority\":\"high\"}")));
    }
  }

  @Test
  @Tag("RES-130")
  void countsUnwrapsConversationCount() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      server.resetAll();
      server.stubFor(get(urlEqualTo("/conversations/count"))
          .willReturn(aResponse().withStatus(200)
              .withBody("{\"conversation_count\":{\"open\":4,\"closed\":2}}")));
      try (GistClient client = client()) {
        JsonNode result = async
            ? await(client.conversations().countsAsync())
            : client.conversations().counts();
        assertJson("{\"open\":4,\"closed\":2}", result);
      }
      server.verify(1, getRequestedFor(urlEqualTo("/conversations/count")));
    }
  }

  @Test
  @Tag("RES-131")
  void teamCountsUnwrapsConversationCount() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      server.resetAll();
      server.stubFor(get(urlEqualTo("/conversations/count/teams"))
          .willReturn(aResponse().withStatus(200)
              .withBody("{\"conversation_count\":{\"Support\":3}}")));
      try (GistClient client = client()) {
        JsonNode result = async
            ? await(client.conversations().teamCountsAsync())
            : client.conversations().teamCounts();
        assertJson("{\"Support\":3}", result);
      }
      server.verify(1, getRequestedFor(urlEqualTo("/conversations/count/teams")));
    }
  }

  @Test
  @Tag("RES-132")
  void teammateCountsUnwrapsConversationCount() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      server.resetAll();
      server.stubFor(get(urlEqualTo("/conversations/count/teammates"))
          .willReturn(aResponse().withStatus(200)
              .withBody("{\"conversation_count\":{\"Ada\":5}}")));
      try (GistClient client = client()) {
        JsonNode result = async
            ? await(client.conversations().teammateCountsAsync())
            : client.conversations().teammateCounts();
        assertJson("{\"Ada\":5}", result);
      }
      server.verify(1, getRequestedFor(urlEqualTo("/conversations/count/teammates")));
    }
  }

  @Test
  @Tag("RES-133")
  void tagPostsTagsAndUnwrapsConversation() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      server.resetAll();
      server.stubFor(post(urlEqualTo("/conversations/5/tags"))
          .willReturn(aResponse().withStatus(200).withBody(
              "{\"conversation\":{\"id\":5,\"tags\":[{\"id\":1,\"name\":\"billing\"}]}}")));
      List<String> tags = new ArrayList<>(List.of("billing"));
      Map<String, Object> attrs = TestSupport.map("tags", tags);
      try (GistClient client = client()) {
        JsonNode result = async
            ? await(client.conversations().tagAsync(5, attrs))
            : client.conversations().tag(5, attrs);
        assertJson("{\"id\":5,\"tags\":[{\"id\":1,\"name\":\"billing\"}]}", result);
      }
      assertEquals(List.of("billing"), tags);
      assertEquals(List.of("billing"), attrs.get("tags"));
      server.verify(1, postRequestedFor(urlEqualTo("/conversations/5/tags"))
          .withRequestBody(equalTo("{\"tags\":[\"billing\"]}"))
          .withHeader("Content-Type", equalTo("application/json")));
    }
  }

  @Test
  @Tag("RES-134")
  void untagDeletesTagsWithJsonBody() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      server.resetAll();
      server.stubFor(delete(urlEqualTo("/conversations/5/tags"))
          .willReturn(aResponse().withStatus(200)
              .withBody("{\"conversation\":{\"id\":5,\"tags\":[]}}")));
      Map<String, Object> attrs = TestSupport.map("message_id", 1, "tag_id", 2);
      try (GistClient client = client()) {
        JsonNode result = async
            ? await(client.conversations().untagAsync(5, attrs))
            : client.conversations().untag(5, attrs);
        assertJson("{\"id\":5,\"tags\":[]}", result);
      }
      assertEquals(TestSupport.map("message_id", 1, "tag_id", 2), attrs);
      server.verify(1, deleteRequestedFor(urlEqualTo("/conversations/5/tags"))
          .withRequestBody(equalTo("{\"message_id\":1,\"tag_id\":2}"))
          .withHeader("Content-Type", equalTo("application/json")));
    }
  }

  @Test
  @Tag("CORE-025")
  void tagRaisesGenericMessageForBareNumberErrors() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      server.resetAll();
      server.stubFor(post(urlEqualTo("/conversations/7/tags"))
          .willReturn(aResponse().withStatus(200).withBody("{\"errors\":[422]}")));
      try (GistClient client = client(2, new TestSupport.RecordingPause())) {
        Map<String, Object> attrs = TestSupport.map("tags", "a,b", "message_id", 1);
        if (!async) {
          UnprocessableEntityError error = assertThrows(
              UnprocessableEntityError.class, () -> client.conversations().tag(7, attrs));
          assertEquals("The API returned errors with HTTP 200", error.getMessage());
          assertEquals(200, error.getStatus());
        } else {
          Throwable failure = asyncFailure(client.conversations().tagAsync(7, attrs));
          UnprocessableEntityError error =
              assertInstanceOf(UnprocessableEntityError.class, failure);
          assertEquals("The API returned errors with HTTP 200", error.getMessage());
          assertEquals(200, error.getStatus());
        }
      }
      server.verify(1, postRequestedFor(urlEqualTo("/conversations/7/tags"))
          .withRequestBody(equalTo("{\"tags\":\"a,b\",\"message_id\":1}")));
    }
  }

  @Test
  @Tag("CORE-026")
  void createRaisesStructuredHttp200Errors() throws Exception {
    String body = "{\"errors\":[{\"code\":\"invalid\",\"message\":\"Name is invalid\"}]}";
    for (boolean async : new boolean[] {false, true}) {
      server.resetAll();
      server.stubFor(post(urlEqualTo("/conversations"))
          .willReturn(aResponse().withStatus(200).withBody(body)));
      try (GistClient client = client(2, new TestSupport.RecordingPause())) {
        Map<String, Object> attrs = TestSupport.map("body", "hi");
        if (!async) {
          UnprocessableEntityError error = assertThrows(
              UnprocessableEntityError.class, () -> client.conversations().create(attrs));
          assertEquals("Name is invalid", error.getMessage());
          assertEquals("invalid", error.getCode());
          assertEquals(1, error.getErrors().size());
          assertEquals("invalid", error.getErrors().get(0).get("code").asText());
          assertEquals("Name is invalid", error.getErrors().get(0).get("message").asText());
          assertEquals(body, error.getBody());
        } else {
          Throwable failure = asyncFailure(client.conversations().createAsync(attrs));
          UnprocessableEntityError error =
              assertInstanceOf(UnprocessableEntityError.class, failure);
          assertEquals("Name is invalid", error.getMessage());
          assertEquals("invalid", error.getCode());
          assertEquals(1, error.getErrors().size());
          assertEquals("invalid", error.getErrors().get(0).get("code").asText());
          assertEquals("Name is invalid", error.getErrors().get(0).get("message").asText());
        }
      }
      server.verify(1, postRequestedFor(urlEqualTo("/conversations"))
          .withRequestBody(equalTo("{\"body\":\"hi\"}")));
    }
  }

  @Test
  @Tag("CORE-034")
  void updateRaisesOnHttp200ErrorsForPatch() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      server.resetAll();
      server.stubFor(patch(urlEqualTo("/conversations/7"))
          .willReturn(aResponse().withStatus(200).withBody(FAILURE)));
      try (GistClient client = client(2, new TestSupport.RecordingPause())) {
        Map<String, Object> attrs = TestSupport.map("state", "closed");
        if (!async) {
          UnprocessableEntityError error = assertThrows(
              UnprocessableEntityError.class, () -> client.conversations().update(7, attrs));
          assertEquals(200, error.getStatus());
          assertEquals("Something went wrong. Please try again later.", error.getMessage());
          assertEquals(FAILURE, error.getBody());
        } else {
          Throwable failure = asyncFailure(client.conversations().updateAsync(7, attrs));
          UnprocessableEntityError error =
              assertInstanceOf(UnprocessableEntityError.class, failure);
          assertEquals(200, error.getStatus());
          assertEquals("Something went wrong. Please try again later.", error.getMessage());
          assertEquals(FAILURE, error.getBody());
        }
      }
      server.verify(1, patchRequestedFor(urlEqualTo("/conversations/7"))
          .withRequestBody(equalTo("{\"state\":\"closed\"}")));
    }
  }

  @Test
  void listFollowsCursorNextLinkBothModes() throws Exception {
    String nextLink = "https://api.getgist.com/conversations?starting_after=abc%2Fdef"
        + "&order_by=updated_at&page=2";
    for (boolean async : new boolean[] {false, true}) {
      try (ScriptedHttpFixture fixture = new ScriptedHttpFixture(
          ScriptedHttpFixture.respond(200,
              "{\"conversations\":[{\"id\":1}],\"pages\":{\"next\":\"" + nextLink + "\"}}"),
          ScriptedHttpFixture.respond(200,
              "{\"conversations\":[{\"id\":2}],\"pages\":{}}"))) {
        try (GistClient client = TestSupport.clientBuilder(
            fixture.baseUrl(), 0, new TestSupport.RecordingPause()).build()) {
          Page first = async
              ? awaitPage(client.conversations().listAsync())
              : client.conversations().list();
          Page second = nextPage(first, async);
          assertEquals(1, second.size());
          assertJson("{\"id\":2}", second.get(0));
        }
        List<String> requests = fixture.requests();
        assertEquals(2, requests.size());
        assertTrue(requests.get(0).startsWith("GET /conversations HTTP/1.1"));
        assertTrue(requests.get(1).startsWith(
            "GET /conversations?starting_after=abc%2Fdef&order_by=updated_at&page=2 HTTP/1.1"));
      }
    }
  }

  @Test
  void listPreservesZeroAndOmitsNullWithoutMutatingQuery() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      server.resetAll();
      String target = "/conversations?page=0&status=open&starting_after=abc";
      server.stubFor(get(urlEqualTo(target))
          .willReturn(aResponse().withStatus(200)
              .withBody("{\"conversations\":[{\"id\":1}],\"pages\":{}}")));
      Map<String, Object> query = TestSupport.map(
          "page", 0, "status", "open", "skip", null, "starting_after", "abc");
      try (GistClient client = client()) {
        Page page = async
            ? awaitPage(client.conversations().listAsync(query))
            : client.conversations().list(query);
        assertEquals(1, page.size());
      }
      assertEquals(4, query.size());
      assertTrue(query.containsKey("skip"));
      assertEquals(null, query.get("skip"));
      server.verify(1, getRequestedFor(urlEqualTo(target)));
    }
  }

  @Test
  void messagesPreservesFalseQueryValueWithoutMutatingQuery() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      server.resetAll();
      String target = "/conversations/5/messages?with_notes=false&page=0";
      server.stubFor(get(urlEqualTo(target))
          .willReturn(aResponse().withStatus(200)
              .withBody("{\"messages\":[],\"pages\":{}}")));
      Map<String, Object> query = TestSupport.map("with_notes", false, "page", 0, "unused", null);
      try (GistClient client = client()) {
        Page page = async
            ? awaitPage(client.conversations().messagesAsync(5, query))
            : client.conversations().messages(5, query);
        assertEquals(0, page.size());
      }
      assertEquals(3, query.size());
      assertEquals(false, query.get("with_notes"));
      server.verify(1, getRequestedFor(urlEqualTo(target)));
    }
  }

  @Test
  void literalNestedAttributesArePreservedAndCallerMapsAreNotMutated() throws Exception {
    String attrsBody =
        "{\"from\":{\"email\":\"a@example.com\"},\"body\":\"hi\",\"custom_properties\":{\"tier\":\"pro\"}}";
    String updateBody = "{\"custom_properties\":{\"tier\":\"gold\"}}";
    for (boolean async : new boolean[] {false, true}) {
      server.resetAll();
      server.stubFor(post(urlEqualTo("/conversations"))
          .willReturn(aResponse().withStatus(201).withBody("{\"conversation\":{\"id\":1}}")));
      server.stubFor(patch(urlEqualTo("/conversations/1"))
          .willReturn(aResponse().withStatus(200).withBody("{\"conversation\":{\"id\":1}}")));
      Map<String, Object> sender = TestSupport.map("email", "a@example.com");
      Map<String, Object> props = TestSupport.map("tier", "pro");
      Map<String, Object> attrs = TestSupport.map("from", sender, "body", "hi", "custom_properties", props);
      Map<String, Object> updateProps = TestSupport.map("tier", "gold");
      Map<String, Object> update = TestSupport.map("custom_properties", updateProps);
      try (GistClient client = client()) {
        JsonNode created = async
            ? await(client.conversations().createAsync(attrs))
            : client.conversations().create(attrs);
        JsonNode updated = async
            ? await(client.conversations().updateAsync(1, update))
            : client.conversations().update(1, update);
        assertJson("{\"id\":1}", created);
        assertJson("{\"id\":1}", updated);
      }
      assertEquals(TestSupport.map("email", "a@example.com"), sender);
      assertEquals(TestSupport.map("tier", "pro"), props);
      assertEquals(3, attrs.size());
      assertEquals(TestSupport.map("tier", "gold"), updateProps);
      server.verify(1, postRequestedFor(urlEqualTo("/conversations"))
          .withRequestBody(equalTo(attrsBody)));
      server.verify(1, patchRequestedFor(urlEqualTo("/conversations/1"))
          .withRequestBody(equalTo(updateBody)));
    }
  }

  @Test
  void everyIdOperationRejectsInvalidIdsBeforeIoInBothModes() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      server.resetAll();
      try (GistClient client = client()) {
        for (String bad : new String[] {null, "", "  ", ".", "..", "\uD800", "a\uDC00"}) {
          String message = bad == null || bad.isBlank() ? "id is required" : "id is invalid";
          Map<String, Object> attrs = TestSupport.map("x", 1);
          assertInvalidId(async,
              () -> async ? (Object) client.conversations().findAsync(bad)
                  : client.conversations().find(bad),
              message);
          assertInvalidId(async,
              () -> async ? (Object) client.conversations().updateAsync(bad, attrs)
                  : client.conversations().update(bad, attrs),
              message);
          assertInvalidId(async,
              () -> async ? (Object) client.conversations().deleteAsync(bad)
                  : client.conversations().delete(bad),
              message);
          assertInvalidId(async,
              () -> async ? (Object) client.conversations().messagesAsync(bad)
                  : client.conversations().messages(bad),
              message);
          assertInvalidId(async,
              () -> async ? (Object) client.conversations().replyAsync(bad, attrs)
                  : client.conversations().reply(bad, attrs),
              message);
          assertInvalidId(async,
              () -> async ? (Object) client.conversations().assignAsync(bad, attrs)
                  : client.conversations().assign(bad, attrs),
              message);
          assertInvalidId(async,
              () -> async ? (Object) client.conversations().unassignAsync(bad, attrs)
                  : client.conversations().unassign(bad, attrs),
              message);
          assertInvalidId(async,
              () -> async ? (Object) client.conversations().prioritizeAsync(bad, attrs)
                  : client.conversations().prioritize(bad, attrs),
              message);
          assertInvalidId(async,
              () -> async ? (Object) client.conversations().tagAsync(bad, attrs)
                  : client.conversations().tag(bad, attrs),
              message);
          assertInvalidId(async,
              () -> async ? (Object) client.conversations().untagAsync(bad, attrs)
                  : client.conversations().untag(bad, attrs),
              message);
        }
      }
      assertNoRequests();
    }
  }

  @Test
  void listAndMessagesCheckRecordsMarkersOnHttp200Errors() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      server.resetAll();
      server.stubFor(get(urlEqualTo("/conversations"))
          .willReturn(aResponse().withStatus(200).withBody(FAILURE)));
      server.stubFor(get(urlEqualTo("/conversations/5/messages"))
          .willReturn(aResponse().withStatus(200).withBody(FAILURE)));
      try (GistClient client = client(2, new TestSupport.RecordingPause())) {
        if (!async) {
          assertThrows(UnprocessableEntityError.class, () -> client.conversations().list());
          assertThrows(UnprocessableEntityError.class, () -> client.conversations().messages(5));
        } else {
          assertInstanceOf(UnprocessableEntityError.class,
              asyncFailure(client.conversations().listAsync()));
          assertInstanceOf(UnprocessableEntityError.class,
              asyncFailure(client.conversations().messagesAsync(5)));
        }
        assertFalse(Thread.currentThread().isInterrupted());
      }
      server.verify(1, getRequestedFor(urlEqualTo("/conversations")));
      server.verify(1, getRequestedFor(urlEqualTo("/conversations/5/messages")));
    }
  }

  @Test
  @Tag("RES-343")
  void convertToTicketPostsConversionAttributesAndUnwraps201TicketEnvelope() throws Exception {
    String ticket = "{\"id\":7,\"number\":42,\"kind\":\"customer\",\"title\":\"Charged twice\","
        + "\"conversation_id\":42,\"team_assigned_id\":null,\"teammate_assigned_id\":null,"
        + "\"future_field\":\"preserved\"}";
    String payload = "{\"ticket_type_id\":9,\"title\":\"Charged twice\","
        + "\"skip_notifications\":false,\"teammate_id\":5}";
    server.stubFor(post(urlEqualTo("/conversations/42/convert"))
        .withRequestBody(equalTo(payload))
        .willReturn(aResponse().withStatus(201).withBody("{\"ticket\":" + ticket + "}")));
    Map<String, Object> attrs = TestSupport.map(
        "ticket_type_id", 9, "title", "Charged twice",
        "skip_notifications", false, "teammate_id", 5);
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        JsonNode result = async
            ? await(client.conversations().convertToTicketAsync(42, attrs))
            : client.conversations().convertToTicket(42, attrs);
        assertJson(ticket, result);
      }
    }
    assertEquals(4, attrs.size());
    assertTrue(attrs.containsKey("skip_notifications"));
    assertEquals(false, attrs.get("skip_notifications"));
    server.verify(2, postRequestedFor(urlEqualTo("/conversations/42/convert"))
        .withRequestBody(equalTo(payload))
        .withHeader("Authorization", equalTo("Bearer tok"))
        .withHeader("Content-Type", equalTo("application/json")));
  }

  @Test
  @Tag("RES-344")
  void convertToTicketKeepsExistingTicketInDuplicate409ErrorBody() throws Exception {
    String ticket = "{\"id\":7,\"number\":42,\"kind\":\"customer\",\"title\":\"Charged twice\","
        + "\"conversation_id\":42,\"team_assigned_id\":null,\"teammate_assigned_id\":null}";
    String payload = "{\"ticket_type_id\":9}";
    String conflictBody = "{\"ticket\":" + ticket + "}";
    Map<String, Object> attrs = TestSupport.map("ticket_type_id", 9);
    for (boolean async : new boolean[] {false, true}) {
      server.resetAll();
      String scenario = "duplicate-conversion-" + (async ? "async" : "sync");
      server.stubFor(post(urlEqualTo("/conversations/42/convert"))
          .inScenario(scenario)
          .whenScenarioStateIs(STARTED)
          .withRequestBody(equalTo(payload))
          .willSetStateTo("duplicate")
          .willReturn(aResponse().withStatus(201)
              .withBody("{\"ticket\":" + ticket + "}")));
      server.stubFor(post(urlEqualTo("/conversations/42/convert"))
          .inScenario(scenario)
          .whenScenarioStateIs("duplicate")
          .withRequestBody(equalTo(payload))
          .willReturn(aResponse().withStatus(409).withBody(conflictBody)));
      try (GistClient client = client()) {
        JsonNode first = async
            ? await(client.conversations().convertToTicketAsync(42, attrs))
            : client.conversations().convertToTicket(42, attrs);
        assertJson(ticket, first);
        Throwable failure = callFailure(
            async,
            () -> client.conversations().convertToTicket(42, attrs),
            () -> client.conversations().convertToTicketAsync(42, attrs));
        assertEquals(ApiError.class, failure.getClass());
        ApiError error = assertInstanceOf(ApiError.class, failure);
        assertEquals(Integer.valueOf(409), error.getStatus());
        assertEquals("HTTP 409", error.getMessage());
        assertEquals(conflictBody, error.getBody());
        assertJson(conflictBody, Json.parse(error.getBody()));
        assertTrue(error.getErrors().isEmpty());
      }
      server.verify(2, postRequestedFor(urlEqualTo("/conversations/42/convert"))
          .withRequestBody(equalTo(payload))
          .withHeader("Authorization", equalTo("Bearer tok"))
          .withHeader("Content-Type", equalTo("application/json")));
    }
  }

  @Test
  void convertToTicketRejectsInvalidConversationIdsBeforeIo() throws Exception {
    Map<String, Object> attrs = TestSupport.map("ticket_type_id", 9);
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        for (Object invalid : new Object[] {null, "", " "}) {
          assertInvalidId(async,
              () -> async ? (Object) client.conversations().convertToTicketAsync(invalid, attrs)
                  : client.conversations().convertToTicket(invalid, attrs),
              "conversation_id is required");
        }
        for (String invalid : new String[] {".", ".."}) {
          assertInvalidId(async,
              () -> async ? (Object) client.conversations().convertToTicketAsync(invalid, attrs)
                  : client.conversations().convertToTicket(invalid, attrs),
              "conversation_id is invalid");
        }
      }
    }
    assertNoRequests();
  }

  @Test
  void convertToTicketEncodesConversationIdPathSegment() throws Exception {
    String ticket = "{\"id\":7,\"conversation_id\":\"a/b.c\"}";
    server.stubFor(post(urlEqualTo("/conversations/a%2Fb%2Ec/convert"))
        .withRequestBody(equalTo("{\"ticket_type_id\":9}"))
        .willReturn(aResponse().withStatus(201).withBody("{\"ticket\":" + ticket + "}")));
    Map<String, Object> attrs = TestSupport.map("ticket_type_id", 9);
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        JsonNode result = async
            ? await(client.conversations().convertToTicketAsync("a/b.c", attrs))
            : client.conversations().convertToTicket("a/b.c", attrs);
        assertJson(ticket, result);
      }
    }
    server.verify(2, postRequestedFor(urlEqualTo("/conversations/a%2Fb%2Ec/convert"))
        .withRequestBody(equalTo("{\"ticket_type_id\":9}"))
        .withHeader("Content-Type", equalTo("application/json")));
  }

  @Test
  void convertToTicketMapsValidationScopeDenialAndNoRetry() throws Exception {
    String validationBody = "{\"errors\":[{\"code\":\"not_valid\",\"field\":\"contact\","
        + "\"value\":null,\"message\":\"Contact is not accepted on conversion.\"}]}";
    String forbiddenBody = "{\"errors\":[{\"code\":\"action_forbidden\","
        + "\"message\":\"Forbidden\"}]}";
    String unavailableBody = "{\"status\":\"error\",\"errors\":\"Unavailable\"}";
    String validationPayload = "{\"ticket_type_id\":9,\"contact\":{\"id\":42}}";
    String deniedPayload = "{\"ticket_type_id\":9,\"title\":\"Denied\"}";
    String unavailablePayload = "{\"ticket_type_id\":9,\"title\":\"Unavailable\"}";
    String path = "/conversations/42/convert";
    server.stubFor(post(urlEqualTo(path))
        .withRequestBody(equalTo(validationPayload))
        .willReturn(aResponse().withStatus(422).withBody(validationBody)));
    server.stubFor(post(urlEqualTo(path))
        .withRequestBody(equalTo(deniedPayload))
        .withHeader("Authorization", equalTo("Bearer sk-gist-read-only"))
        .willReturn(aResponse().withStatus(403).withBody(forbiddenBody)));
    server.stubFor(post(urlEqualTo(path))
        .withRequestBody(equalTo(unavailablePayload))
        .willReturn(aResponse().withStatus(503).withBody(unavailableBody)));
    for (boolean async : new boolean[] {false, true}) {
      TestSupport.RecordingPause pause = new TestSupport.RecordingPause();
      try (GistClient client = clientWithToken("sk-gist-read-only", 2, pause)) {
        Throwable validation = callFailure(
            async,
            () -> client.conversations().convertToTicket(
                42, TestSupport.map("ticket_type_id", 9,
                    "contact", TestSupport.map("id", 42))),
            () -> client.conversations().convertToTicketAsync(
                42, TestSupport.map("ticket_type_id", 9,
                    "contact", TestSupport.map("id", 42))));
        UnprocessableEntityError validationError =
            assertInstanceOf(UnprocessableEntityError.class, validation);
        assertEquals(Integer.valueOf(422), validationError.getStatus());
        assertEquals("not_valid", validationError.getCode());
        assertEquals(
            "Contact is not accepted on conversion.", validationError.getMessage());
        assertEquals(1, validationError.getErrors().size());
        assertEquals(
            "contact", validationError.getErrors().get(0).get("field").asText());
        assertEquals(validationBody, validationError.getBody());

        Throwable denied = callFailure(
            async,
            () -> client.conversations().convertToTicket(
                42, TestSupport.map("ticket_type_id", 9, "title", "Denied")),
            () -> client.conversations().convertToTicketAsync(
                42, TestSupport.map("ticket_type_id", 9, "title", "Denied")));
        PermissionError deniedError = assertInstanceOf(PermissionError.class, denied);
        assertEquals(Integer.valueOf(403), deniedError.getStatus());
        assertEquals("action_forbidden", deniedError.getCode());
        assertEquals("Forbidden", deniedError.getMessage());

        Throwable unavailable = callFailure(
            async,
            () -> client.conversations().convertToTicket(
                42, TestSupport.map("ticket_type_id", 9, "title", "Unavailable")),
            () -> client.conversations().convertToTicketAsync(
                42, TestSupport.map("ticket_type_id", 9, "title", "Unavailable")));
        ServerError unavailableError = assertInstanceOf(ServerError.class, unavailable);
        assertEquals(Integer.valueOf(503), unavailableError.getStatus());
        assertEquals("Unavailable", unavailableError.getMessage());
        assertTrue(pause.delays.isEmpty());
      }
    }
    server.verify(2, postRequestedFor(urlEqualTo(path))
        .withRequestBody(equalTo(validationPayload)));
    server.verify(2, postRequestedFor(urlEqualTo(path))
        .withRequestBody(equalTo(deniedPayload))
        .withHeader("Authorization", equalTo("Bearer sk-gist-read-only")));
    server.verify(2, postRequestedFor(urlEqualTo(path))
        .withRequestBody(equalTo(unavailablePayload)));
  }

  @Test
  void lostConvertToTicketResponseMakesOneAttemptWithRetriesEnabled() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      TestSupport.RecordingPause pause = new TestSupport.RecordingPause();
      try (LocalHttpFixture fixture = LocalHttpFixture.closeWithoutResponse()) {
        try (GistClient client =
            TestSupport.clientBuilder(fixture.baseUrl(), 2, pause).build()) {
          Map<String, Object> attrs = TestSupport.map("ticket_type_id", 9);
          Throwable failure = callFailure(
              async,
              () -> client.conversations().convertToTicket(42, attrs),
              () -> client.conversations().convertToTicketAsync(42, attrs));
          ConnectionError error = assertInstanceOf(ConnectionError.class, failure);
          assertNotNull(error.getCause());
          assertEquals(1, fixture.connectionCount());
          assertEquals(1, fixture.requests().size());
          assertTrue(fixture.requests().get(0).startsWith(
              "POST /conversations/42/convert "));
          assertTrue(pause.delays.isEmpty());
        }
      }
    }
  }
}
