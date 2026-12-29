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
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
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

/** tickets.search public POST paging seam: body, query, markers, cursor links, retries and errors. */
@ExtendWith(ExecutedCaseTracker.class)
class TicketsSearchTest {
  private static final String TICKET = "{\"id\":7,\"number\":42,\"kind\":\"internal\","
      + "\"title\":\"Refund escalation\",\"description\":null,"
      + "\"ticket_type\":{\"id\":9,\"name\":\"Refund request\",\"icon\":\"refund\"},"
      + "\"ticket_state\":{\"id\":3,\"category\":\"submitted\",\"team_label\":\"New\","
      + "\"customer_label\":\"Received\"},\"fields\":[],\"contact\":null,"
      + "\"company_id\":null,\"team_assigned_id\":null,\"teammate_assigned_id\":null,"
      + "\"open\":true,\"state\":\"open\",\"snoozed_until\":null,"
      + "\"conversation_id\":null,\"linked_conversation_id\":42,\"shared\":false,"
      + "\"created_by\":{\"id\":5,\"name\":\"Ada\"},\"created_at\":1735000000,"
      + "\"updated_at\":1735000100,\"state_changed_at\":1735000000,"
      + "\"first_resolved_at\":null,\"last_resolved_at\":null,"
      + "\"url\":\"https://api.getgist.com/tickets/7\",\"future_field\":\"preserved\"}";
  private static final String OTHER_TICKET = TICKET
      .replace("{\"id\":7,\"number\":42", "{\"id\":8,\"number\":43")
      .replace("Refund escalation", "Billing");
  private static final String READ_ONLY = "sk-gist-read-only";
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

  private static Page awaitPage(CompletableFuture<Page> future) throws Exception {
    return future.get(5, TimeUnit.SECONDS);
  }

  private static Page search(
      GistClient client, Object filter, Map<String, ?> params, boolean async) throws Exception {
    if (!async) {
      return params == null
          ? client.tickets().search(filter)
          : client.tickets().search(filter, params);
    }
    CompletableFuture<Page> future = params == null
        ? client.tickets().searchAsync(filter)
        : client.tickets().searchAsync(filter, params);
    return awaitPage(future);
  }

  private static Page nextPage(Page page, boolean async) throws Exception {
    return async ? page.nextPageAsync().get(5, TimeUnit.SECONDS) : page.nextPage();
  }

  private static Throwable callFailure(
      boolean async, Executable syncCall, Supplier<? extends CompletableFuture<?>> asyncCall)
      throws Exception {
    if (!async) {
      return assertThrows(Error.class, syncCall);
    }
    try {
      asyncCall.get().get(5, TimeUnit.SECONDS);
      throw new AssertionError("Expected async failure");
    } catch (ExecutionException e) {
      return e.getCause();
    }
  }

  private static void assertTicket(JsonNode ticket, int id, int number, String title) {
    assertTrue(ticket.isObject());
    assertEquals(id, ticket.get("id").asInt());
    assertEquals(number, ticket.get("number").asInt());
    assertEquals("internal", ticket.get("kind").asText());
    assertEquals(title, ticket.get("title").asText());
    assertTrue(ticket.get("description").isNull());
    assertEquals(9, ticket.get("ticket_type").get("id").asInt());
    assertEquals("Refund request", ticket.get("ticket_type").get("name").asText());
    assertEquals("refund", ticket.get("ticket_type").get("icon").asText());
    assertEquals(3, ticket.get("ticket_state").get("id").asInt());
    assertEquals("submitted", ticket.get("ticket_state").get("category").asText());
    assertEquals("New", ticket.get("ticket_state").get("team_label").asText());
    assertEquals("Received", ticket.get("ticket_state").get("customer_label").asText());
    assertTrue(ticket.get("contact").isNull());
    assertTrue(ticket.get("open").asBoolean());
    assertEquals("open", ticket.get("state").asText());
    assertEquals(42, ticket.get("linked_conversation_id").asInt());
    assertFalse(ticket.get("shared").asBoolean());
    assertEquals(5, ticket.get("created_by").get("id").asInt());
    assertEquals(1735000100, ticket.get("updated_at").asLong());
    assertEquals("preserved", ticket.get("future_field").asText());
  }

