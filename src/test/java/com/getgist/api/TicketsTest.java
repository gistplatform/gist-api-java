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

/**
 * Tickets resource contract cases RES-335 through RES-338 and RES-341, RES-342, RES-345, RES-346,
 * sync and async.
 */
@ExtendWith(ExecutedCaseTracker.class)
class TicketsTest {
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

  private static GistClient client() {
    return TestSupport.clientBuilder(
        server.baseUrl(), 0, new TestSupport.RecordingPause()).build();
  }

  private static GistClient client(int maxRetries, TestSupport.RecordingPause pause) {
    return TestSupport.clientBuilder(server.baseUrl(), maxRetries, pause).build();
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
      IllegalArgumentException error =
          assertThrows(IllegalArgumentException.class, syncCall);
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

  private static void assertTicket(JsonNode ticket) {
    assertTrue(ticket.isObject());
    assertEquals(7, ticket.get("id").asInt());
    assertEquals(42, ticket.get("number").asInt());
    assertEquals("internal", ticket.get("kind").asText());
    assertEquals("Refund escalation", ticket.get("title").asText());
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

  @Test
  @Tag("RES-335")
  void listFiltersByKindAndReturnsTicketsList() throws Exception {
    String path = "/tickets?kind=internal&page=2&per_page=50"
        + "&order_by=updated_at&order=desc";
    String url = "https://api.getgist.com" + path;
    server.stubFor(get(urlEqualTo(path))
        .willReturn(aResponse().withStatus(200).withBody(
            "{\"tickets\":[" + TICKET + "],\"pages\":{\"first\":\"" + url
                + "\",\"last\":\"" + url + "\"}}")));
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        Map<String, Object> query = TestSupport.map(
            "kind", "internal", "page", 2, "per_page", 50,
            "order_by", "updated_at", "order", "desc");
        Page page = async
            ? awaitPage(client.tickets().listAsync(query))
            : client.tickets().list(query);
        assertEquals(1, page.size());
        assertFalse(page.isEmpty());
        assertTicket(page.get(0));
        assertEquals(url, page.pages().get("first").asText());
        assertEquals(url, page.pages().get("last").asText());
        assertFalse(page.hasNextPage());
      }
    }
    List<LoggedRequest> requests = server.findAll(getRequestedFor(urlEqualTo(path)));
    assertEquals(2, requests.size());
    for (LoggedRequest request : requests) {
      assertEquals("Bearer tok", request.getHeader("Authorization"));
      assertEquals("application/json", request.getHeader("Accept"));
      assertFalse(request.containsHeader("Content-Type"));
    }
  }

