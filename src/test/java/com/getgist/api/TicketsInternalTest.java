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
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.verification.LoggedRequest;
import java.time.Duration;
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

/**
 * Ticket private activity: notes list, add note, assignment and status changes, cases RES-347
 * through RES-354, sync and async.
 */
@ExtendWith(ExecutedCaseTracker.class)
class TicketsInternalTest {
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
  private static final String TEAMMATE_AUTHOR =
      "{\"type\":\"teammate\",\"id\":5,\"email\":\"ada@example.com\"}";
  private static final String NOTE = noteWith("21", TEAMMATE_AUTHOR, "Stock checked");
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

  private static String noteWith(String id, String author, String body) {
    return "{\"id\":" + id + ",\"ticket_id\":7,\"message_type\":\"note\","
        + "\"is_inbound\":false,\"created_at\":1735000200,\"updated_at\":1735000200,"
        + "\"channel\":\"api\",\"author\":" + author + ",\"body\":\"" + body + "\"}";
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

  private static void assertGetRequests(String path, int expectedCount) {
    List<LoggedRequest> requests = server.findAll(getRequestedFor(urlEqualTo(path)));
    assertEquals(expectedCount, requests.size());
    for (LoggedRequest request : requests) {
      assertEquals("Bearer tok", request.getHeader("Authorization"));
      assertEquals("application/json", request.getHeader("Accept"));
      assertFalse(request.containsHeader("Content-Type"));
    }
  }

  private static void assertNoConversationRequests() {
    server.verify(0, anyRequestedFor(urlMatching("/conversations/.*")));
  }

  @Test
  @Tag("RES-347")
  void messagesRequestsNotesWithPagingFiltersAndReturnsMessagesList() throws Exception {
    String path = "/tickets/7/messages?page=2&per_page=50&order_by=created_at&order=desc";
    String url = "https://api.getgist.com" + path;
    server.stubFor(get(urlEqualTo(path))
        .willReturn(aResponse().withStatus(200).withBody(
            "{\"messages\":[" + NOTE + "],\"pages\":{\"first\":\"" + url
                + "\",\"last\":\"" + url + "\"}}")));
    Map<String, Object> query = TestSupport.map(
        "page", 2, "per_page", 50, "order_by", "created_at", "order", "desc");
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        Page page = async
            ? awaitPage(client.tickets().messagesAsync(7, query))
            : client.tickets().messages(7, query);
        assertEquals(1, page.size());
        assertFalse(page.isEmpty());
        assertJson(NOTE, page.get(0));
        assertEquals(url, page.pages().get("first").asText());
        assertEquals(url, page.pages().get("last").asText());
        assertFalse(page.hasNextPage());
        assertNull(nextPage(page, async));
      }
    }
    assertGetRequests(path, 2);
    assertNoConversationRequests();
  }

  @Test
  @Tag("RES-348")
  void messagesPreservesCursorOrderAndReturnsEmptyMessagesArrayPage() throws Exception {
    String cursor = "WyJ1cGRhdGVkX2F0IiwiYXNjIiwxNzM1MDAwMTUwMDAwMDAwLDdd.1735000200000000";
    String nextCursor =
        "WyJ1cGRhdGVkX2F0IiwiYXNjIiwxNzM1MDAwMTAwMDAwMDAwLDZd.1735000200000000";
    String cursorPath = "/tickets/7/messages?per_page=1&order_by=updated_at&order=asc"
        + "&starting_after=" + cursor;
    String nextPath = "/tickets/7/messages?per_page=1&order_by=updated_at&order=asc"
        + "&starting_after=" + nextCursor;
    String nextUrl = "https://api.getgist.com" + nextPath;
    server.stubFor(get(urlEqualTo(cursorPath))
        .willReturn(aResponse().withStatus(200).withBody(
            "{\"messages\":[" + NOTE + "],\"pages\":{\"next\":\"" + nextUrl
                + "\",\"starting_after\":\"" + cursor + "\"}}")));
    server.stubFor(get(urlEqualTo(nextPath))
        .willReturn(aResponse().withStatus(200).withBody("{\"messages\":[],\"pages\":{}}")));
    Map<String, Object> query = TestSupport.map(
        "per_page", 1, "order_by", "updated_at", "order", "asc",
        "starting_after", cursor);
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        int nextRequestsBefore = server.findAll(getRequestedFor(urlEqualTo(nextPath))).size();
        Page page = async
            ? awaitPage(client.tickets().messagesAsync(7, query))
            : client.tickets().messages(7, query);
        assertEquals(1, page.size());
        assertJson(NOTE, page.get(0));
        assertEquals(nextUrl, page.pages().get("next").asText());
        assertEquals(cursor, page.pages().get("starting_after").asText());
        assertTrue(page.hasNextPage());
        assertEquals(
            nextRequestsBefore, server.findAll(getRequestedFor(urlEqualTo(nextPath))).size());

        Page empty = nextPage(page, async);
        assertNotNull(empty);
        assertTrue(empty.isEmpty());
        assertEquals(0, empty.size());
        assertTrue(empty.records().isEmpty());
        assertTrue(empty.pages().isEmpty());
        assertFalse(empty.hasNextPage());
        assertNull(nextPage(empty, async));
      }
    }
    assertGetRequests(cursorPath, 2);
    assertGetRequests(nextPath, 2);
    assertNoConversationRequests();
  }

  @Test
  @Tag("RES-349")
  void addNotePostsPrivateNoteWithActorAndUnwrapsMessageEnvelope() throws Exception {
    String path = "/tickets/7/messages";
    String payload =
        "{\"teammate_id\":5,\"body\":\"Stock checked\",\"message_type\":\"note\"}";
    server.stubFor(post(urlEqualTo(path))
        .withRequestBody(equalTo(payload))
        .willReturn(aResponse().withStatus(200)
            .withBody("{\"message\":" + NOTE + ",\"extra\":\"ignored\"}")));
    Map<String, Object> attrs = TestSupport.map(
        "teammate_id", 5, "body", "Stock checked", "message_type", "note");
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        JsonNode note = async
            ? await(client.tickets().addNoteAsync(7, attrs))
            : client.tickets().addNote(7, attrs);
        assertJson(NOTE, note);
        assertNull(note.get("message"));
        assertNull(note.get("extra"));
        assertEquals("note", note.get("message_type").asText());
        assertEquals("Stock checked", note.get("body").asText());
        assertEquals(5, note.get("author").get("id").asInt());
        assertEquals("ada@example.com", note.get("author").get("email").asText());
      }
    }
    assertEquals(3, attrs.size());
    assertEquals(Integer.valueOf(5), attrs.get("teammate_id"));
    assertEquals("Stock checked", attrs.get("body"));
    assertEquals("note", attrs.get("message_type"));
    server.verify(2, postRequestedFor(urlEqualTo(path))
        .withRequestBody(equalTo(payload))
        .withHeader("Authorization", equalTo("Bearer tok"))
        .withHeader("Content-Type", equalTo("application/json")));
    assertNoConversationRequests();
  }

  @Test
  @Tag("RES-350")
  void addNoteAcceptsBotAndEmailActorsAndRejectsPublicReply() throws Exception {
    String path = "/tickets/7/messages";
    String botNote = noteWith("22", "{\"type\":\"bot\"}", "Automated note");
    String humanNote = noteWith("23", TEAMMATE_AUTHOR, "Reviewing");
    String botPayload = "{\"from\":{\"type\":\"bot\"},\"body\":\"Automated note\"}";
    String humanPayload = "{\"email\":\"ada@example.com\",\"body\":\"Reviewing\"}";
    String replyPayload =
        "{\"teammate_id\":5,\"body\":\"Public?\",\"message_type\":\"reply\"}";
    String replyError = "{\"errors\":[{\"code\":\"internal_ticket_notes_only\","
        + "\"message\":\"Internal tickets accept notes only.\"}]}";
    server.stubFor(post(urlEqualTo(path))
        .withRequestBody(equalTo(botPayload))
        .willReturn(aResponse().withStatus(200)
            .withBody("{\"message\":" + botNote + "}")));
    server.stubFor(post(urlEqualTo(path))
        .withRequestBody(equalTo(humanPayload))
        .willReturn(aResponse().withStatus(200)
            .withBody("{\"message\":" + humanNote + "}")));
    server.stubFor(post(urlEqualTo(path))
        .withRequestBody(equalTo(replyPayload))
        .willReturn(aResponse().withStatus(422).withBody(replyError)));
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        Map<String, Object> botAttrs = TestSupport.map(
            "from", TestSupport.map("type", "bot"), "body", "Automated note");
        JsonNode botResult = async
            ? await(client.tickets().addNoteAsync(7, botAttrs))
            : client.tickets().addNote(7, botAttrs);
        assertJson(botNote, botResult);
        assertEquals("bot", botResult.get("author").get("type").asText());

        Map<String, Object> humanAttrs = TestSupport.map(
            "email", "ada@example.com", "body", "Reviewing");
        JsonNode humanResult = async
            ? await(client.tickets().addNoteAsync(7, humanAttrs))
            : client.tickets().addNote(7, humanAttrs);
        assertJson(humanNote, humanResult);
        assertEquals("teammate", humanResult.get("author").get("type").asText());
        assertEquals("ada@example.com", humanResult.get("author").get("email").asText());

        Map<String, Object> replyAttrs = TestSupport.map(
            "teammate_id", 5, "body", "Public?", "message_type", "reply");
        Throwable replyFailure = callFailure(
            async,
            () -> client.tickets().addNote(7, replyAttrs),
            () -> client.tickets().addNoteAsync(7, replyAttrs));
        UnprocessableEntityError reply =
            assertInstanceOf(UnprocessableEntityError.class, replyFailure);
        assertEquals(Integer.valueOf(422), reply.getStatus());
        assertEquals("internal_ticket_notes_only", reply.getCode());
        assertEquals("Internal tickets accept notes only.", reply.getMessage());
        assertEquals(replyError, reply.getBody());
      }
    }
    server.verify(2, postRequestedFor(urlEqualTo(path))
        .withRequestBody(equalTo(botPayload))
        .withHeader("Authorization", equalTo("Bearer tok"))
        .withHeader("Content-Type", equalTo("application/json")));
    server.verify(2, postRequestedFor(urlEqualTo(path))
        .withRequestBody(equalTo(humanPayload))
        .withHeader("Authorization", equalTo("Bearer tok"))
        .withHeader("Content-Type", equalTo("application/json")));
    server.verify(2, postRequestedFor(urlEqualTo(path))
        .withRequestBody(equalTo(replyPayload))
        .withHeader("Content-Type", equalTo("application/json")));
    server.verify(6, postRequestedFor(urlEqualTo(path)));
    assertNoConversationRequests();
  }

  @Test
  @Tag("RES-351")
  void assignAssignsTeammateAndUnwrapsTicketEnvelope() throws Exception {
    String path = "/tickets/7/assign";
    String payload = "{\"assignee_id\":5,\"from\":{\"type\":\"bot\"}}";
    String assigned = TICKET.replace(
        "\"teammate_assigned_id\":null", "\"teammate_assigned_id\":5");
    server.stubFor(patch(urlEqualTo(path))
        .withRequestBody(equalTo(payload))
        .willReturn(aResponse().withStatus(200)
            .withBody("{\"ticket\":" + assigned + ",\"extra\":\"ignored\"}")));
    Map<String, Object> attrs = TestSupport.map(
        "assignee_id", 5, "from", TestSupport.map("type", "bot"));
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        JsonNode ticket = async
            ? await(client.tickets().assignAsync(7, attrs))
            : client.tickets().assign(7, attrs);
        assertJson(assigned, ticket);
        assertNull(ticket.get("ticket"));
        assertNull(ticket.get("extra"));
        assertEquals(5, ticket.get("teammate_assigned_id").asInt());
        assertTrue(ticket.get("team_assigned_id").isNull());
      }
    }
    server.verify(2, patchRequestedFor(urlEqualTo(path))
        .withRequestBody(equalTo(payload))
        .withHeader("Authorization", equalTo("Bearer tok"))
        .withHeader("Content-Type", equalTo("application/json")));
    assertNoConversationRequests();
  }

  @Test
  @Tag("RES-352")
  void assignAssignsTeamAndClearsAssignmentWithExplicitNull() throws Exception {
    String path = "/tickets/7/assign";
    String teamTicket = TICKET.replace("\"team_assigned_id\":null", "\"team_assigned_id\":9");
    String teamPayload = "{\"assignee_id\":9,\"assignee_type\":\"team\"}";
    String nullPayload = "{\"assignee_id\":null}";
    server.stubFor(patch(urlEqualTo(path))
        .withRequestBody(equalTo(teamPayload))
        .willReturn(aResponse().withStatus(200)
            .withBody("{\"ticket\":" + teamTicket + "}")));
    server.stubFor(patch(urlEqualTo(path))
        .withRequestBody(equalTo(nullPayload))
        .willReturn(aResponse().withStatus(200)
            .withBody("{\"ticket\":" + TICKET + "}")));
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        Map<String, Object> teamAttrs = TestSupport.map(
            "assignee_id", 9, "assignee_type", "team");
        JsonNode teamResult = async
            ? await(client.tickets().assignAsync(7, teamAttrs))
            : client.tickets().assign(7, teamAttrs);
        assertJson(teamTicket, teamResult);
        assertEquals(9, teamResult.get("team_assigned_id").asInt());
        assertTrue(teamResult.get("teammate_assigned_id").isNull());

        Map<String, Object> clearAttrs = new LinkedHashMap<>();
        clearAttrs.put("assignee_id", null);
        JsonNode clearedResult = async
            ? await(client.tickets().assignAsync(7, clearAttrs))
            : client.tickets().assign(7, clearAttrs);
        assertJson(TICKET, clearedResult);
        assertTrue(clearedResult.get("team_assigned_id").isNull());
        assertTrue(clearedResult.get("teammate_assigned_id").isNull());
        assertTrue(clearAttrs.containsKey("assignee_id"));
        assertNull(clearAttrs.get("assignee_id"));
      }
    }
    server.verify(2, patchRequestedFor(urlEqualTo(path))
        .withRequestBody(equalTo(teamPayload))
        .withHeader("Authorization", equalTo("Bearer tok"))
        .withHeader("Content-Type", equalTo("application/json")));
    server.verify(2, patchRequestedFor(urlEqualTo(path))
        .withRequestBody(equalTo(nullPayload))
        .withHeader("Authorization", equalTo("Bearer tok"))
        .withHeader("Content-Type", equalTo("application/json")));
    server.verify(4, patchRequestedFor(urlEqualTo(path)));
    assertNoConversationRequests();
  }

  @Test
  @Tag("RES-353")
  void changeStatusClosesTicketAndUnwrapsTicketEnvelope() throws Exception {
    String path = "/tickets/7/status";
    String payload = "{\"state\":\"closed\",\"from\":{\"type\":\"bot\"}}";
    String closed = TICKET.replace("\"state\":\"open\"", "\"state\":\"closed\"");
    server.stubFor(patch(urlEqualTo(path))
        .withRequestBody(equalTo(payload))
        .willReturn(aResponse().withStatus(200)
            .withBody("{\"ticket\":" + closed + ",\"extra\":\"ignored\"}")));
    Map<String, Object> attrs = TestSupport.map(
        "state", "closed", "from", TestSupport.map("type", "bot"));
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        JsonNode ticket = async
            ? await(client.tickets().changeStatusAsync(7, attrs))
            : client.tickets().changeStatus(7, attrs);
        assertJson(closed, ticket);
        assertNull(ticket.get("ticket"));
        assertNull(ticket.get("extra"));
        assertEquals("closed", ticket.get("state").asText());
        assertTrue(ticket.get("snoozed_until").isNull());
        assertEquals("preserved", ticket.get("future_field").asText());
      }
    }
    server.verify(2, patchRequestedFor(urlEqualTo(path))
        .withRequestBody(equalTo(payload))
        .withHeader("Authorization", equalTo("Bearer tok"))
        .withHeader("Content-Type", equalTo("application/json")));
    assertNoConversationRequests();
  }

  @Test
  @Tag("RES-354")
  void changeStatusSnoozesUntilExplicitTimestampAndSurfacesCustomerRefusal()
      throws Exception {
    String path = "/tickets/7/status";
    String customerPath = "/tickets/8/status";
    String payload = "{\"state\":\"snoozed\",\"snooze_until\":1800000000,"
        + "\"email\":\"ada@example.com\"}";
    String customerPayload = "{\"state\":\"closed\",\"teammate_id\":5}";
    String snoozed = TICKET
        .replace("\"state\":\"open\"", "\"state\":\"snoozed\"")
        .replace("\"snoozed_until\":null", "\"snoozed_until\":1800000000");
    String refusal = "{\"errors\":[{\"code\":\"use_conversation\","
        + "\"message\":\"Use the conversation for this customer ticket.\"}]}";
    server.stubFor(patch(urlEqualTo(path))
        .withRequestBody(equalTo(payload))
        .willReturn(aResponse().withStatus(200)
            .withBody("{\"ticket\":" + snoozed + "}")));
    server.stubFor(patch(urlEqualTo(customerPath))
        .withRequestBody(equalTo(customerPayload))
        .willReturn(aResponse().withStatus(422).withBody(refusal)));
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        Map<String, Object> attrs = TestSupport.map(
            "state", "snoozed", "snooze_until", 1800000000L, "email", "ada@example.com");
        JsonNode ticket = async
            ? await(client.tickets().changeStatusAsync(7, attrs))
            : client.tickets().changeStatus(7, attrs);
        assertJson(snoozed, ticket);
        assertEquals("snoozed", ticket.get("state").asText());
        assertEquals(1800000000L, ticket.get("snoozed_until").asLong());

        Map<String, Object> customerAttrs = TestSupport.map(
            "state", "closed", "teammate_id", 5);
        Throwable failure = callFailure(
            async,
            () -> client.tickets().changeStatus(8, customerAttrs),
            () -> client.tickets().changeStatusAsync(8, customerAttrs));
        UnprocessableEntityError error =
            assertInstanceOf(UnprocessableEntityError.class, failure);
        assertEquals(Integer.valueOf(422), error.getStatus());
        assertEquals("use_conversation", error.getCode());
        assertEquals("Use the conversation for this customer ticket.", error.getMessage());
        assertEquals(refusal, error.getBody());
      }
    }
    server.verify(2, patchRequestedFor(urlEqualTo(path))
        .withRequestBody(equalTo(payload))
        .withHeader("Authorization", equalTo("Bearer tok"))
        .withHeader("Content-Type", equalTo("application/json")));
    server.verify(2, patchRequestedFor(urlEqualTo(customerPath))
        .withRequestBody(equalTo(customerPayload))
        .withHeader("Content-Type", equalTo("application/json")));
    server.verify(0, postRequestedFor(urlMatching("/conversations/.*")));
    server.verify(0, patchRequestedFor(urlMatching("/conversations/.*")));
    assertNoConversationRequests();
  }

  @Test
  void messagesWithoutFiltersUsesReadOnlyKeyAndNoQuery() throws Exception {
    server.stubFor(get(urlEqualTo("/tickets/7/messages"))
        .willReturn(aResponse().withStatus(200)
            .withBody("{\"messages\":[" + NOTE + "],\"pages\":{}}")));
    try (GistClient client = client(READ_ONLY, 0, new TestSupport.RecordingPause())) {
      for (boolean async : new boolean[] {false, true}) {
        Page page = async
            ? awaitPage(client.tickets().messagesAsync(7))
            : client.tickets().messages(7);
        assertEquals(1, page.size());
        assertJson(NOTE, page.get(0));
        assertFalse(page.hasNextPage());
      }
    }
    List<LoggedRequest> requests =
        server.findAll(getRequestedFor(urlEqualTo("/tickets/7/messages")));
    assertEquals(2, requests.size());
    for (LoggedRequest request : requests) {
      assertEquals("Bearer " + READ_ONLY, request.getHeader("Authorization"));
      assertEquals("application/json", request.getHeader("Accept"));
      assertFalse(request.containsHeader("Content-Type"));
    }
    assertNoConversationRequests();
  }

  @Test
  void rejectsInvalidTicketIdsBeforeIoForBothModes() throws Exception {
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        for (Object invalid : new Object[] {null, "", " "}) {
          assertLocalFailure(
              async,
              () -> client.tickets().messages(invalid),
              () -> client.tickets().messagesAsync(invalid),
              "ticket_id is required");
          assertLocalFailure(
              async,
              () -> client.tickets().addNote(invalid, TestSupport.map("body", "Note")),
              () -> client.tickets().addNoteAsync(invalid, TestSupport.map("body", "Note")),
              "ticket_id is required");
          assertLocalFailure(
              async,
              () -> client.tickets().assign(invalid, TestSupport.map("assignee_id", 5)),
              () -> client.tickets().assignAsync(invalid, TestSupport.map("assignee_id", 5)),
              "ticket_id is required");
          assertLocalFailure(
              async,
              () -> client.tickets().changeStatus(invalid, TestSupport.map("state", "closed")),
              () -> client.tickets().changeStatusAsync(
                  invalid, TestSupport.map("state", "closed")),
              "ticket_id is required");
        }
        for (String invalid : new String[] {".", ".."}) {
          assertLocalFailure(
              async,
              () -> client.tickets().messages(invalid),
              () -> client.tickets().messagesAsync(invalid),
              "ticket_id is invalid");
          assertLocalFailure(
              async,
              () -> client.tickets().addNote(invalid, TestSupport.map("body", "Note")),
              () -> client.tickets().addNoteAsync(invalid, TestSupport.map("body", "Note")),
              "ticket_id is invalid");
          assertLocalFailure(
              async,
              () -> client.tickets().assign(invalid, TestSupport.map("assignee_id", 5)),
              () -> client.tickets().assignAsync(invalid, TestSupport.map("assignee_id", 5)),
              "ticket_id is invalid");
          assertLocalFailure(
              async,
              () -> client.tickets().changeStatus(invalid, TestSupport.map("state", "closed")),
              () -> client.tickets().changeStatusAsync(
                  invalid, TestSupport.map("state", "closed")),
              "ticket_id is invalid");
        }
      }
    }
    server.verify(0, anyRequestedFor(anyUrl()));
  }

  @Test
  void privateTicketActivityMapsPagingAuthScopeValidationAndCustomerErrors() throws Exception {
    String pagingPath = "/tickets/7/messages?page=0";
    String notePath = "/tickets/8/messages";
    String assignPath = "/tickets/7/assign";
    String statusPath = "/tickets/9/status";
    String customerPath = "/tickets/10/messages";
    String errorsPath = "/tickets/11/messages";
    String pagingBody = "{\"errors\":[{\"code\":\"invalid_parameters\","
        + "\"message\":\"Invalid ticket pagination\"}]}";
    String authPayload = "{\"email\":\"ada@example.com\",\"body\":\"Note\"}";
    String authBody = "{\"errors\":[{\"code\":\"authentication_failed\","
        + "\"message\":\"Access token is missing in the request\"}]}";
    String assignPayload = "{\"assignee_id\":5}";
    String forbiddenBody = "{\"errors\":[{\"code\":\"action_forbidden\","
        + "\"message\":\"This API key is read only\"}]}";
    String statusPayload = "{\"state\":\"closed\"}";
    String missingBody = "{\"errors\":[{\"code\":\"not_found\",\"field\":\"id\","
        + "\"value\":\"9\",\"message\":\"Couldn't find Ticket\"}]}";
    String blankPayload = "{\"teammate_id\":5,\"body\":\" \"}";
    String validationBody = "{\"errors\":[{\"code\":\"not_valid\",\"field\":\"body\","
        + "\"message\":\"Write a note within the message limit.\"}]}";
    String customerBody = "{\"errors\":[{\"code\":\"use_conversation\","
        + "\"message\":\"Use the conversation for this customer ticket.\"}]}";
    String http200Body = "{\"errors\":[\"Something went wrong.\"]}";
    server.stubFor(get(urlEqualTo(pagingPath))
        .willReturn(aResponse().withStatus(400).withBody(pagingBody)));
    server.stubFor(post(urlEqualTo(notePath))
        .withRequestBody(equalTo(authPayload))
        .willReturn(aResponse().withStatus(401).withBody(authBody)));
    server.stubFor(patch(urlEqualTo(assignPath))
        .withRequestBody(equalTo(assignPayload))
        .willReturn(aResponse().withStatus(403).withBody(forbiddenBody)));
    server.stubFor(patch(urlEqualTo(statusPath))
        .withRequestBody(equalTo(statusPayload))
        .willReturn(aResponse().withStatus(404).withBody(missingBody)));
    server.stubFor(post(urlEqualTo(notePath))
        .withRequestBody(equalTo(blankPayload))
        .willReturn(aResponse().withStatus(422).withBody(validationBody)));
    server.stubFor(get(urlEqualTo(customerPath))
        .willReturn(aResponse().withStatus(422).withBody(customerBody)));
    server.stubFor(get(urlEqualTo(errorsPath))
        .willReturn(aResponse().withStatus(200).withBody(http200Body)));
    try (GistClient client = client();
        GistClient readOnly = client(READ_ONLY, 0, new TestSupport.RecordingPause())) {
      for (boolean async : new boolean[] {false, true}) {
        Map<String, Object> pagingQuery = TestSupport.map("page", 0);
        Throwable pagingFailure = callFailure(
            async,
            () -> client.tickets().messages(7, pagingQuery),
            () -> client.tickets().messagesAsync(7, pagingQuery));
        BadRequestError pagingError =
            assertInstanceOf(BadRequestError.class, pagingFailure);
        assertEquals(Integer.valueOf(400), pagingError.getStatus());
        assertEquals("invalid_parameters", pagingError.getCode());
        assertEquals("Invalid ticket pagination", pagingError.getMessage());

        Map<String, Object> authAttrs = TestSupport.map(
            "email", "ada@example.com", "body", "Note");
        Throwable authFailure = callFailure(
            async,
            () -> client.tickets().addNote(8, authAttrs),
            () -> client.tickets().addNoteAsync(8, authAttrs));
        AuthenticationError authError =
            assertInstanceOf(AuthenticationError.class, authFailure);
        assertEquals(Integer.valueOf(401), authError.getStatus());
        assertEquals("authentication_failed", authError.getCode());
        assertEquals("Access token is missing in the request", authError.getMessage());

        Map<String, Object> assignAttrs = TestSupport.map("assignee_id", 5);
        Throwable forbiddenFailure = callFailure(
            async,
            () -> readOnly.tickets().assign(7, assignAttrs),
            () -> readOnly.tickets().assignAsync(7, assignAttrs));
        PermissionError forbiddenError =
            assertInstanceOf(PermissionError.class, forbiddenFailure);
        assertEquals(Integer.valueOf(403), forbiddenError.getStatus());
        assertEquals("action_forbidden", forbiddenError.getCode());
        assertEquals("This API key is read only", forbiddenError.getMessage());

        Map<String, Object> statusAttrs = TestSupport.map("state", "closed");
        Throwable missingFailure = callFailure(
            async,
            () -> client.tickets().changeStatus(9, statusAttrs),
            () -> client.tickets().changeStatusAsync(9, statusAttrs));
        NotFoundError missingError = assertInstanceOf(NotFoundError.class, missingFailure);
        assertEquals(Integer.valueOf(404), missingError.getStatus());
        assertEquals("not_found", missingError.getCode());
        assertEquals("Couldn't find Ticket", missingError.getMessage());
        assertEquals("id", missingError.getErrors().get(0).get("field").asText());
        assertEquals("9", missingError.getErrors().get(0).get("value").asText());

        Map<String, Object> blankAttrs = TestSupport.map("teammate_id", 5, "body", " ");
        Throwable validationFailure = callFailure(
            async,
            () -> client.tickets().addNote(8, blankAttrs),
            () -> client.tickets().addNoteAsync(8, blankAttrs));
        UnprocessableEntityError validationError =
            assertInstanceOf(UnprocessableEntityError.class, validationFailure);
        assertEquals(Integer.valueOf(422), validationError.getStatus());
        assertEquals("not_valid", validationError.getCode());
        assertEquals("Write a note within the message limit.", validationError.getMessage());
        assertEquals("body", validationError.getErrors().get(0).get("field").asText());

        Throwable customerFailure = callFailure(
            async,
            () -> client.tickets().messages(10),
            () -> client.tickets().messagesAsync(10));
        UnprocessableEntityError customerError =
            assertInstanceOf(UnprocessableEntityError.class, customerFailure);
        assertEquals(Integer.valueOf(422), customerError.getStatus());
        assertEquals("use_conversation", customerError.getCode());
        assertEquals("Use the conversation for this customer ticket.", customerError.getMessage());
        assertEquals(customerBody, customerError.getBody());

        Throwable errorsFailure = callFailure(
            async,
            () -> client.tickets().messages(11),
            () -> client.tickets().messagesAsync(11));
        UnprocessableEntityError errorsError =
            assertInstanceOf(UnprocessableEntityError.class, errorsFailure);
        assertEquals(Integer.valueOf(200), errorsError.getStatus());
        assertEquals("Something went wrong.", errorsError.getMessage());
      }
    }
    server.verify(2, getRequestedFor(urlEqualTo(pagingPath)));
    server.verify(2, postRequestedFor(urlEqualTo(notePath))
        .withRequestBody(equalTo(authPayload)));
    server.verify(2, patchRequestedFor(urlEqualTo(assignPath))
        .withRequestBody(equalTo(assignPayload))
        .withHeader("Authorization", equalTo("Bearer " + READ_ONLY)));
    server.verify(2, patchRequestedFor(urlEqualTo(statusPath))
        .withRequestBody(equalTo(statusPayload)));
    server.verify(2, postRequestedFor(urlEqualTo(notePath))
        .withRequestBody(equalTo(blankPayload)));
    server.verify(2, getRequestedFor(urlEqualTo(customerPath)));
    server.verify(2, getRequestedFor(urlEqualTo(errorsPath)));
    assertNoConversationRequests();
  }

  @Test
  void messagesRetriesTransient503UpToBudget() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      server.resetAll();
      TestSupport.RecordingPause pause = new TestSupport.RecordingPause();
      server.stubFor(get(urlEqualTo("/tickets/7/messages"))
          .willReturn(aResponse().withStatus(503).withBody("{\"errors\":[\"busy\"]}")));
      try (GistClient client = client(TestSupport.TOKEN, 2, pause)) {
        Throwable failure = callFailure(
            async,
            () -> client.tickets().messages(7),
            () -> client.tickets().messagesAsync(7));
        ServerError error = assertInstanceOf(ServerError.class, failure);
        assertEquals(Integer.valueOf(503), error.getStatus());
        assertEquals(2, pause.delays.size());
      }
      server.verify(3, getRequestedFor(urlEqualTo("/tickets/7/messages")));
    }
  }

  @Test
  void privateTicketWritesRetry429WithSameRequest() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      for (String method : new String[] {"addNote", "assign", "changeStatus"}) {
        server.resetAll();
        TestSupport.RecordingPause pause = new TestSupport.RecordingPause();
        String scenario = "private-write-429-" + method + "-" + async;
        if ("addNote".equals(method)) {
          String path = "/tickets/7/messages";
          String payload = "{\"teammate_id\":5,\"body\":\"Retry note\"}";
          server.stubFor(post(urlEqualTo(path))
              .withRequestBody(equalTo(payload))
              .inScenario(scenario)
              .whenScenarioStateIs(STARTED)
              .willSetStateTo("done")
              .willReturn(aResponse().withStatus(429)
                  .withBody("{\"message\":\"Too many requests\"}")));
          server.stubFor(post(urlEqualTo(path))
              .withRequestBody(equalTo(payload))
              .inScenario(scenario)
              .whenScenarioStateIs("done")
              .willReturn(aResponse().withStatus(200)
                  .withBody("{\"message\":" + NOTE + "}")));
          try (GistClient client = client(TestSupport.TOKEN, 2, pause)) {
            Map<String, Object> attrs = TestSupport.map(
                "teammate_id", 5, "body", "Retry note");
            JsonNode note = async
                ? await(client.tickets().addNoteAsync(7, attrs))
                : client.tickets().addNote(7, attrs);
            assertJson(NOTE, note);
          }
          server.verify(2, postRequestedFor(urlEqualTo(path))
              .withRequestBody(equalTo(payload))
              .withHeader("Content-Type", equalTo("application/json")));
        } else if ("assign".equals(method)) {
          String path = "/tickets/8/assign";
          String payload = "{\"assignee_id\":5}";
          server.stubFor(patch(urlEqualTo(path))
              .withRequestBody(equalTo(payload))
              .inScenario(scenario)
              .whenScenarioStateIs(STARTED)
              .willSetStateTo("done")
              .willReturn(aResponse().withStatus(429)
                  .withBody("{\"message\":\"Too many requests\"}")));
          server.stubFor(patch(urlEqualTo(path))
              .withRequestBody(equalTo(payload))
              .inScenario(scenario)
              .whenScenarioStateIs("done")
              .willReturn(aResponse().withStatus(200)
                  .withBody("{\"ticket\":" + TICKET.replace(
                      "\"teammate_assigned_id\":null", "\"teammate_assigned_id\":5") + "}")));
          try (GistClient client = client(TestSupport.TOKEN, 2, pause)) {
            Map<String, Object> attrs = TestSupport.map("assignee_id", 5);
            JsonNode ticket = async
                ? await(client.tickets().assignAsync(8, attrs))
                : client.tickets().assign(8, attrs);
            assertEquals(5, ticket.get("teammate_assigned_id").asInt());
          }
          server.verify(2, patchRequestedFor(urlEqualTo(path))
              .withRequestBody(equalTo(payload))
              .withHeader("Content-Type", equalTo("application/json")));
        } else {
          String path = "/tickets/9/status";
          String payload = "{\"state\":\"closed\"}";
          server.stubFor(patch(urlEqualTo(path))
              .withRequestBody(equalTo(payload))
              .inScenario(scenario)
              .whenScenarioStateIs(STARTED)
              .willSetStateTo("done")
              .willReturn(aResponse().withStatus(429)
                  .withBody("{\"message\":\"Too many requests\"}")));
          server.stubFor(patch(urlEqualTo(path))
              .withRequestBody(equalTo(payload))
              .inScenario(scenario)
              .whenScenarioStateIs("done")
              .willReturn(aResponse().withStatus(200)
                  .withBody("{\"ticket\":" + TICKET.replace(
                      "\"state\":\"open\"", "\"state\":\"closed\"") + "}")));
          try (GistClient client = client(TestSupport.TOKEN, 2, pause)) {
            Map<String, Object> attrs = TestSupport.map("state", "closed");
            JsonNode ticket = async
                ? await(client.tickets().changeStatusAsync(9, attrs))
                : client.tickets().changeStatus(9, attrs);
            assertEquals("closed", ticket.get("state").asText());
          }
          server.verify(2, patchRequestedFor(urlEqualTo(path))
              .withRequestBody(equalTo(payload))
              .withHeader("Content-Type", equalTo("application/json")));
        }
        assertEquals(1, pause.delays.size());
        assertEquals(Duration.ofSeconds(1), pause.delays.get(0));
      }
    }
  }

  @Test
  void privateTicketWritesDoNotRetry503WithRetriesEnabled() throws Exception {
    String notePath = "/tickets/7/messages";
    String notePayload = "{\"teammate_id\":5,\"body\":\"Unavailable\"}";
    String assignPath = "/tickets/8/assign";
    String assignPayload = "{\"assignee_id\":5}";
    String statusPath = "/tickets/9/status";
    String statusPayload = "{\"state\":\"closed\"}";
    String unavailable = "{\"status\":\"error\",\"errors\":\"Unavailable\"}";
    server.stubFor(post(urlEqualTo(notePath))
        .withRequestBody(equalTo(notePayload))
        .willReturn(aResponse().withStatus(503).withBody(unavailable)));
    server.stubFor(patch(urlEqualTo(assignPath))
        .withRequestBody(equalTo(assignPayload))
        .willReturn(aResponse().withStatus(503).withBody(unavailable)));
    server.stubFor(patch(urlEqualTo(statusPath))
        .withRequestBody(equalTo(statusPayload))
        .willReturn(aResponse().withStatus(503).withBody(unavailable)));
    for (boolean async : new boolean[] {false, true}) {
      TestSupport.RecordingPause pause = new TestSupport.RecordingPause();
      try (GistClient client = client(TestSupport.TOKEN, 2, pause)) {
        Map<String, Object> noteAttrs = TestSupport.map(
            "teammate_id", 5, "body", "Unavailable");
        Throwable noteFailure = callFailure(
            async,
            () -> client.tickets().addNote(7, noteAttrs),
            () -> client.tickets().addNoteAsync(7, noteAttrs));
        ServerError noteError = assertInstanceOf(ServerError.class, noteFailure);
        assertEquals(Integer.valueOf(503), noteError.getStatus());
        assertEquals("Unavailable", noteError.getMessage());

        Map<String, Object> assignAttrs = TestSupport.map("assignee_id", 5);
        Throwable assignFailure = callFailure(
            async,
            () -> client.tickets().assign(8, assignAttrs),
            () -> client.tickets().assignAsync(8, assignAttrs));
        ServerError assignError = assertInstanceOf(ServerError.class, assignFailure);
        assertEquals(Integer.valueOf(503), assignError.getStatus());
        assertEquals("Unavailable", assignError.getMessage());

        Map<String, Object> statusAttrs = TestSupport.map("state", "closed");
        Throwable statusFailure = callFailure(
            async,
            () -> client.tickets().changeStatus(9, statusAttrs),
            () -> client.tickets().changeStatusAsync(9, statusAttrs));
        ServerError statusError = assertInstanceOf(ServerError.class, statusFailure);
        assertEquals(Integer.valueOf(503), statusError.getStatus());
        assertEquals("Unavailable", statusError.getMessage());
        assertTrue(pause.delays.isEmpty());
      }
    }
    server.verify(2, postRequestedFor(urlEqualTo(notePath))
        .withRequestBody(equalTo(notePayload)));
    server.verify(2, patchRequestedFor(urlEqualTo(assignPath))
        .withRequestBody(equalTo(assignPayload)));
    server.verify(2, patchRequestedFor(urlEqualTo(statusPath))
        .withRequestBody(equalTo(statusPayload)));
  }

  @Test
  void lostPrivateTicketWriteResponsesMakeOneAttemptWithRetriesEnabled() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      for (String method : new String[] {"addNote", "assign", "changeStatus"}) {
        TestSupport.RecordingPause pause = new TestSupport.RecordingPause();
        try (LocalHttpFixture fixture = LocalHttpFixture.closeWithoutResponse()) {
          try (GistClient client =
              TestSupport.clientBuilder(fixture.baseUrl(), 2, pause).build()) {
            Throwable failure;
            String expectedPrefix;
            if ("addNote".equals(method)) {
              Map<String, Object> attrs = TestSupport.map(
                  "teammate_id", 5, "body", "Lost");
              failure = callFailure(
                  async,
                  () -> client.tickets().addNote(7, attrs),
                  () -> client.tickets().addNoteAsync(7, attrs));
              expectedPrefix = "POST /tickets/7/messages ";
            } else if ("assign".equals(method)) {
              Map<String, Object> attrs = TestSupport.map("assignee_id", 5);
              failure = callFailure(
                  async,
                  () -> client.tickets().assign(8, attrs),
                  () -> client.tickets().assignAsync(8, attrs));
              expectedPrefix = "PATCH /tickets/8/assign ";
            } else {
              Map<String, Object> attrs = TestSupport.map("state", "closed");
              failure = callFailure(
                  async,
                  () -> client.tickets().changeStatus(9, attrs),
                  () -> client.tickets().changeStatusAsync(9, attrs));
              expectedPrefix = "PATCH /tickets/9/status ";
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
  }
}
