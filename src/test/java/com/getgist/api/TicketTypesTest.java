package com.getgist.api;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.anyRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.anyUrl;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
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

/** Ticket types resource contract cases RES-329 through RES-332, sync and async. */
@ExtendWith(ExecutedCaseTracker.class)
class TicketTypesTest {
  private static final String ACTIVE_TYPE = "{\"id\":7,\"name\":\"Refund request\","
      + "\"description\":\"Customer refunds\",\"icon\":\"refund\",\"kind\":\"customer\","
      + "\"states\":[{\"id\":3,\"category\":\"submitted\",\"team_label\":\"New\","
      + "\"customer_label\":\"Received\",\"archived\":false}],"
      + "\"fields\":[{\"id\":11,\"name\":\"Order\",\"format\":\"text\",\"options\":[],"
      + "\"required_for_team\":false,\"required_for_customer\":false,"
      + "\"required_to_close\":false,\"visible_to_customer\":true,"
      + "\"description\":null,\"condition\":null}]}";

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

  private static String archivedType(int id) {
    return "{\"id\":" + id + ",\"name\":\"Old refunds\","
        + "\"description\":\"Customer refunds\",\"icon\":\"refund\",\"kind\":\"customer\","
        + "\"states\":[],\"fields\":[]}";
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

  private static void assertActiveType(JsonNode type) {
    assertTrue(type.isObject());
    assertEquals(7, type.get("id").asInt());
    assertEquals("Refund request", type.get("name").asText());
    assertEquals("Customer refunds", type.get("description").asText());
    assertEquals("refund", type.get("icon").asText());
    assertEquals("customer", type.get("kind").asText());
    assertEquals("submitted", type.get("states").get(0).get("category").asText());
    assertEquals("New", type.get("states").get(0).get("team_label").asText());
    assertEquals("Received", type.get("states").get(0).get("customer_label").asText());
    assertFalse(type.get("states").get(0).get("archived").asBoolean());
    assertEquals("Order", type.get("fields").get(0).get("name").asText());
    assertTrue(type.get("fields").get(0).get("visible_to_customer").asBoolean());
    assertTrue(type.get("fields").get(0).get("description").isNull());
  }

  @Test
  @Tag("RES-329")
  void listRequestsActiveTicketTypesAndReturnsSinglePageList() throws Exception {
    server.stubFor(get(urlEqualTo("/ticket_types"))
        .willReturn(aResponse().withStatus(200)
            .withBody("{\"ticket_types\":[" + ACTIVE_TYPE + "]}")));
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        Page page = async
            ? awaitPage(client.ticketTypes().listAsync())
            : client.ticketTypes().list();
        assertEquals(1, page.size());
        assertFalse(page.isEmpty());
        assertActiveType(page.get(0));
        assertTrue(page.pages().isEmpty());
        assertFalse(page.hasNextPage());
        assertNull(page.nextPage());
      }
    }
    List<LoggedRequest> requests = server.findAll(getRequestedFor(urlEqualTo("/ticket_types")));
    assertEquals(2, requests.size());
    for (LoggedRequest request : requests) {
      assertEquals("Bearer tok", request.getHeader("Authorization"));
      assertEquals("application/json", request.getHeader("Accept"));
      assertFalse(request.containsHeader("Content-Type"));
    }
  }

  @Test
  @Tag("RES-330")
  void listSelectsArchivedTicketTypesOnlyWithArchivedTrue() throws Exception {
    server.stubFor(get(urlEqualTo("/ticket_types"))
        .willReturn(aResponse().withStatus(200)
            .withBody("{\"ticket_types\":[" + ACTIVE_TYPE + "]}")));
    server.stubFor(get(urlEqualTo("/ticket_types?archived=true"))
        .willReturn(aResponse().withStatus(200)
            .withBody("{\"ticket_types\":[" + archivedType(8) + "]}")));
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        Page active = async
            ? awaitPage(client.ticketTypes().listAsync())
            : client.ticketTypes().list();
        Page archived = async
            ? awaitPage(client.ticketTypes().listAsync(TestSupport.map("archived", true)))
            : client.ticketTypes().list(TestSupport.map("archived", true));
        assertEquals(1, active.size());
        assertEquals(7, active.get(0).get("id").asInt());
        assertActiveType(active.get(0));
        assertTrue(active.pages().isEmpty());
        assertFalse(active.hasNextPage());
        assertEquals(1, archived.size());
        assertEquals(8, archived.get(0).get("id").asInt());
        assertEquals("Old refunds", archived.get(0).get("name").asText());
        assertTrue(archived.pages().isEmpty());
        assertFalse(archived.hasNextPage());
      }
    }
    server.verify(2, getRequestedFor(urlEqualTo("/ticket_types")));
    server.verify(2, getRequestedFor(urlEqualTo("/ticket_types?archived=true")));
  }

  @Test
  @Tag("RES-331")
  void findFetchesTicketTypeAndUnwrapsTicketTypeEnvelope() throws Exception {
    server.stubFor(get(urlEqualTo("/ticket_types/7"))
        .willReturn(aResponse().withStatus(200)
            .withBody("{\"ticket_type\":" + ACTIVE_TYPE + ",\"extra\":\"ignored\"}")));
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        JsonNode type = async
            ? await(client.ticketTypes().findAsync(7))
            : client.ticketTypes().find(7);
        assertActiveType(type);
        assertEquals(7, type.size());
        assertNull(type.get("ticket_type"));
        assertNull(type.get("extra"));
      }
    }
    List<LoggedRequest> requests = server.findAll(getRequestedFor(urlEqualTo("/ticket_types/7")));
    assertEquals(2, requests.size());
    for (LoggedRequest request : requests) {
      assertEquals("Bearer tok", request.getHeader("Authorization"));
      assertEquals("application/json", request.getHeader("Accept"));
      assertFalse(request.containsHeader("Content-Type"));
    }
  }

  @Test
  @Tag("RES-332")
  void findSelectsArchivedOnlyWithArchivedTrueAndReturns404ByDefault() throws Exception {
    String errorBody = "{\"errors\":[{\"code\":\"not_found\",\"field\":\"id\","
        + "\"value\":\"7\",\"message\":\"Couldn't find Ticket type\"}]}";
    server.stubFor(get(urlEqualTo("/ticket_types/7"))
        .willReturn(aResponse().withStatus(404).withBody(errorBody)));
    server.stubFor(get(urlEqualTo("/ticket_types/7?archived=true"))
        .willReturn(aResponse().withStatus(200)
            .withBody("{\"ticket_type\":" + archivedType(7) + "}")));
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        Throwable failure = callFailure(
            async,
            () -> client.ticketTypes().find(7),
            () -> client.ticketTypes().findAsync(7));
        NotFoundError error = assertInstanceOf(NotFoundError.class, failure);
        assertEquals(Integer.valueOf(404), error.getStatus());
        assertEquals("not_found", error.getCode());
        assertEquals("Couldn't find Ticket type", error.getMessage());
        assertEquals(1, error.getErrors().size());
        assertEquals("id", error.getErrors().get(0).get("field").asText());
        assertEquals("7", error.getErrors().get(0).get("value").asText());
        assertEquals(errorBody, error.getBody());

        JsonNode archived = async
            ? await(client.ticketTypes().findAsync(7, TestSupport.map("archived", true)))
            : client.ticketTypes().find(7, TestSupport.map("archived", true));
        assertEquals(7, archived.get("id").asInt());
        assertEquals("Old refunds", archived.get("name").asText());
        assertEquals("customer", archived.get("kind").asText());
      }
    }
    server.verify(2, getRequestedFor(urlEqualTo("/ticket_types/7")));
    server.verify(2, getRequestedFor(urlEqualTo("/ticket_types/7?archived=true")));
  }

  @Test
  void localValidationRejectsInvalidIdsBeforeIo() throws Exception {
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        for (Object invalid : new Object[] {null, "", " "}) {
          String message = "id is required";
          assertLocalFailure(
              async,
              () -> client.ticketTypes().find(invalid),
              () -> client.ticketTypes().findAsync(invalid),
              message);
          assertLocalFailure(
              async,
              () -> client.ticketTypes().find(invalid, TestSupport.map("archived", true)),
              () -> client.ticketTypes().findAsync(invalid, TestSupport.map("archived", true)),
              message);
        }
        for (String invalid : new String[] {".", ".."}) {
          String message = "id is invalid";
          assertLocalFailure(
              async,
              () -> client.ticketTypes().find(invalid),
              () -> client.ticketTypes().findAsync(invalid),
              message);
          assertLocalFailure(
              async,
              () -> client.ticketTypes().find(invalid, TestSupport.map("archived", true)),
              () -> client.ticketTypes().findAsync(invalid, TestSupport.map("archived", true)),
              message);
        }
      }
    }
    server.verify(0, anyRequestedFor(anyUrl()));
  }

  @Test
  void listSendsArchivedFalseAndReturnsActiveTypes() throws Exception {
    server.stubFor(get(urlEqualTo("/ticket_types?archived=false"))
        .willReturn(aResponse().withStatus(200)
            .withBody("{\"ticket_types\":[" + ACTIVE_TYPE + "]}")));
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        Map<String, Object> query = TestSupport.map("archived", false);
        Page page = async
            ? awaitPage(client.ticketTypes().listAsync(query))
            : client.ticketTypes().list(query);
        assertEquals(1, page.size());
        assertActiveType(page.get(0));
        assertTrue(page.pages().isEmpty());
        assertFalse(page.hasNextPage());
      }
    }
    server.verify(2, getRequestedFor(urlEqualTo("/ticket_types?archived=false")));
  }

  @Test
  void unavailableWorkspaceRaisesNotFoundForEveryTicketRoute() throws Exception {
    String body = "{\"errors\":[{\"code\":\"not_found\",\"field\":\"workspace_id\","
        + "\"value\":null,\"message\":\"Couldn't find Ticket\"}]}";
    String[] paths = {
        "/ticket_types", "/ticket_types/7", "/ticket_states", "/tickets", "/tickets/7"};
    for (boolean async : new boolean[] {false, true}) {
      server.resetAll();
      for (String path : paths) {
        server.stubFor(get(urlEqualTo(path))
            .willReturn(aResponse().withStatus(404).withBody(body)));
      }
      try (GistClient client = client(2, new TestSupport.RecordingPause())) {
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
        for (Throwable failure : failures) {
          NotFoundError error = assertInstanceOf(NotFoundError.class, failure);
          assertEquals(Integer.valueOf(404), error.getStatus());
          assertEquals("not_found", error.getCode());
          assertEquals("Couldn't find Ticket", error.getMessage());
        }
      }
      for (String path : paths) {
        server.verify(1, getRequestedFor(urlEqualTo(path)));
      }
    }
  }
}