  private static List<Map<String, Object>> nestedFilter() {
    List<Map<String, Object>> filter = new ArrayList<>();
    filter.add(TestSupport.map("criteria", List.of(
        TestSupport.map("key", "kind", "operator", "=", "value", "internal"),
        TestSupport.map("key", "title", "operator", "~", "value", "refund"))));
    filter.add(TestSupport.map("criteria", List.of(
        TestSupport.map(
            "key", "ticket_state_id", "operator", "IN", "value", List.of(3, 5)))));
    return filter;
  }

  private static final String NESTED_FILTER_JSON =
      "{\"filter_query\":[{\"criteria\":[{\"key\":\"kind\",\"operator\":\"=\","
          + "\"value\":\"internal\"},{\"key\":\"title\",\"operator\":\"~\","
          + "\"value\":\"refund\"}]},{\"criteria\":[{\"key\":\"ticket_state_id\","
          + "\"operator\":\"IN\",\"value\":[3,5]}]}]}";

  private static final String CURSOR_FILTER_JSON =
      "{\"filter_query\":[{\"criteria\":[{\"key\":\"title\",\"operator\":\"~\","
          + "\"value\":\"refund\"}]},{\"criteria\":[{\"key\":\"ticket_state_id\","
          + "\"operator\":\"IN\",\"value\":[3,5]}]}]}";

  @Test
  @Tag("RES-339")
  void searchPostsNestedFilterQueryWithTimeFiltersAndReturnsTicketsList() throws Exception {
    String path = "/tickets/search?page=2&per_page=10&order_by=created_at&order=asc"
        + "&created_since=1735000000&updated_since=1735000100";
    String url = "https://api.getgist.com" + path;
    server.stubFor(post(urlEqualTo(path))
        .withRequestBody(equalTo(NESTED_FILTER_JSON))
        .willReturn(aResponse().withStatus(200).withBody(
            "{\"tickets\":[" + TICKET + "],\"pages\":{\"first\":\"" + url
                + "\",\"last\":\"" + url + "\"}}")));
    Map<String, Object> params = TestSupport.map(
        "page", 2, "per_page", 10, "order_by", "created_at", "order", "asc",
        "created_since", 1735000000L, "updated_since", 1735000100L);
    try (GistClient client = client(READ_ONLY, 0, new TestSupport.RecordingPause())) {
      for (boolean async : new boolean[] {false, true}) {
        Page page = search(client, nestedFilter(), params, async);
        assertEquals(1, page.size());
        assertFalse(page.isEmpty());
        assertTicket(page.get(0), 7, 42, "Refund escalation");
        assertEquals(url, page.pages().get("first").asText());
        assertEquals(url, page.pages().get("last").asText());
        assertFalse(page.hasNextPage());
        assertNull(nextPage(page, async));
      }
    }
    List<LoggedRequest> requests = server.findAll(postRequestedFor(urlEqualTo(path)));
    assertEquals(2, requests.size());
    for (LoggedRequest request : requests) {
      assertEquals("Bearer " + READ_ONLY, request.getHeader("Authorization"));
      assertEquals("application/json", request.getHeader("Content-Type"));
      assertEquals("application/json", request.getHeader("Accept"));
      assertEquals(NESTED_FILTER_JSON, request.getBodyAsString());
    }
    server.verify(0, getRequestedFor(urlMatching(".*")));
  }

