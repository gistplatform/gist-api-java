package com.getgist.api;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.anyRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.anyUrl;
import static com.github.tomakehurst.wiremock.client.WireMock.delete;
import static com.github.tomakehurst.wiremock.client.WireMock.deleteRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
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

/**
 * Ticket linking, sharing and deletion: link, unlink, share and delete internal tickets, cases
 * RES-355 through RES-362, sync and async.
 */
@ExtendWith(ExecutedCaseTracker.class)
class TicketsLinkingTest {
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

  private static String ticket(int id, Integer linkedConversationId, boolean shared) {
    return "{\"id\":" + id + ",\"number\":" + (40 + id) + ",\"kind\":\"internal\","
        + "\"title\":\"Refund escalation\",\"description\":null,"
        + "\"linked_conversation_id\":"
        + (linkedConversationId == null ? "null" : linkedConversationId)
        + ",\"shared\":" + shared + ",\"future_field\":\"preserved\"}";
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

  private static void assertNoConversationRequests() {
    server.verify(0, anyRequestedFor(urlMatching("/conversations/.*")));
  }

  @Test
  @Tag("RES-355")
  void linkPostsConversationAndActorAndUnwrapsTicketEnvelope() throws Exception {
    String path = "/tickets/7/link";
    String payload = "{\"conversation_id\":42,\"from\":{\"type\":\"bot\"}}";
    String linked = ticket(7, 42, false);
    server.stubFor(post(urlEqualTo(path))
        .withRequestBody(equalTo(payload))
        .willReturn(aResponse().withStatus(200)
            .withBody("{\"ticket\":" + linked + ",\"extra\":\"ignored\"}")));
    Map<String, Object> attrs = TestSupport.map(
        "conversation_id", 42, "from", TestSupport.map("type", "bot"));
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        JsonNode result = async
            ? await(client.tickets().linkAsync(7, attrs))
            : client.tickets().link(7, attrs);
        assertJson(linked, result);
        assertNull(result.get("ticket"));
        assertNull(result.get("extra"));
        assertEquals(42, result.get("linked_conversation_id").asInt());
        assertEquals("preserved", result.get("future_field").asText());
      }
    }
    assertEquals(2, attrs.size());
    server.verify(2, postRequestedFor(urlEqualTo(path))
        .withRequestBody(equalTo(payload))
        .withHeader("Authorization", equalTo("Bearer tok"))
        .withHeader("Content-Type", equalTo("application/json")));
    assertNoQuery(path);
    assertNoConversationRequests();
  }

  @Test
  @Tag("RES-356")
  void linkRejectsConversationWithDifferentContact() throws Exception {
    String path = "/tickets/7/link";
    String payload = "{\"conversation_id\":43}";
    String errorBody = "{\"errors\":[{\"code\":\"other_contact\","
        + "\"message\":\"Choose a conversation with the same contact.\"}]}";
    server.stubFor(post(urlEqualTo(path))
        .withRequestBody(equalTo(payload))
        .willReturn(aResponse().withStatus(422).withBody(errorBody)));
    Map<String, Object> attrs = TestSupport.map("conversation_id", 43);
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        Throwable failure = callFailure(
            async,
            () -> client.tickets().link(7, attrs),
            () -> client.tickets().linkAsync(7, attrs));
        UnprocessableEntityError error =
            assertInstanceOf(UnprocessableEntityError.class, failure);
        assertEquals(Integer.valueOf(422), error.getStatus());
        assertEquals("other_contact", error.getCode());
        assertEquals("Choose a conversation with the same contact.", error.getMessage());
        assertEquals(errorBody, error.getBody());
      }
    }
    server.verify(2, postRequestedFor(urlEqualTo(path))
        .withRequestBody(equalTo(payload))
        .withHeader("Content-Type", equalTo("application/json")));
    assertNoQuery(path);
    assertNoConversationRequests();
  }

  @Test
  @Tag("RES-357")
  void unlinkSendsConversationAndActorInDeleteJsonBodyAndUnwrapsTicketEnvelope()
      throws Exception {
    String path = "/tickets/7/link";
    String payload = "{\"conversation_id\":42,\"teammate_id\":5}";
    String unlinked = ticket(7, null, false);
    server.stubFor(delete(urlEqualTo(path))
        .withRequestBody(equalTo(payload))
        .willReturn(aResponse().withStatus(200)
            .withBody("{\"ticket\":" + unlinked + ",\"extra\":\"ignored\"}")));
    Map<String, Object> attrs = TestSupport.map("conversation_id", 42, "teammate_id", 5);
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        JsonNode result = async
            ? await(client.tickets().unlinkAsync(7, attrs))
            : client.tickets().unlink(7, attrs);
        assertJson(unlinked, result);
        assertNull(result.get("ticket"));
        assertNull(result.get("extra"));
        assertTrue(result.get("linked_conversation_id").isNull());
        assertEquals("preserved", result.get("future_field").asText());
      }
    }
    server.verify(2, deleteRequestedFor(urlEqualTo(path))
        .withRequestBody(equalTo(payload))
        .withHeader("Authorization", equalTo("Bearer tok"))
        .withHeader("Content-Type", equalTo("application/json")));
    assertNoQuery(path);
    assertNoConversationRequests();
  }

  @Test
  @Tag("RES-358")
  void unlinkKeepsConversationIdOutOfQueryAndSurfacesSharedTicketRefusal() throws Exception {
    String path = "/tickets/8/link";
    String sharedPath = "/tickets/9/link";
    String payload = "{\"conversation_id\":42}";
    String unlinked = ticket(8, null, false);
    String errorBody = "{\"errors\":[{\"code\":\"shared\","
        + "\"message\":\"A shared ticket cannot be unlinked or moved.\"}]}";
    server.stubFor(delete(urlEqualTo(path))
        .withRequestBody(equalTo(payload))
        .willReturn(aResponse().withStatus(200)
            .withBody("{\"ticket\":" + unlinked + "}")));
    server.stubFor(delete(urlEqualTo(sharedPath))
        .withRequestBody(equalTo(payload))
        .willReturn(aResponse().withStatus(422).withBody(errorBody)));
    Map<String, Object> attrs = TestSupport.map("conversation_id", 42);
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        JsonNode result = async
            ? await(client.tickets().unlinkAsync(8, attrs))
            : client.tickets().unlink(8, attrs);
        assertJson(unlinked, result);
        assertTrue(result.get("linked_conversation_id").isNull());

        Throwable failure = callFailure(
            async,
            () -> client.tickets().unlink(9, attrs),
            () -> client.tickets().unlinkAsync(9, attrs));
        UnprocessableEntityError error =
            assertInstanceOf(UnprocessableEntityError.class, failure);
        assertEquals(Integer.valueOf(422), error.getStatus());
        assertEquals("shared", error.getCode());
        assertEquals("A shared ticket cannot be unlinked or moved.", error.getMessage());
        assertEquals(errorBody, error.getBody());
      }
    }
    for (String endpoint : new String[] {path, sharedPath}) {
      List<LoggedRequest> requests =
          server.findAll(deleteRequestedFor(urlEqualTo(endpoint)));
      assertEquals(2, requests.size());
      for (LoggedRequest request : requests) {
        assertFalse(request.getUrl().contains("?"));
        assertEquals(payload, request.getBodyAsString());
        assertEquals("application/json", request.getHeader("Content-Type"));
        assertEquals("Bearer tok", request.getHeader("Authorization"));
      }
      assertNoQuery(endpoint);
    }
    assertNoConversationRequests();
  }

  @Test
  @Tag("RES-359")
  void shareSharesTicketWithOptionalActorAndUnwrapsTicketEnvelope() throws Exception {
    String path = "/tickets/7/share";
    String payload = "{\"from\":{\"type\":\"bot\"}}";
    String shared = ticket(7, 42, true);
    server.stubFor(post(urlEqualTo(path))
        .withRequestBody(equalTo(payload))
        .willReturn(aResponse().withStatus(200)
            .withBody("{\"ticket\":" + shared + ",\"extra\":\"ignored\"}")));
    Map<String, Object> attrs = TestSupport.map(
        "from", TestSupport.map("type", "bot"));
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        JsonNode result = async
            ? await(client.tickets().shareAsync(7, attrs))
            : client.tickets().share(7, attrs);
        assertJson(shared, result);
        assertNull(result.get("ticket"));
        assertNull(result.get("extra"));
        assertTrue(result.get("shared").asBoolean());
        assertEquals(42, result.get("linked_conversation_id").asInt());
      }
    }
    server.verify(2, postRequestedFor(urlEqualTo(path))
        .withRequestBody(equalTo(payload))
        .withHeader("Authorization", equalTo("Bearer tok"))
        .withHeader("Content-Type", equalTo("application/json")));
    assertNoQuery(path);
  }

  @Test
  @Tag("RES-360")
  void shareAllowsOmittedActorAttrsAndSurfacesSharedTicketRefusal() throws Exception {
    String path = "/tickets/8/share";
    String refusedPath = "/tickets/7/share";
    String shared = ticket(8, 42, true);
    String errorBody = "{\"errors\":[{\"code\":\"already_shared\","
        + "\"message\":\"This conversation already shares a ticket.\"}]}";
    server.stubFor(post(urlEqualTo(path))
        .withRequestBody(equalTo("{}"))
        .willReturn(aResponse().withStatus(200)
            .withBody("{\"ticket\":" + shared + "}")));
    server.stubFor(post(urlEqualTo(refusedPath))
        .withRequestBody(equalTo("{}"))
        .willReturn(aResponse().withStatus(422).withBody(errorBody)));
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        JsonNode result = async
            ? await(client.tickets().shareAsync(8))
            : client.tickets().share(8);
        assertJson(shared, result);
        assertTrue(result.get("shared").asBoolean());

        Throwable failure = callFailure(
            async,
            () -> client.tickets().share(7),
            () -> client.tickets().shareAsync(7));
        UnprocessableEntityError error =
            assertInstanceOf(UnprocessableEntityError.class, failure);
        assertEquals(Integer.valueOf(422), error.getStatus());
        assertEquals("already_shared", error.getCode());
        assertEquals("This conversation already shares a ticket.", error.getMessage());
        assertEquals(errorBody, error.getBody());
      }
    }
    server.verify(2, postRequestedFor(urlEqualTo(path))
        .withRequestBody(equalTo("{}"))
        .withHeader("Content-Type", equalTo("application/json")));
    server.verify(2, postRequestedFor(urlEqualTo(refusedPath))
        .withRequestBody(equalTo("{}"))
        .withHeader("Content-Type", equalTo("application/json")));
    assertNoQuery(path);
    assertNoQuery(refusedPath);
  }

  @Test
  @Tag("RES-361")
  void deleteSendsNoBodyAndReturnsDeletedTicket() throws Exception {
    String path = "/tickets/7";
    String deleted = ticket(7, null, false).replace(
        "\"title\":\"Refund escalation\"", "\"title\":\"Deleted ticket\"");
    server.stubFor(delete(urlEqualTo(path))
        .willReturn(aResponse().withStatus(200)
            .withBody("{\"ticket\":" + deleted + ",\"extra\":\"ignored\"}")));
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        JsonNode result = async
            ? await(client.tickets().deleteAsync(7))
            : client.tickets().delete(7);
        assertJson(deleted, result);
        assertNull(result.get("ticket"));
        assertNull(result.get("extra"));
        assertEquals(7, result.get("id").asInt());
        assertEquals("Deleted ticket", result.get("title").asText());
      }
    }
    List<LoggedRequest> requests =
        server.findAll(deleteRequestedFor(urlEqualTo(path)));
    assertEquals(2, requests.size());
    for (LoggedRequest request : requests) {
      assertEquals(path, request.getUrl());
      assertEquals("", request.getBodyAsString());
      assertFalse(request.containsHeader("Content-Type"));
      assertEquals("Bearer tok", request.getHeader("Authorization"));
      assertEquals("application/json", request.getHeader("Accept"));
    }
    assertNoQuery(path);
  }

  @Test
  @Tag("RES-362")
  void deleteAcceptsActorBodyAndNeverReplaysDeleteAfterLostResponse() throws Exception {
    String path = "/tickets/7";
    String payload = "{\"from\":{\"type\":\"bot\"}}";
    String deleted = ticket(7, null, false).replace(
        "\"title\":\"Refund escalation\"", "\"title\":\"Deleted\"");
    server.stubFor(delete(urlEqualTo(path))
        .withRequestBody(equalTo(payload))
        .willReturn(aResponse().withStatus(200)
            .withBody("{\"ticket\":" + deleted + "}")));
    Map<String, Object> attrs = TestSupport.map(
        "from", TestSupport.map("type", "bot"));
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        JsonNode result = async
            ? await(client.tickets().deleteAsync(7, attrs))
            : client.tickets().delete(7, attrs);
        assertJson(deleted, result);
        assertEquals(7, result.get("id").asInt());
        assertEquals("Deleted", result.get("title").asText());
      }
    }
    server.verify(2, deleteRequestedFor(urlEqualTo(path))
        .withRequestBody(equalTo(payload))
        .withHeader("Authorization", equalTo("Bearer tok"))
        .withHeader("Content-Type", equalTo("application/json")));
    assertNoQuery(path);

    for (boolean async : new boolean[] {false, true}) {
      TestSupport.RecordingPause pause = new TestSupport.RecordingPause();
      try (LocalHttpFixture fixture = LocalHttpFixture.closeWithoutResponse();
          GistClient retrying =
              TestSupport.clientBuilder(fixture.baseUrl(), 2, pause).build()) {
        Throwable failure = callFailure(
            async,
            () -> retrying.tickets().delete(8),
            () -> retrying.tickets().deleteAsync(8));
        ConnectionError error = assertInstanceOf(ConnectionError.class, failure);
        assertNotNull(error.getCause());
        assertEquals(1, fixture.connectionCount());
        assertEquals(1, fixture.requests().size());
        assertTrue(fixture.requests().get(0).startsWith("DELETE /tickets/8 "));
        assertTrue(pause.delays.isEmpty());
      }
    }
  }

  @Test
  void rejectsInvalidTicketIdsBeforeIoForBothModes() throws Exception {
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        for (Object invalid : new Object[] {null, "", " "}) {
          Map<String, Object> attrs = TestSupport.map("conversation_id", 42);
          assertLocalFailure(
              async,
              () -> client.tickets().link(invalid, attrs),
              () -> client.tickets().linkAsync(invalid, attrs),
              "ticket_id is required");
          assertLocalFailure(
              async,
              () -> client.tickets().unlink(invalid, attrs),
              () -> client.tickets().unlinkAsync(invalid, attrs),
              "ticket_id is required");
          assertLocalFailure(
              async,
              () -> client.tickets().share(invalid),
              () -> client.tickets().shareAsync(invalid),
              "ticket_id is required");
          assertLocalFailure(
              async,
              () -> client.tickets().share(invalid, TestSupport.map("email", "ada@example.com")),
              () -> client.tickets().shareAsync(
                  invalid, TestSupport.map("email", "ada@example.com")),
              "ticket_id is required");
          assertLocalFailure(
              async,
              () -> client.tickets().delete(invalid),
              () -> client.tickets().deleteAsync(invalid),
              "id is required");
          assertLocalFailure(
              async,
              () -> client.tickets().delete(invalid, TestSupport.map("email", "ada@example.com")),
              () -> client.tickets().deleteAsync(
                  invalid, TestSupport.map("email", "ada@example.com")),
              "id is required");
        }
        for (String invalid : new String[] {".", ".."}) {
          Map<String, Object> attrs = TestSupport.map("conversation_id", 42);
          assertLocalFailure(
              async,
              () -> client.tickets().link(invalid, attrs),
              () -> client.tickets().linkAsync(invalid, attrs),
              "ticket_id is invalid");
          assertLocalFailure(
              async,
              () -> client.tickets().unlink(invalid, attrs),
              () -> client.tickets().unlinkAsync(invalid, attrs),
              "ticket_id is invalid");
          assertLocalFailure(
              async,
              () -> client.tickets().share(invalid),
              () -> client.tickets().shareAsync(invalid),
              "ticket_id is invalid");
          assertLocalFailure(
              async,
              () -> client.tickets().delete(invalid),
              () -> client.tickets().deleteAsync(invalid),
              "id is invalid");
        }
      }
    }
    server.verify(0, anyRequestedFor(anyUrl()));
  }

  @Test
  void ticketLinkWritesMapBodyAuthPermissionUnavailableAndCustomerErrors() throws Exception {
    String unlinkPath = "/tickets/7/link";
    String linkPath = "/tickets/8/link";
    String sharePath = "/tickets/9/share";
    String deletePath = "/tickets/10";
    String customerPath = "/tickets/11/link";
    String bodyError = "{\"errors\":[{\"code\":\"invalid_parameters\","
        + "\"message\":\"Provide conversation_id in the JSON body.\"}]}";
    String authError = "{\"errors\":[{\"code\":\"authentication_failed\","
        + "\"message\":\"Access token is missing in the request\"}]}";
    String forbiddenBody = "{\"errors\":[{\"code\":\"action_forbidden\","
        + "\"message\":\"This API key is read only\"}]}";
    String missingBody = "{\"errors\":[{\"code\":\"not_found\",\"field\":\"id\","
        + "\"value\":\"10\",\"message\":\"Couldn't find Ticket\"}]}";
    String customerBody = "{\"errors\":[{\"code\":\"use_conversation\","
        + "\"message\":\"Use the conversation for this customer ticket.\"}]}";
    server.stubFor(delete(urlEqualTo(unlinkPath))
        .withRequestBody(equalTo("{\"conversation_id\":42}"))
        .willReturn(aResponse().withStatus(400).withBody(bodyError)));
    server.stubFor(post(urlEqualTo(linkPath))
        .withRequestBody(equalTo("{\"conversation_id\":42}"))
        .willReturn(aResponse().withStatus(401).withBody(authError)));
    server.stubFor(post(urlEqualTo(sharePath))
        .withRequestBody(equalTo("{}"))
        .willReturn(aResponse().withStatus(403).withBody(forbiddenBody)));
    server.stubFor(delete(urlEqualTo(deletePath))
        .willReturn(aResponse().withStatus(404).withBody(missingBody)));
    server.stubFor(post(urlEqualTo(customerPath))
        .withRequestBody(equalTo("{\"conversation_id\":43}"))
        .willReturn(aResponse().withStatus(422).withBody(customerBody)));
    try (GistClient client = client();
        GistClient readOnly = client(READ_ONLY, 0, new TestSupport.RecordingPause())) {
      for (boolean async : new boolean[] {false, true}) {
        Map<String, Object> conversationAttrs = TestSupport.map("conversation_id", 42);
        Throwable bodyFailure = callFailure(
            async,
            () -> client.tickets().unlink(7, conversationAttrs),
            () -> client.tickets().unlinkAsync(7, conversationAttrs));
        BadRequestError bodyErrorResult =
            assertInstanceOf(BadRequestError.class, bodyFailure);
        assertEquals(Integer.valueOf(400), bodyErrorResult.getStatus());
        assertEquals("invalid_parameters", bodyErrorResult.getCode());
        assertEquals("Provide conversation_id in the JSON body.", bodyErrorResult.getMessage());

        Throwable authFailure = callFailure(
            async,
            () -> client.tickets().link(8, conversationAttrs),
            () -> client.tickets().linkAsync(8, conversationAttrs));
        AuthenticationError authErrorResult =
            assertInstanceOf(AuthenticationError.class, authFailure);
        assertEquals(Integer.valueOf(401), authErrorResult.getStatus());
        assertEquals("authentication_failed", authErrorResult.getCode());
        assertEquals("Access token is missing in the request", authErrorResult.getMessage());

        Throwable forbiddenFailure = callFailure(
            async,
            () -> readOnly.tickets().share(9),
            () -> readOnly.tickets().shareAsync(9));
        PermissionError forbiddenResult =
            assertInstanceOf(PermissionError.class, forbiddenFailure);
        assertEquals(Integer.valueOf(403), forbiddenResult.getStatus());
        assertEquals("action_forbidden", forbiddenResult.getCode());
        assertEquals("This API key is read only", forbiddenResult.getMessage());

        Throwable missingFailure = callFailure(
            async,
            () -> client.tickets().delete(10),
            () -> client.tickets().deleteAsync(10));
        NotFoundError missingError = assertInstanceOf(NotFoundError.class, missingFailure);
        assertEquals(Integer.valueOf(404), missingError.getStatus());
        assertEquals("not_found", missingError.getCode());
        assertEquals("Couldn't find Ticket", missingError.getMessage());
        assertEquals("id", missingError.getErrors().get(0).get("field").asText());
        assertEquals("10", missingError.getErrors().get(0).get("value").asText());

        Map<String, Object> customerAttrs = TestSupport.map("conversation_id", 43);
        Throwable customerFailure = callFailure(
            async,
            () -> client.tickets().link(11, customerAttrs),
            () -> client.tickets().linkAsync(11, customerAttrs));
        UnprocessableEntityError customerError =
            assertInstanceOf(UnprocessableEntityError.class, customerFailure);
        assertEquals(Integer.valueOf(422), customerError.getStatus());
        assertEquals("use_conversation", customerError.getCode());
        assertEquals("Use the conversation for this customer ticket.", customerError.getMessage());
        assertEquals(customerBody, customerError.getBody());
      }
    }
    server.verify(2, deleteRequestedFor(urlEqualTo(unlinkPath))
        .withRequestBody(equalTo("{\"conversation_id\":42}")));
    server.verify(2, postRequestedFor(urlEqualTo(linkPath))
        .withRequestBody(equalTo("{\"conversation_id\":42}")));
    server.verify(2, postRequestedFor(urlEqualTo(sharePath))
        .withRequestBody(equalTo("{}"))
        .withHeader("Authorization", equalTo("Bearer " + READ_ONLY)));
    server.verify(2, deleteRequestedFor(urlEqualTo(deletePath)));
    server.verify(2, postRequestedFor(urlEqualTo(customerPath))
        .withRequestBody(equalTo("{\"conversation_id\":43}")));
    assertNoConversationRequests();
  }

  @Test
  void preservesActorShapesLiterallyOnAllFourRoutes() throws Exception {
    String linked = ticket(7, 42, false);
    String unlinked = ticket(8, null, false);
    String shared = ticket(9, 42, true);
    String deleted = ticket(10, null, false);
    String linkPayload = "{\"email\":\"ada@example.com\",\"conversation_id\":42}";
    String unlinkPayload = "{\"conversation_id\":42,\"from\":{\"type\":\"bot\"}}";
    String sharePayload =
        "{\"from\":{\"type\":\"teammate\",\"teammate_id\":5}}";
    String deletePayload = "{\"teammate_id\":5}";
    server.stubFor(post(urlEqualTo("/tickets/7/link"))
        .withRequestBody(equalTo(linkPayload))
        .willReturn(aResponse().withStatus(200)
            .withBody("{\"ticket\":" + linked + "}")));
    server.stubFor(delete(urlEqualTo("/tickets/8/link"))
        .withRequestBody(equalTo(unlinkPayload))
        .willReturn(aResponse().withStatus(200)
            .withBody("{\"ticket\":" + unlinked + "}")));
    server.stubFor(post(urlEqualTo("/tickets/9/share"))
        .withRequestBody(equalTo(sharePayload))
        .willReturn(aResponse().withStatus(200)
            .withBody("{\"ticket\":" + shared + "}")));
    server.stubFor(delete(urlEqualTo("/tickets/10"))
        .withRequestBody(equalTo(deletePayload))
        .willReturn(aResponse().withStatus(200)
            .withBody("{\"ticket\":" + deleted + "}")));
    Map<String, Object> linkAttrs = TestSupport.map(
        "email", "ada@example.com", "conversation_id", 42);
    Map<String, Object> unlinkAttrs = TestSupport.map(
        "conversation_id", 42, "from", TestSupport.map("type", "bot"));
    Map<String, Object> shareAttrs = TestSupport.map(
        "from", TestSupport.map("type", "teammate", "teammate_id", 5));
    Map<String, Object> deleteAttrs = TestSupport.map("teammate_id", 5);
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        JsonNode linkResult = async
            ? await(client.tickets().linkAsync(7, linkAttrs))
            : client.tickets().link(7, linkAttrs);
        assertJson(linked, linkResult);
        JsonNode unlinkResult = async
            ? await(client.tickets().unlinkAsync(8, unlinkAttrs))
            : client.tickets().unlink(8, unlinkAttrs);
        assertJson(unlinked, unlinkResult);
        JsonNode shareResult = async
            ? await(client.tickets().shareAsync(9, shareAttrs))
            : client.tickets().share(9, shareAttrs);
        assertJson(shared, shareResult);
        JsonNode deleteResult = async
            ? await(client.tickets().deleteAsync(10, deleteAttrs))
            : client.tickets().delete(10, deleteAttrs);
        assertJson(deleted, deleteResult);
      }
    }
    server.verify(2, postRequestedFor(urlEqualTo("/tickets/7/link"))
        .withRequestBody(equalTo(linkPayload))
        .withHeader("Content-Type", equalTo("application/json")));
    server.verify(2, deleteRequestedFor(urlEqualTo("/tickets/8/link"))
        .withRequestBody(equalTo(unlinkPayload))
        .withHeader("Content-Type", equalTo("application/json")));
    server.verify(2, postRequestedFor(urlEqualTo("/tickets/9/share"))
        .withRequestBody(equalTo(sharePayload))
        .withHeader("Content-Type", equalTo("application/json")));
    server.verify(2, deleteRequestedFor(urlEqualTo("/tickets/10"))
        .withRequestBody(equalTo(deletePayload))
        .withHeader("Content-Type", equalTo("application/json")));
  }

  @Test
  void ticketLinkWritesRetry429WithSameRequest() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      for (String method : new String[] {"link", "unlink", "share", "delete"}) {
        server.resetAll();
        TestSupport.RecordingPause pause = new TestSupport.RecordingPause();
        String scenario = "ticket-link-write-429-" + method + "-" + async;
        if ("link".equals(method)) {
          String path = "/tickets/7/link";
          String payload = "{\"conversation_id\":42}";
          String linked = ticket(7, 42, false);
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
                  .withBody("{\"ticket\":" + linked + "}")));
          try (GistClient client = client(TestSupport.TOKEN, 2, pause)) {
            Map<String, Object> attrs = TestSupport.map("conversation_id", 42);
            JsonNode result = async
                ? await(client.tickets().linkAsync(7, attrs))
                : client.tickets().link(7, attrs);
            assertJson(linked, result);
          }
          server.verify(2, postRequestedFor(urlEqualTo(path))
              .withRequestBody(equalTo(payload))
              .withHeader("Content-Type", equalTo("application/json")));
        } else if ("unlink".equals(method)) {
          String path = "/tickets/8/link";
          String payload = "{\"conversation_id\":42}";
          String unlinked = ticket(8, null, false);
          server.stubFor(delete(urlEqualTo(path))
              .withRequestBody(equalTo(payload))
              .inScenario(scenario)
              .whenScenarioStateIs(STARTED)
              .willSetStateTo("done")
              .willReturn(aResponse().withStatus(429)
                  .withBody("{\"message\":\"Too many requests\"}")));
          server.stubFor(delete(urlEqualTo(path))
              .withRequestBody(equalTo(payload))
              .inScenario(scenario)
              .whenScenarioStateIs("done")
              .willReturn(aResponse().withStatus(200)
                  .withBody("{\"ticket\":" + unlinked + "}")));
          try (GistClient client = client(TestSupport.TOKEN, 2, pause)) {
            Map<String, Object> attrs = TestSupport.map("conversation_id", 42);
            JsonNode result = async
                ? await(client.tickets().unlinkAsync(8, attrs))
                : client.tickets().unlink(8, attrs);
            assertJson(unlinked, result);
          }
          server.verify(2, deleteRequestedFor(urlEqualTo(path))
              .withRequestBody(equalTo(payload))
              .withHeader("Content-Type", equalTo("application/json")));
        } else if ("share".equals(method)) {
          String path = "/tickets/9/share";
          String shared = ticket(9, 42, true);
          server.stubFor(post(urlEqualTo(path))
              .withRequestBody(equalTo("{}"))
              .inScenario(scenario)
              .whenScenarioStateIs(STARTED)
              .willSetStateTo("done")
              .willReturn(aResponse().withStatus(429)
                  .withBody("{\"message\":\"Too many requests\"}")));
          server.stubFor(post(urlEqualTo(path))
              .withRequestBody(equalTo("{}"))
              .inScenario(scenario)
              .whenScenarioStateIs("done")
              .willReturn(aResponse().withStatus(200)
                  .withBody("{\"ticket\":" + shared + "}")));
          try (GistClient client = client(TestSupport.TOKEN, 2, pause)) {
            JsonNode result = async
                ? await(client.tickets().shareAsync(9))
                : client.tickets().share(9);
            assertJson(shared, result);
          }
          server.verify(2, postRequestedFor(urlEqualTo(path))
              .withRequestBody(equalTo("{}"))
              .withHeader("Content-Type", equalTo("application/json")));
        } else {
          String path = "/tickets/10";
          String deleted = ticket(10, null, false);
          server.stubFor(delete(urlEqualTo(path))
              .inScenario(scenario)
              .whenScenarioStateIs(STARTED)
              .willSetStateTo("done")
              .willReturn(aResponse().withStatus(429)
                  .withBody("{\"message\":\"Too many requests\"}")));
          server.stubFor(delete(urlEqualTo(path))
              .inScenario(scenario)
              .whenScenarioStateIs("done")
              .willReturn(aResponse().withStatus(200)
                  .withBody("{\"ticket\":" + deleted + "}")));
          try (GistClient client = client(TestSupport.TOKEN, 2, pause)) {
            JsonNode result = async
                ? await(client.tickets().deleteAsync(10))
                : client.tickets().delete(10);
            assertJson(deleted, result);
          }
          server.verify(2, deleteRequestedFor(urlEqualTo(path)));
        }
        assertEquals(1, pause.delays.size());
        assertEquals(Duration.ofSeconds(1), pause.delays.get(0));
      }
    }
  }

  @Test
  void ticketLinkWritesDoNotRetry503WithRetriesEnabled() throws Exception {
    String linkPath = "/tickets/7/link";
    String unlinkPath = "/tickets/8/link";
    String sharePath = "/tickets/9/share";
    String deletePath = "/tickets/10";
    String unavailable = "{\"status\":\"error\",\"errors\":\"Unavailable\"}";
    server.stubFor(post(urlEqualTo(linkPath))
        .withRequestBody(equalTo("{\"conversation_id\":42}"))
        .willReturn(aResponse().withStatus(503).withBody(unavailable)));
    server.stubFor(delete(urlEqualTo(unlinkPath))
        .withRequestBody(equalTo("{\"conversation_id\":42}"))
        .willReturn(aResponse().withStatus(503).withBody(unavailable)));
    server.stubFor(post(urlEqualTo(sharePath))
        .withRequestBody(equalTo("{}"))
        .willReturn(aResponse().withStatus(503).withBody(unavailable)));
    server.stubFor(delete(urlEqualTo(deletePath))
        .willReturn(aResponse().withStatus(503).withBody(unavailable)));
    for (boolean async : new boolean[] {false, true}) {
      TestSupport.RecordingPause pause = new TestSupport.RecordingPause();
      try (GistClient client = client(TestSupport.TOKEN, 2, pause)) {
        Map<String, Object> conversationAttrs = TestSupport.map("conversation_id", 42);
        Throwable linkFailure = callFailure(
            async,
            () -> client.tickets().link(7, conversationAttrs),
            () -> client.tickets().linkAsync(7, conversationAttrs));
        ServerError linkError = assertInstanceOf(ServerError.class, linkFailure);
        assertEquals(Integer.valueOf(503), linkError.getStatus());
        assertEquals("Unavailable", linkError.getMessage());

        Throwable unlinkFailure = callFailure(
            async,
            () -> client.tickets().unlink(8, conversationAttrs),
            () -> client.tickets().unlinkAsync(8, conversationAttrs));
        ServerError unlinkError = assertInstanceOf(ServerError.class, unlinkFailure);
        assertEquals(Integer.valueOf(503), unlinkError.getStatus());
        assertEquals("Unavailable", unlinkError.getMessage());

        Throwable shareFailure = callFailure(
            async,
            () -> client.tickets().share(9),
            () -> client.tickets().shareAsync(9));
        ServerError shareError = assertInstanceOf(ServerError.class, shareFailure);
        assertEquals(Integer.valueOf(503), shareError.getStatus());
        assertEquals("Unavailable", shareError.getMessage());

        Throwable deleteFailure = callFailure(
            async,
            () -> client.tickets().delete(10),
            () -> client.tickets().deleteAsync(10));
        ServerError deleteError = assertInstanceOf(ServerError.class, deleteFailure);
        assertEquals(Integer.valueOf(503), deleteError.getStatus());
        assertEquals("Unavailable", deleteError.getMessage());
        assertTrue(pause.delays.isEmpty());
      }
    }
    server.verify(2, postRequestedFor(urlEqualTo(linkPath))
        .withRequestBody(equalTo("{\"conversation_id\":42}")));
    server.verify(2, deleteRequestedFor(urlEqualTo(unlinkPath))
        .withRequestBody(equalTo("{\"conversation_id\":42}")));
    server.verify(2, postRequestedFor(urlEqualTo(sharePath))
        .withRequestBody(equalTo("{}")));
    server.verify(2, deleteRequestedFor(urlEqualTo(deletePath)));
  }

  @Test
  void lostTicketLinkWriteResponsesMakeOneAttemptWithRetriesEnabled() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      for (String method : new String[] {"link", "unlink", "share", "delete"}) {
        TestSupport.RecordingPause pause = new TestSupport.RecordingPause();
        try (LocalHttpFixture fixture = LocalHttpFixture.closeWithoutResponse();
            GistClient client =
                TestSupport.clientBuilder(fixture.baseUrl(), 2, pause).build()) {
          Throwable failure;
          String expectedPrefix;
          if ("link".equals(method)) {
            Map<String, Object> attrs = TestSupport.map("conversation_id", 42);
            failure = callFailure(
                async,
                () -> client.tickets().link(7, attrs),
                () -> client.tickets().linkAsync(7, attrs));
            expectedPrefix = "POST /tickets/7/link ";
          } else if ("unlink".equals(method)) {
            Map<String, Object> attrs = TestSupport.map("conversation_id", 42);
            failure = callFailure(
                async,
                () -> client.tickets().unlink(8, attrs),
                () -> client.tickets().unlinkAsync(8, attrs));
            expectedPrefix = "DELETE /tickets/8/link ";
          } else if ("share".equals(method)) {
            failure = callFailure(
                async,
                () -> client.tickets().share(9),
                () -> client.tickets().shareAsync(9));
            expectedPrefix = "POST /tickets/9/share ";
          } else {
            failure = callFailure(
                async,
                () -> client.tickets().delete(10),
                () -> client.tickets().deleteAsync(10));
            expectedPrefix = "DELETE /tickets/10 ";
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