  @Test
  @Tag("RES-336")
  void listTreatsEmptyTicketsObjectAsEmptyAndPreservesAscendingCursorSuffix()
      throws Exception {
    String emptyPath = "/tickets?kind=customer";
    String cursor = "WyJ1cGRhdGVkX2F0IiwiYXNjIiwxNzM1MDAwMDAwMDAwMDAwLDdd.1735000001000000";
    String nextCursor =
        "WyJ1cGRhdGVkX2F0IiwiYXNjIiwxNzM1MDAwMDAwMDAwMDAwLDhd.1735000001000000";
    String cursorPath = "/tickets?kind=internal&order_by=updated_at&order=asc"
        + "&starting_after=" + cursor;
    String nextPath = "/tickets?kind=internal&order_by=updated_at&order=asc"
        + "&starting_after=" + nextCursor;
    String nextUrl = "https://api.getgist.com" + nextPath;
    server.stubFor(get(urlEqualTo(emptyPath))
        .willReturn(aResponse().withStatus(200).withBody("{\"tickets\":{}}")));
    server.stubFor(get(urlEqualTo(cursorPath))
        .willReturn(aResponse().withStatus(200).withBody(
            "{\"tickets\":[" + TICKET + "],\"pages\":{\"next\":\"" + nextUrl
                + "\",\"starting_after\":\"" + nextCursor + "\"}}")));
    server.stubFor(get(urlEqualTo(nextPath))
        .willReturn(aResponse().withStatus(200).withBody("{\"tickets\":{}}")));
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        Page empty = async
            ? awaitPage(client.tickets().listAsync(TestSupport.map("kind", "customer")))
            : client.tickets().list(TestSupport.map("kind", "customer"));
        assertTrue(empty.isEmpty());
        assertEquals(0, empty.size());
        assertTrue(empty.records().isEmpty());
        assertTrue(empty.pages().isEmpty());
        assertFalse(empty.hasNextPage());
        assertNull(async
            ? empty.nextPageAsync().get(5, TimeUnit.SECONDS)
            : empty.nextPage());

        Map<String, Object> cursorQuery = TestSupport.map(
            "kind", "internal", "order_by", "updated_at", "order", "asc",
            "starting_after", cursor);
        int nextRequestsBefore = server.findAll(getRequestedFor(urlEqualTo(nextPath))).size();
        Page cursorPage = async
            ? awaitPage(client.tickets().listAsync(cursorQuery))
            : client.tickets().list(cursorQuery);
        assertEquals(1, cursorPage.size());
        assertTicket(cursorPage.get(0));
        assertEquals(nextUrl, cursorPage.pages().get("next").asText());
        assertEquals(nextCursor, cursorPage.pages().get("starting_after").asText());
        assertTrue(cursorPage.hasNextPage());
        assertEquals(
            nextRequestsBefore,
            server.findAll(getRequestedFor(urlEqualTo(nextPath))).size());

        Page finalPage = nextPage(cursorPage, async);
        assertNotNull(finalPage);
        assertTrue(finalPage.isEmpty());
        assertEquals(0, finalPage.size());
        assertTrue(finalPage.pages().isEmpty());
        assertFalse(finalPage.hasNextPage());
        assertNull(async
            ? finalPage.nextPageAsync().get(5, TimeUnit.SECONDS)
            : finalPage.nextPage());
      }
    }
    server.verify(2, getRequestedFor(urlEqualTo(emptyPath)));
    server.verify(2, getRequestedFor(urlEqualTo(cursorPath)));
    server.verify(2, getRequestedFor(urlEqualTo(nextPath)));
  }

  @Test
  @Tag("RES-337")
  void findFetchesTicketAndUnwrapsTicketEnvelope() throws Exception {
    server.stubFor(get(urlEqualTo("/tickets/7"))
        .willReturn(aResponse().withStatus(200)
            .withBody("{\"ticket\":" + TICKET + ",\"extra\":\"ignored\"}")));
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        JsonNode ticket = async
            ? await(client.tickets().findAsync(7))
            : client.tickets().find(7);
        assertTicket(ticket);
        assertNull(ticket.get("ticket"));
        assertNull(ticket.get("extra"));
      }
    }
    List<LoggedRequest> requests = server.findAll(getRequestedFor(urlEqualTo("/tickets/7")));
    assertEquals(2, requests.size());
    for (LoggedRequest request : requests) {
      assertEquals("Bearer tok", request.getHeader("Authorization"));
      assertEquals("application/json", request.getHeader("Accept"));
      assertFalse(request.containsHeader("Content-Type"));
    }
  }

  @Test
  @Tag("RES-338")
  void findRaisesNotFoundWhenWorkspaceOrTicketIsUnavailable() throws Exception {
    String body = "{\"errors\":[{\"code\":\"not_found\",\"field\":\"id\","
        + "\"value\":\"7\",\"message\":\"Couldn't find Ticket\"}]}";
    server.stubFor(get(urlEqualTo("/tickets/7"))
        .willReturn(aResponse().withStatus(404).withBody(body)));
    TestSupport.RecordingPause pause = new TestSupport.RecordingPause();
    try (GistClient client = client(2, pause)) {
      for (boolean async : new boolean[] {false, true}) {
        Throwable failure = callFailure(
            async,
            () -> client.tickets().find(7),
            () -> client.tickets().findAsync(7));
        NotFoundError error = assertInstanceOf(NotFoundError.class, failure);
        assertEquals(Integer.valueOf(404), error.getStatus());
        assertEquals("not_found", error.getCode());
        assertEquals("Couldn't find Ticket", error.getMessage());
        assertEquals(1, error.getErrors().size());
        assertEquals("id", error.getErrors().get(0).get("field").asText());
        assertEquals("7", error.getErrors().get(0).get("value").asText());
        assertEquals(body, error.getBody());
      }
    }
    assertTrue(pause.delays.isEmpty());
    server.verify(2, getRequestedFor(urlEqualTo("/tickets/7")));
  }

  @Test
  void localValidationRejectsInvalidIdsBeforeIo() throws Exception {
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        for (Object invalid : new Object[] {null, "", " "}) {
          assertLocalFailure(
              async,
              () -> client.tickets().find(invalid),
              () -> client.tickets().findAsync(invalid),
              "id is required");
        }
        for (String invalid : new String[] {".", ".."}) {
          assertLocalFailure(
              async,
              () -> client.tickets().find(invalid),
              () -> client.tickets().findAsync(invalid),
              "id is invalid");
        }
      }
    }
    server.verify(0, anyRequestedFor(anyUrl()));
  }

  @Test
  void raisesMappedErrorsForInvalidKindMissingCredentialsAndMissingScope() throws Exception {
    String kindBody = "{\"errors\":[{\"code\":\"invalid_parameters\","
        + "\"message\":\"Invalid kind\"}]}";
    String authBody = "{\"errors\":[{\"code\":\"authentication_failed\","
        + "\"message\":\"Access token is missing in the request\"}]}";
    for (boolean async : new boolean[] {false, true}) {
      server.resetAll();
      server.stubFor(get(urlEqualTo("/tickets?kind=other"))
          .willReturn(aResponse().withStatus(400).withBody(kindBody)));
      server.stubFor(get(urlEqualTo("/ticket_states"))
          .willReturn(aResponse().withStatus(401).withBody(authBody)));
      server.stubFor(get(urlEqualTo("/ticket_types"))
          .willReturn(aResponse().withStatus(403).withBody("")));
      TestSupport.RecordingPause pause = new TestSupport.RecordingPause();
      try (GistClient client = client(2, pause)) {
        Throwable kindFailure = callFailure(
            async,
            () -> client.tickets().list(TestSupport.map("kind", "other")),
            () -> client.tickets().listAsync(TestSupport.map("kind", "other")));
        BadRequestError kindError = assertInstanceOf(BadRequestError.class, kindFailure);
        assertEquals(Integer.valueOf(400), kindError.getStatus());
        assertEquals("invalid_parameters", kindError.getCode());
        assertEquals("Invalid kind", kindError.getMessage());

        Throwable statesFailure = callFailure(
            async,
            () -> client.ticketStates().list(),
            () -> client.ticketStates().listAsync());
        AuthenticationError statesError =
            assertInstanceOf(AuthenticationError.class, statesFailure);
        assertEquals(Integer.valueOf(401), statesError.getStatus());
        assertEquals("authentication_failed", statesError.getCode());
        assertEquals("Access token is missing in the request", statesError.getMessage());

        Throwable typesFailure = callFailure(
            async,
            () -> client.ticketTypes().list(),
            () -> client.ticketTypes().listAsync());
        PermissionError typesError = assertInstanceOf(PermissionError.class, typesFailure);
        assertEquals(Integer.valueOf(403), typesError.getStatus());
        assertEquals("HTTP 403", typesError.getMessage());
      }
      assertTrue(pause.delays.isEmpty());
      server.verify(1, getRequestedFor(urlEqualTo("/tickets?kind=other")));
      server.verify(1, getRequestedFor(urlEqualTo("/ticket_states")));
      server.verify(1, getRequestedFor(urlEqualTo("/ticket_types")));
    }
  }

  @Test
  void ticketReadsRaiseUnprocessableEntityForHttp200ErrorBodies() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      server.resetAll();
      server.stubFor(get(urlEqualTo("/ticket_types"))
          .willReturn(aResponse().withStatus(200).withBody("{\"errors\":[\"types\"]}")));
      server.stubFor(get(urlEqualTo("/ticket_types/7"))
          .willReturn(aResponse().withStatus(200).withBody("{\"errors\":[\"type\"]}")));
      server.stubFor(get(urlEqualTo("/ticket_states"))
          .willReturn(aResponse().withStatus(200).withBody("{\"errors\":[\"states\"]}")));
      server.stubFor(get(urlEqualTo("/tickets"))
          .willReturn(aResponse().withStatus(200).withBody("{\"errors\":[\"tickets\"]}")));
      server.stubFor(get(urlEqualTo("/tickets/7"))
          .willReturn(aResponse().withStatus(200).withBody("{\"errors\":[\"ticket\"]}")));
      try (GistClient client = client()) {
        List<Throwable> failures = new ArrayList<>();
        failures.add(callFailure(
            async,
            () -> client.ticketTypes().list(),
            () -> client.ticketTypes().listAsync()));
        failures.add(callFailure(
            async,
            () -> client.ticketTypes().find(7),
            () -> client.ticketTypes().findAsync(7)));
        failures.add(callFailure(
            async,
            () -> client.ticketStates().list(),
            () -> client.ticketStates().listAsync()));
        failures.add(callFailure(
            async,
            () -> client.tickets().list(),
            () -> client.tickets().listAsync()));
        failures.add(callFailure(
            async,
            () -> client.tickets().find(7),
            () -> client.tickets().findAsync(7)));
        String[] messages = {"types", "type", "states", "tickets", "ticket"};
        for (int i = 0; i < messages.length; i++) {
          UnprocessableEntityError error =
              assertInstanceOf(UnprocessableEntityError.class, failures.get(i));
          assertEquals(Integer.valueOf(200), error.getStatus());
          assertEquals(messages[i], error.getMessage());
        }
      }
      server.verify(1, getRequestedFor(urlEqualTo("/ticket_types")));
      server.verify(1, getRequestedFor(urlEqualTo("/ticket_types/7")));
      server.verify(1, getRequestedFor(urlEqualTo("/ticket_states")));
      server.verify(1, getRequestedFor(urlEqualTo("/tickets")));
      server.verify(1, getRequestedFor(urlEqualTo("/tickets/7")));
    }
  }

  @Test
  void ticketReadsRetryTransient503UpToBudget() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      server.resetAll();
      TestSupport.RecordingPause pause = new TestSupport.RecordingPause();
      server.stubFor(get(urlEqualTo("/tickets"))
          .willReturn(aResponse().withStatus(503).withBody("{\"errors\":[\"busy\"]}")));
      try (GistClient client = client(2, pause)) {
        Throwable failure = callFailure(
            async,
            () -> client.tickets().list(),
            () -> client.tickets().listAsync());
        ServerError error = assertInstanceOf(ServerError.class, failure);
        assertEquals(Integer.valueOf(503), error.getStatus());
        assertEquals(2, pause.delays.size());
      }
      server.verify(3, getRequestedFor(urlEqualTo("/tickets")));
    }
  }

  @Test
  @Tag("RES-341")
  void createCustomerTicketPostsContactMessageActorAndFields() throws Exception {
    String ticket = "{\"id\":7,\"number\":42,\"kind\":\"customer\",\"title\":\"Refund\","
        + "\"description\":\"Charged twice\",\"company_id\":12,\"team_assigned_id\":null,"
        + "\"teammate_assigned_id\":null,\"contact\":{\"email\":\"ada@example.com\"},"
        + "\"future_field\":\"preserved\"}";
    String payload = "{\"ticket_type_id\":9,\"ticket_state_id\":3,\"company_id\":12,"
        + "\"title\":\"Refund\",\"description\":\"Charged twice\","
        + "\"fields\":{\"14\":\"Size\",\"15\":true},\"skip_notifications\":false,"
        + "\"contact\":{\"email\":\"ada@example.com\"},"
        + "\"message\":{\"body\":\"I was charged twice\",\"from\":{\"type\":\"contact\"}},"
        + "\"teammate_id\":5}";
    server.stubFor(post(urlEqualTo("/tickets"))
        .withRequestBody(equalTo(payload))
        .willReturn(aResponse().withStatus(201).withBody("{\"ticket\":" + ticket + "}")));
    Map<String, Object> fields = TestSupport.map("14", "Size", "15", true);
    Map<String, Object> contact = TestSupport.map("email", "ada@example.com");
    Map<String, Object> message = TestSupport.map(
        "body", "I was charged twice", "from", TestSupport.map("type", "contact"));
    Map<String, Object> attrs = TestSupport.map(
        "ticket_type_id", 9, "ticket_state_id", 3, "company_id", 12,
        "title", "Refund", "description", "Charged twice",
        "fields", fields, "skip_notifications", false,
        "contact", contact, "message", message, "teammate_id", 5);
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        JsonNode result = async
            ? await(client.tickets().createAsync(attrs))
            : client.tickets().create(attrs);
        assertJson(ticket, result);
      }
    }
    assertEquals(TestSupport.map("14", "Size", "15", true), fields);
    assertEquals(2, fields.size());
    assertEquals(TestSupport.map("email", "ada@example.com"), contact);
    assertEquals(10, attrs.size());
    server.verify(2, postRequestedFor(urlEqualTo("/tickets"))
        .withRequestBody(equalTo(payload))
        .withHeader("Authorization", equalTo("Bearer tok"))
        .withHeader("Content-Type", equalTo("application/json")));
  }

  @Test
  @Tag("RES-342")
  void createInternalTicketsPreservesOmittedAndNullTeamAndTeammateCustomerMessage()
      throws Exception {
    String internalTicket = "{\"id\":8,\"number\":43,\"kind\":\"internal\",\"title\":\"Stock\","
        + "\"team_assigned_id\":6,\"teammate_assigned_id\":5,\"future_field\":\"preserved\"}";
    String nullTeamTicket = "{\"id\":9,\"number\":44,\"kind\":\"internal\",\"title\":\"Stock\","
        + "\"team_assigned_id\":null,\"teammate_assigned_id\":5}";
    String customerTicket = "{\"id\":10,\"number\":45,\"kind\":\"customer\",\"title\":\"Follow up\","
        + "\"team_assigned_id\":null,\"teammate_assigned_id\":null,"
        + "\"contact\":{\"user_id\":\"buyer-1\"},\"future_field\":\"preserved\"}";
    String internalPayload = "{\"ticket_type_id\":10,\"title\":\"Stock\",\"contact\":{\"id\":42},"
        + "\"conversation_id\":77,\"teammate_assigned_id\":5,\"from\":{\"type\":\"bot\"}}";
    String explicitNullPayload = "{\"ticket_type_id\":10,\"title\":\"Stock\","
        + "\"contact\":{\"id\":42},\"conversation_id\":77,\"team_assigned_id\":null,"
        + "\"teammate_assigned_id\":5,\"from\":{\"type\":\"bot\"}}";
    String teammateMessagePayload = "{\"ticket_type_id\":9,\"title\":\"Follow up\","
        + "\"contact\":{\"user_id\":\"buyer-1\"},"
        + "\"message\":{\"body\":\"We are on it\",\"from\":{\"type\":\"teammate\","
        + "\"email\":\"ada@example.com\"}},\"email\":\"ada@example.com\","
        + "\"skip_notifications\":false}";
    server.stubFor(post(urlEqualTo("/tickets"))
        .withRequestBody(equalTo(internalPayload))
        .willReturn(aResponse().withStatus(201).withBody("{\"ticket\":" + internalTicket + "}")));
    server.stubFor(post(urlEqualTo("/tickets"))
        .withRequestBody(equalTo(explicitNullPayload))
        .willReturn(aResponse().withStatus(201).withBody("{\"ticket\":" + nullTeamTicket + "}")));
    server.stubFor(post(urlEqualTo("/tickets"))
        .withRequestBody(equalTo(teammateMessagePayload))
        .willReturn(aResponse().withStatus(201).withBody("{\"ticket\":" + customerTicket + "}")));
    Map<String, Object> internal = TestSupport.map(
        "ticket_type_id", 10, "title", "Stock", "contact", TestSupport.map("id", 42),
        "conversation_id", 77, "teammate_assigned_id", 5,
        "from", TestSupport.map("type", "bot"));
    Map<String, Object> explicitNull = TestSupport.map(
        "ticket_type_id", 10, "title", "Stock", "contact", TestSupport.map("id", 42),
        "conversation_id", 77, "team_assigned_id", null, "teammate_assigned_id", 5,
        "from", TestSupport.map("type", "bot"));
    Map<String, Object> teammateMessage = TestSupport.map(
        "ticket_type_id", 9, "title", "Follow up",
        "contact", TestSupport.map("user_id", "buyer-1"),
        "message", TestSupport.map(
            "body", "We are on it",
            "from", TestSupport.map("type", "teammate", "email", "ada@example.com")),
        "email", "ada@example.com", "skip_notifications", false);
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        JsonNode first = async
            ? await(client.tickets().createAsync(internal))
            : client.tickets().create(internal);
        JsonNode second = async
            ? await(client.tickets().createAsync(explicitNull))
            : client.tickets().create(explicitNull);
        JsonNode third = async
            ? await(client.tickets().createAsync(teammateMessage))
            : client.tickets().create(teammateMessage);
        assertJson(internalTicket, first);
        assertEquals(6, first.get("team_assigned_id").asInt());
        assertJson(nullTeamTicket, second);
        assertTrue(second.get("team_assigned_id").isNull());
        assertJson(customerTicket, third);
      }
    }
    assertFalse(internal.containsKey("team_assigned_id"));
    assertTrue(explicitNull.containsKey("team_assigned_id"));
    assertNull(explicitNull.get("team_assigned_id"));
    server.verify(2, postRequestedFor(urlEqualTo("/tickets"))
        .withRequestBody(equalTo(internalPayload)));
    server.verify(2, postRequestedFor(urlEqualTo("/tickets"))
        .withRequestBody(equalTo(explicitNullPayload)));
    server.verify(2, postRequestedFor(urlEqualTo("/tickets"))
        .withRequestBody(equalTo(teammateMessagePayload)));
    server.verify(6, postRequestedFor(urlEqualTo("/tickets")));
  }

  @Test
  @Tag("RES-345")
  void updatePatchesTicketAttributesAndUnwrapsTicketEnvelope() throws Exception {
    String updated = "{\"id\":7,\"number\":42,\"kind\":\"internal\",\"title\":\"Recount\","
        + "\"description\":null,\"company_id\":12,\"ticket_state_id\":3,"
        + "\"ticket_type_id\":9,\"future_field\":\"preserved\"}";
    String payload = "{\"title\":\"Recount\",\"description\":null,\"company_id\":12,"
        + "\"ticket_state_id\":3,\"ticket_type_id\":9,\"from\":{\"type\":\"bot\"}}";
    server.stubFor(patch(urlEqualTo("/tickets/7"))
        .withRequestBody(equalTo(payload))
        .willReturn(aResponse().withStatus(200)
            .withBody("{\"ticket\":" + updated + "}")));
    Map<String, Object> attrs = TestSupport.map(
        "title", "Recount", "description", null, "company_id", 12,
        "ticket_state_id", 3, "ticket_type_id", 9,
        "from", TestSupport.map("type", "bot"));
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        JsonNode result = async
            ? await(client.tickets().updateAsync(7, attrs))
            : client.tickets().update(7, attrs);
        assertJson(updated, result);
      }
    }
    assertTrue(attrs.containsKey("description"));
    assertNull(attrs.get("description"));
    server.verify(2, patchRequestedFor(urlEqualTo("/tickets/7"))
        .withRequestBody(equalTo(payload))
        .withHeader("Authorization", equalTo("Bearer tok"))
        .withHeader("Content-Type", equalTo("application/json")));
  }

  @Test
  @Tag("RES-346")
  void updatePreservesFalseSkipNotificationsAndCustomFieldsWithoutOverrides()
      throws Exception {
    String updated = "{\"id\":7,\"number\":42,\"kind\":\"internal\",\"title\":\"Recount\","
        + "\"future_field\":\"preserved\"}";
    String payload = "{\"title\":\"Recount\",\"fields\":{\"14\":\"Billing\",\"15\":null,"
        + "\"16\":3,\"17\":false},\"skip_notifications\":false,"
        + "\"from\":{\"type\":\"teammate\",\"teammate_id\":5}}";
    server.stubFor(patch(urlEqualTo("/tickets/7"))
        .withRequestBody(equalTo(payload))
        .willReturn(aResponse().withStatus(200)
            .withBody("{\"ticket\":" + updated + "}")));
    Map<String, Object> fields = TestSupport.map(
        "14", "Billing", "15", null, "16", 3, "17", false);
    Map<String, Object> attrs = TestSupport.map(
        "title", "Recount", "fields", fields, "skip_notifications", false,
        "from", TestSupport.map("type", "teammate", "teammate_id", 5));
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        JsonNode result = async
            ? await(client.tickets().updateAsync(7, attrs))
            : client.tickets().update(7, attrs);
        assertJson(updated, result);
      }
    }
    assertEquals(4, fields.size());
    assertTrue(fields.containsKey("15"));
    assertNull(fields.get("15"));
    assertEquals(Integer.valueOf(3), fields.get("16"));
    assertEquals(false, fields.get("17"));
    assertEquals(
        TestSupport.map("14", "Billing", "15", null, "16", 3, "17", false), fields);
    server.verify(2, patchRequestedFor(urlEqualTo("/tickets/7"))
        .withRequestBody(equalTo(payload))
        .withHeader("Content-Type", equalTo("application/json")));
  }

  @Test
  void ticketWritesRejectInvalidUpdateIdsBeforeIo() throws Exception {
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        for (Object invalid : new Object[] {null, "", " "}) {
          assertLocalFailure(
              async,
              () -> client.tickets().update(invalid, TestSupport.map("title", "Changed")),
              () -> client.tickets().updateAsync(invalid, TestSupport.map("title", "Changed")),
              "id is required");
        }
        for (String invalid : new String[] {".", ".."}) {
          assertLocalFailure(
              async,
              () -> client.tickets().update(invalid, TestSupport.map("title", "Changed")),
              () -> client.tickets().updateAsync(invalid, TestSupport.map("title", "Changed")),
              "id is invalid");
        }
      }
    }
    server.verify(0, anyRequestedFor(anyUrl()));
  }

  @Test
  void ticketWritesMapValidationScopeDenialAndNoRetry() throws Exception {
    String validationBody = "{\"errors\":[{\"code\":\"not_valid\",\"field\":\"title\","
        + "\"value\":null,\"message\":\"Enter a title.\"}]}";
    String updateValidationBody = "{\"errors\":[{\"code\":\"not_valid\",\"field\":\"contact\","
        + "\"value\":null,\"message\":\"Contact is not accepted on update.\"}]}";
    String forbiddenBody = "{\"errors\":[{\"code\":\"action_forbidden\","
        + "\"message\":\"Forbidden\"}]}";
    String unavailableBody = "{\"status\":\"error\",\"errors\":\"Unavailable\"}";
    String createPayload = "{\"ticket_type_id\":9,\"title\":\"\",\"contact\":{\"id\":42}}";
    String deniedCreatePayload =
        "{\"ticket_type_id\":9,\"title\":\"Denied\",\"contact\":{\"id\":42}}";
    String unavailableCreatePayload =
        "{\"ticket_type_id\":9,\"title\":\"Unavailable\",\"contact\":{\"id\":42}}";
    String updateValidationPayload = "{\"contact\":{\"id\":42}}";
    String updatePayload = "{\"title\":\"Denied\"}";
    String unavailableUpdatePayload = "{\"title\":\"Unavailable\"}";
    server.stubFor(post(urlEqualTo("/tickets"))
        .withRequestBody(equalTo(createPayload))
        .willReturn(aResponse().withStatus(422).withBody(validationBody)));
    server.stubFor(post(urlEqualTo("/tickets"))
        .withRequestBody(equalTo(deniedCreatePayload))
        .willReturn(aResponse().withStatus(403).withBody(forbiddenBody)));
    server.stubFor(post(urlEqualTo("/tickets"))
        .withRequestBody(equalTo(unavailableCreatePayload))
        .willReturn(aResponse().withStatus(503).withBody(unavailableBody)));
    server.stubFor(patch(urlEqualTo("/tickets/7"))
        .withRequestBody(equalTo(updateValidationPayload))
        .willReturn(aResponse().withStatus(422).withBody(updateValidationBody)));
    server.stubFor(patch(urlEqualTo("/tickets/7"))
        .withRequestBody(equalTo(updatePayload))
        .willReturn(aResponse().withStatus(403).withBody(forbiddenBody)));
    server.stubFor(patch(urlEqualTo("/tickets/8"))
        .withRequestBody(equalTo(unavailableUpdatePayload))
        .willReturn(aResponse().withStatus(503).withBody(unavailableBody)));
    for (boolean async : new boolean[] {false, true}) {
      TestSupport.RecordingPause pause = new TestSupport.RecordingPause();
      try (GistClient client = clientWithToken("sk-gist-read-only", 2, pause)) {
        Throwable validation = callFailure(
            async,
            () -> client.tickets().create(TestSupport.map(
                "ticket_type_id", 9, "title", "",
                "contact", TestSupport.map("id", 42))),
            () -> client.tickets().createAsync(TestSupport.map(
                "ticket_type_id", 9, "title", "",
                "contact", TestSupport.map("id", 42))));
        UnprocessableEntityError validationError =
            assertInstanceOf(UnprocessableEntityError.class, validation);
        assertEquals(Integer.valueOf(422), validationError.getStatus());
        assertEquals("not_valid", validationError.getCode());
        assertEquals("Enter a title.", validationError.getMessage());
        assertEquals(1, validationError.getErrors().size());
        assertEquals("title", validationError.getErrors().get(0).get("field").asText());
        assertEquals(validationBody, validationError.getBody());

        Throwable updateValidation = callFailure(
            async,
            () -> client.tickets().update(
                7, TestSupport.map("contact", TestSupport.map("id", 42))),
            () -> client.tickets().updateAsync(
                7, TestSupport.map("contact", TestSupport.map("id", 42))));
        UnprocessableEntityError updateValidationError =
            assertInstanceOf(UnprocessableEntityError.class, updateValidation);
        assertEquals(Integer.valueOf(422), updateValidationError.getStatus());
        assertEquals("not_valid", updateValidationError.getCode());
        assertEquals(
            "Contact is not accepted on update.", updateValidationError.getMessage());

        Throwable deniedCreate = callFailure(
            async,
            () -> client.tickets().create(TestSupport.map(
                "ticket_type_id", 9, "title", "Denied",
                "contact", TestSupport.map("id", 42))),
            () -> client.tickets().createAsync(TestSupport.map(
                "ticket_type_id", 9, "title", "Denied",
                "contact", TestSupport.map("id", 42))));
        PermissionError deniedCreateError =
            assertInstanceOf(PermissionError.class, deniedCreate);
        assertEquals(Integer.valueOf(403), deniedCreateError.getStatus());
        assertEquals("action_forbidden", deniedCreateError.getCode());
        assertEquals("Forbidden", deniedCreateError.getMessage());

        Throwable deniedUpdate = callFailure(
            async,
            () -> client.tickets().update(7, TestSupport.map("title", "Denied")),
            () -> client.tickets().updateAsync(7, TestSupport.map("title", "Denied")));
        PermissionError deniedUpdateError =
            assertInstanceOf(PermissionError.class, deniedUpdate);
        assertEquals(Integer.valueOf(403), deniedUpdateError.getStatus());
        assertEquals("action_forbidden", deniedUpdateError.getCode());
        assertEquals("Forbidden", deniedUpdateError.getMessage());

        Throwable unavailableCreate = callFailure(
            async,
            () -> client.tickets().create(TestSupport.map(
                "ticket_type_id", 9, "title", "Unavailable",
                "contact", TestSupport.map("id", 42))),
            () -> client.tickets().createAsync(TestSupport.map(
                "ticket_type_id", 9, "title", "Unavailable",
                "contact", TestSupport.map("id", 42))));
        ServerError unavailableCreateError =
            assertInstanceOf(ServerError.class, unavailableCreate);
        assertEquals(Integer.valueOf(503), unavailableCreateError.getStatus());
        assertEquals("Unavailable", unavailableCreateError.getMessage());

        Throwable unavailableUpdate = callFailure(
            async,
            () -> client.tickets().update(8, TestSupport.map("title", "Unavailable")),
            () -> client.tickets().updateAsync(8, TestSupport.map("title", "Unavailable")));
        ServerError unavailableUpdateError =
            assertInstanceOf(ServerError.class, unavailableUpdate);
        assertEquals(Integer.valueOf(503), unavailableUpdateError.getStatus());
        assertEquals("Unavailable", unavailableUpdateError.getMessage());
        assertTrue(pause.delays.isEmpty());
      }
    }
    server.verify(2, postRequestedFor(urlEqualTo("/tickets"))
        .withRequestBody(equalTo(createPayload)));
    server.verify(2, postRequestedFor(urlEqualTo("/tickets"))
        .withRequestBody(equalTo(deniedCreatePayload))
        .withHeader("Authorization", equalTo("Bearer sk-gist-read-only")));
    server.verify(2, postRequestedFor(urlEqualTo("/tickets"))
        .withRequestBody(equalTo(unavailableCreatePayload)));
    server.verify(2, patchRequestedFor(urlEqualTo("/tickets/7"))
        .withRequestBody(equalTo(updateValidationPayload)));
    server.verify(2, patchRequestedFor(urlEqualTo("/tickets/7"))
        .withRequestBody(equalTo(updatePayload)));
    server.verify(2, patchRequestedFor(urlEqualTo("/tickets/8"))
        .withRequestBody(equalTo(unavailableUpdatePayload)));
  }

  @Test
  void lostTicketWriteResponsesMakeOneAttemptWithRetriesEnabled() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      for (String method : new String[] {"create", "update"}) {
        TestSupport.RecordingPause pause = new TestSupport.RecordingPause();
        try (LocalHttpFixture fixture = LocalHttpFixture.closeWithoutResponse()) {
          try (GistClient client =
              TestSupport.clientBuilder(fixture.baseUrl(), 2, pause).build()) {
            Throwable failure;
            if ("create".equals(method)) {
              Map<String, Object> attrs = TestSupport.map(
                  "ticket_type_id", 9, "title", "Lost",
                  "contact", TestSupport.map("id", 42));
              failure = callFailure(
                  async,
                  () -> client.tickets().create(attrs),
                  () -> client.tickets().createAsync(attrs));
            } else {
              Map<String, Object> attrs = TestSupport.map("title", "Lost");
              failure = callFailure(
                  async,
                  () -> client.tickets().update(8, attrs),
                  () -> client.tickets().updateAsync(8, attrs));
            }
            ConnectionError error = assertInstanceOf(ConnectionError.class, failure);
            assertNotNull(error.getCause());
            assertEquals(
                1, fixture.connectionCount(), method + " replayed after a lost response");
            assertEquals(1, fixture.requests().size(), method + " request count");
            String request = fixture.requests().get(0);
            if ("create".equals(method)) {
              assertTrue(request.startsWith("POST /tickets "));
            } else {
              assertTrue(request.startsWith("PATCH /tickets/8 "));
            }
            assertTrue(pause.delays.isEmpty());
          }
        }
      }
    }
  }
}