  @Test
  @Tag("RES-340")
  void searchRepostsSameOriginalBodyAcrossCursorPagesAndStopsAtEmptyTicketsObject()
      throws Exception {
    String cursor = "WyJ1cGRhdGVkX2F0IiwiYXNjIiwxNzM1MDAwMDAwMDAwMDAwLDdd.1735000001000000";
    String nextCursor =
        "WyJ1cGRhdGVkX2F0IiwiYXNjIiwxNzM1MDAwMDAwMDAwMDAwLDhd.1735000001000000";
    String basePath = "/tickets/search?order_by=updated_at&order=asc&per_page=2"
        + "&created_since=1735000000&updated_since=1735000100";
    String nextPath = basePath + "&starting_after=" + cursor;
    String lastPath = basePath + "&starting_after=" + nextCursor;
    String nextUrl = "https://api.getgist.com" + nextPath;
    String lastUrl = "https://api.getgist.com" + lastPath;
    server.stubFor(post(urlEqualTo("/tickets/search"))
        .withRequestBody(equalTo("{\"filter_query\":[]}"))
        .willReturn(aResponse().withStatus(200).withBody("{\"tickets\":{}}")));
    server.stubFor(post(urlEqualTo(basePath))
        .withRequestBody(equalTo(CURSOR_FILTER_JSON))
        .willReturn(aResponse().withStatus(200).withBody(
            "{\"tickets\":[" + TICKET + "],\"pages\":{\"next\":\"" + nextUrl
                + "\",\"starting_after\":\"" + cursor + "\"}}")));
    server.stubFor(post(urlEqualTo(nextPath))
        .withRequestBody(equalTo(CURSOR_FILTER_JSON))
        .willReturn(aResponse().withStatus(200).withBody(
            "{\"tickets\":[" + OTHER_TICKET + "],\"pages\":{\"next\":\"" + lastUrl
                + "\",\"starting_after\":\"" + nextCursor + "\"}}")));
    server.stubFor(post(urlEqualTo(lastPath))
        .withRequestBody(equalTo(CURSOR_FILTER_JSON))
        .willReturn(aResponse().withStatus(200).withBody("{\"tickets\":{}}")));
    Map<String, Object> params = TestSupport.map(
        "order_by", "updated_at", "order", "asc", "per_page", 2,
        "created_since", 1735000000L, "updated_since", 1735000100L);
    try (GistClient client = client(READ_ONLY, 0, new TestSupport.RecordingPause())) {
      for (boolean async : new boolean[] {false, true}) {
        Page empty = async
            ? awaitPage(client.tickets().searchAsync())
            : client.tickets().search();
        assertTrue(empty.isEmpty());
        assertEquals(0, empty.size());
        assertTrue(empty.records().isEmpty());
        assertTrue(empty.pages().isEmpty());
        assertFalse(empty.hasNextPage());
        assertNull(nextPage(empty, async));

        Map<String, Object> titleCondition =
            TestSupport.map("key", "title", "operator", "~", "value", "refund");
        List<Object> stateValues = new ArrayList<>();
        stateValues.add(3);
        stateValues.add(5);
        Map<String, Object> stateCondition = TestSupport.map(
            "key", "ticket_state_id", "operator", "IN", "value", stateValues);
        List<Map<String, Object>> filter = new ArrayList<>();
        filter.add(TestSupport.map(
            "criteria", new ArrayList<>(List.of(titleCondition))));
        filter.add(TestSupport.map(
            "criteria", new ArrayList<>(List.of(stateCondition))));
        int baseCallsBefore = server.findAll(postRequestedFor(urlEqualTo(basePath))).size();
        int nextCallsBefore = server.findAll(postRequestedFor(urlEqualTo(nextPath))).size();
        int lastCallsBefore = server.findAll(postRequestedFor(urlEqualTo(lastPath))).size();

        Page firstPage = search(client, filter, params, async);
        assertEquals(1, firstPage.size());
        assertTicket(firstPage.get(0), 7, 42, "Refund escalation");
        assertEquals(nextUrl, firstPage.pages().get("next").asText());
        assertEquals(cursor, firstPage.pages().get("starting_after").asText());
        assertTrue(firstPage.hasNextPage());
        assertEquals(
            baseCallsBefore + 1, server.findAll(postRequestedFor(urlEqualTo(basePath))).size());
        assertEquals(
            nextCallsBefore, server.findAll(postRequestedFor(urlEqualTo(nextPath))).size());
        assertEquals(
            lastCallsBefore, server.findAll(postRequestedFor(urlEqualTo(lastPath))).size());

        titleCondition.put("value", "tampered");
        stateValues.add(99);

        Page secondPage = nextPage(firstPage, async);
        assertEquals(1, secondPage.size());
        assertTicket(secondPage.get(0), 8, 43, "Billing");
        assertEquals(lastUrl, secondPage.pages().get("next").asText());
        assertEquals(nextCursor, secondPage.pages().get("starting_after").asText());
        assertTrue(secondPage.hasNextPage());
        assertEquals(
            nextCallsBefore + 1, server.findAll(postRequestedFor(urlEqualTo(nextPath))).size());
        assertEquals(
            lastCallsBefore, server.findAll(postRequestedFor(urlEqualTo(lastPath))).size());

        Page thirdPage = nextPage(secondPage, async);
        assertTrue(thirdPage.isEmpty());
        assertEquals(0, thirdPage.size());
        assertTrue(thirdPage.records().isEmpty());
        assertTrue(thirdPage.pages().isEmpty());
        assertFalse(thirdPage.hasNextPage());
        assertNull(nextPage(thirdPage, async));
        assertEquals(
            lastCallsBefore + 1, server.findAll(postRequestedFor(urlEqualTo(lastPath))).size());
      }
    }
    server.verify(2, postRequestedFor(urlEqualTo("/tickets/search"))
        .withRequestBody(equalTo("{\"filter_query\":[]}"))
        .withHeader("Authorization", equalTo("Bearer " + READ_ONLY)));
    server.verify(2, postRequestedFor(urlEqualTo(basePath))
        .withRequestBody(equalTo(CURSOR_FILTER_JSON))
        .withHeader("Authorization", equalTo("Bearer " + READ_ONLY))
        .withHeader("Content-Type", equalTo("application/json")));
    server.verify(2, postRequestedFor(urlEqualTo(nextPath))
        .withRequestBody(equalTo(CURSOR_FILTER_JSON))
        .withHeader("Content-Type", equalTo("application/json")));
    server.verify(2, postRequestedFor(urlEqualTo(lastPath))
        .withRequestBody(equalTo(CURSOR_FILTER_JSON))
        .withHeader("Content-Type", equalTo("application/json")));
    server.verify(0, getRequestedFor(urlMatching(".*")));
  }

