package com.getgist.api;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.anyRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.anyUrl;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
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

/** Tickets resource contract cases RES-335 through RES-338, sync and async. */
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
}