  @Test
  void searchStopsAutoPagingWhenNextLinkRepeats() throws Exception {
    List<Map<String, Object>> filter = List.of(TestSupport.map(
        "criteria", List.of(TestSupport.map("key", "kind", "operator", "=", "value", "internal"))));
    String payload =
        "{\"filter_query\":[{\"criteria\":[{\"key\":\"kind\",\"operator\":\"=\","
            + "\"value\":\"internal\"}]}]}";
    String firstPath = "/tickets/search?per_page=1";
    String nextPath = "/tickets/search?per_page=1&starting_after=repeat";
    String nextUrl = "https://api.getgist.com" + nextPath;
    server.stubFor(post(urlEqualTo(firstPath))
        .withRequestBody(equalTo(payload))
        .willReturn(aResponse().withStatus(200).withBody(
            "{\"tickets\":[" + TICKET + "],\"pages\":{\"next\":\"" + nextUrl + "\"}}")));
    server.stubFor(post(urlEqualTo(nextPath))
        .withRequestBody(equalTo(payload))
        .willReturn(aResponse().withStatus(200).withBody(
            "{\"tickets\":[" + OTHER_TICKET + "],\"pages\":{\"next\":\"" + nextUrl + "\"}}")));
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        Page firstPage = search(client, filter, TestSupport.map("per_page", 1), async);
        List<JsonNode> records = new ArrayList<>();
        for (JsonNode record : firstPage.autoPagingIterable()) {
          records.add(record);
        }
        assertEquals(2, records.size());
        assertEquals(7, records.get(0).get("id").asInt());
        assertEquals(8, records.get(1).get("id").asInt());
      }
    }
    server.verify(2, postRequestedFor(urlEqualTo(firstPath))
        .withRequestBody(equalTo(payload)));
    server.verify(2, postRequestedFor(urlEqualTo(nextPath))
        .withRequestBody(equalTo(payload)));
    server.verify(0, getRequestedFor(urlMatching(".*")));
  }

  @Test
  void searchDoesNotRetry503EvenWithRetriesEnabled() throws Exception {
    String path = "/tickets/search?page=1";
    server.stubFor(post(urlEqualTo(path))
        .withRequestBody(equalTo("{\"filter_query\":[]}"))
        .willReturn(aResponse().withStatus(503)
            .withBody("{\"status\":\"error\",\"errors\":\"Unavailable\"}")));
    for (boolean async : new boolean[] {false, true}) {
      TestSupport.RecordingPause pause = new TestSupport.RecordingPause();
      try (GistClient client = client(READ_ONLY, 2, pause)) {
        Throwable failure = callFailure(
            async,
            () -> client.tickets().search(List.of(), TestSupport.map("page", 1)),
            () -> client.tickets().searchAsync(List.of(), TestSupport.map("page", 1)));
        ServerError error = assertInstanceOf(ServerError.class, failure);
        assertEquals(Integer.valueOf(503), error.getStatus());
        assertEquals("Unavailable", error.getMessage());
        assertTrue(pause.delays.isEmpty());
      }
    }
    server.verify(2, postRequestedFor(urlEqualTo(path))
        .withRequestBody(equalTo("{\"filter_query\":[]}"))
        .withHeader("Authorization", equalTo("Bearer " + READ_ONLY)));
    server.verify(0, getRequestedFor(urlMatching(".*")));
  }

  @Test
  void lostSearchResponseMakesOneAttemptWithRetriesEnabled() throws Exception {
    List<Map<String, Object>> filter = nestedFilter();
    Map<String, Object> params = TestSupport.map("page", 1);
    for (boolean async : new boolean[] {false, true}) {
      TestSupport.RecordingPause pause = new TestSupport.RecordingPause();
      try (LocalHttpFixture fixture = LocalHttpFixture.closeWithoutResponse()) {
        try (GistClient client =
            TestSupport.clientBuilder(fixture.baseUrl(), 2, pause).build()) {
          Throwable failure = callFailure(
              async,
              () -> client.tickets().search(filter, params),
              () -> client.tickets().searchAsync(filter, params));
          ConnectionError error = assertInstanceOf(ConnectionError.class, failure);
          assertNotNull(error.getCause());
          assertEquals(1, fixture.connectionCount(),
              "search replayed after a lost response");
          assertEquals(1, fixture.requests().size());
          assertTrue(
              fixture.requests().get(0).startsWith("POST /tickets/search?page=1 "),
              fixture.requests().get(0));
          assertTrue(
              fixture.requests().get(0).contains(NESTED_FILTER_JSON),
              fixture.requests().get(0));
          assertTrue(pause.delays.isEmpty());
        }
      }
    }
  }

  @Test
  void searchRaisesMappedErrorsForInvalidInputCredentialsScopeAndUnavailableWorkspace()
      throws Exception {
    String invalidFilterPath = "/tickets/search?page=1";
    String paginationPath = "/tickets/search?page=0";
    String unauthorizedPath = "/tickets/search?order=desc";
    String forbiddenPath = "/tickets/search?order=asc";
    String missingPath = "/tickets/search?per_page=1";
    String errorsPath = "/tickets/search?per_page=2";
    server.stubFor(post(urlEqualTo(invalidFilterPath))
        .withRequestBody(equalTo("{\"filter_query\":\"bad\"}"))
        .willReturn(aResponse().withStatus(400).withBody(
            "{\"errors\":[{\"code\":\"invalid_parameters\","
                + "\"message\":\"filter_query must be an array of blocks with criteria\"}]}")));
    server.stubFor(post(urlEqualTo(paginationPath))
        .withRequestBody(equalTo("{\"filter_query\":[]}"))
        .willReturn(aResponse().withStatus(400).withBody(
            "{\"errors\":[{\"code\":\"invalid_parameters\","
                + "\"message\":\"Invalid ticket pagination\"}]}")));
    server.stubFor(post(urlEqualTo(unauthorizedPath))
        .withRequestBody(equalTo("{\"filter_query\":[]}"))
        .willReturn(aResponse().withStatus(401).withBody(
            "{\"errors\":[{\"code\":\"authentication_failed\","
                + "\"message\":\"Access token is missing in the request\"}]}")));
    server.stubFor(post(urlEqualTo(forbiddenPath))
        .withRequestBody(equalTo("{\"filter_query\":[]}"))
        .willReturn(aResponse().withStatus(403).withBody(
            "{\"errors\":[{\"code\":\"action_forbidden\",\"message\":\"Forbidden\"}]}")));
    server.stubFor(post(urlEqualTo(missingPath))
        .withRequestBody(equalTo("{\"filter_query\":[]}"))
        .willReturn(aResponse().withStatus(404).withBody(
            "{\"errors\":[{\"code\":\"not_found\",\"field\":\"id\",\"value\":null,"
                + "\"message\":\"Couldn't find Ticket\"}]}")));
    server.stubFor(post(urlEqualTo(errorsPath))
        .withRequestBody(equalTo("{\"filter_query\":[]}"))
        .willReturn(aResponse().withStatus(200).withBody(
            "{\"errors\":[\"Something went wrong. Please try again later.\"]}")));
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        Throwable invalidFilter = callFailure(
            async,
            () -> client.tickets().search("bad", TestSupport.map("page", 1)),
            () -> client.tickets().searchAsync("bad", TestSupport.map("page", 1)));
        BadRequestError invalidFilterError =
            assertInstanceOf(BadRequestError.class, invalidFilter);
        assertEquals(Integer.valueOf(400), invalidFilterError.getStatus());
        assertEquals("invalid_parameters", invalidFilterError.getCode());
        assertEquals(
            "filter_query must be an array of blocks with criteria",
            invalidFilterError.getMessage());

        Throwable pagination = callFailure(
            async,
            () -> client.tickets().search(List.of(), TestSupport.map("page", 0)),
            () -> client.tickets().searchAsync(List.of(), TestSupport.map("page", 0)));
        BadRequestError paginationError = assertInstanceOf(BadRequestError.class, pagination);
        assertEquals(Integer.valueOf(400), paginationError.getStatus());
        assertEquals("invalid_parameters", paginationError.getCode());
        assertEquals("Invalid ticket pagination", paginationError.getMessage());

        Throwable unauthorized = callFailure(
            async,
            () -> client.tickets().search(List.of(), TestSupport.map("order", "desc")),
            () -> client.tickets().searchAsync(List.of(), TestSupport.map("order", "desc")));
        AuthenticationError unauthorizedError =
            assertInstanceOf(AuthenticationError.class, unauthorized);
        assertEquals(Integer.valueOf(401), unauthorizedError.getStatus());
        assertEquals("authentication_failed", unauthorizedError.getCode());
        assertEquals(
            "Access token is missing in the request", unauthorizedError.getMessage());

        Throwable forbidden = callFailure(
            async,
            () -> client.tickets().search(List.of(), TestSupport.map("order", "asc")),
            () -> client.tickets().searchAsync(List.of(), TestSupport.map("order", "asc")));
        PermissionError forbiddenError = assertInstanceOf(PermissionError.class, forbidden);
        assertEquals(Integer.valueOf(403), forbiddenError.getStatus());
        assertEquals("action_forbidden", forbiddenError.getCode());
        assertEquals("Forbidden", forbiddenError.getMessage());

        Throwable missing = callFailure(
            async,
            () -> client.tickets().search(List.of(), TestSupport.map("per_page", 1)),
            () -> client.tickets().searchAsync(List.of(), TestSupport.map("per_page", 1)));
        NotFoundError missingError = assertInstanceOf(NotFoundError.class, missing);
        assertEquals(Integer.valueOf(404), missingError.getStatus());
        assertEquals("not_found", missingError.getCode());
        assertEquals("Couldn't find Ticket", missingError.getMessage());

        Throwable errors = callFailure(
            async,
            () -> client.tickets().search(List.of(), TestSupport.map("per_page", 2)),
            () -> client.tickets().searchAsync(List.of(), TestSupport.map("per_page", 2)));
        UnprocessableEntityError errorsError =
            assertInstanceOf(UnprocessableEntityError.class, errors);
        assertEquals(Integer.valueOf(200), errorsError.getStatus());
        assertEquals("Something went wrong. Please try again later.", errorsError.getMessage());
      }
    }
    server.verify(2, postRequestedFor(urlEqualTo(invalidFilterPath)));
    server.verify(2, postRequestedFor(urlEqualTo(paginationPath)));
    server.verify(2, postRequestedFor(urlEqualTo(unauthorizedPath)));
    server.verify(2, postRequestedFor(urlEqualTo(forbiddenPath)));
    server.verify(2, postRequestedFor(urlEqualTo(missingPath)));
    server.verify(2, postRequestedFor(urlEqualTo(errorsPath)));
    server.verify(0, getRequestedFor(urlMatching(".*")));
  }

  @Test
  void searchOverloadsSendEmptyFilterAndFilterOnlyBody() throws Exception {
    server.stubFor(post(urlEqualTo("/tickets/search?per_page=5"))
        .withRequestBody(equalTo("{\"filter_query\":[]}"))
        .willReturn(aResponse().withStatus(200)
            .withBody("{\"tickets\":[{\"id\":1}],\"pages\":{}}")));
    server.stubFor(post(urlEqualTo("/tickets/search"))
        .withRequestBody(equalTo(NESTED_FILTER_JSON))
        .willReturn(aResponse().withStatus(200)
            .withBody("{\"tickets\":[{\"id\":2}],\"pages\":{}}")));
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        Page paramsPage = async
            ? awaitPage(client.tickets().searchAsync(Map.of("per_page", 5)))
            : client.tickets().search(Map.of("per_page", 5));
        assertEquals(1, paramsPage.get(0).get("id").asInt());
        Page filterPage = search(client, nestedFilter(), null, async);
        assertEquals(2, filterPage.get(0).get("id").asInt());
      }
    }
    server.verify(2, postRequestedFor(urlEqualTo("/tickets/search?per_page=5"))
        .withRequestBody(equalTo("{\"filter_query\":[]}")));
    server.verify(2, postRequestedFor(urlEqualTo("/tickets/search"))
        .withRequestBody(equalTo(NESTED_FILTER_JSON)));
  }

  @Test
  void searchSerializationFailureRejectsBeforeIoForBothModes() throws Exception {
    class Unserializable {
      public String getValue() {
        throw new IllegalStateException("cannot serialize");
      }
    }
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        List<Object> filter = List.of(new Unserializable());
        if (!async) {
          IllegalArgumentException error = assertThrows(
              IllegalArgumentException.class, () -> client.tickets().search(filter));
          assertEquals("body must be JSON-serializable", error.getMessage());
        } else {
          CompletableFuture<Page> future = client.tickets().searchAsync(filter);
          ExecutionException failure = assertThrows(
              ExecutionException.class, () -> future.get(5, TimeUnit.SECONDS));
          IllegalArgumentException error =
              assertInstanceOf(IllegalArgumentException.class, failure.getCause());
          assertEquals("body must be JSON-serializable", error.getMessage());
        }
      }
    }
    server.verify(0, postRequestedFor(urlMatching(".*")));
    server.verify(0, getRequestedFor(urlMatching(".*")));
  }
}
