package com.getgist.api;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.verification.LoggedRequest;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

/** Ticket states resource contract cases RES-333 and RES-334, sync and async. */
@ExtendWith(ExecutedCaseTracker.class)
class TicketStatesTest {
  private static final String STATE = "{\"id\":3,\"category\":\"submitted\","
      + "\"team_label\":\"New\",\"customer_label\":\"Received\",\"archived\":false}";
  private static final String ARCHIVED_STATE = "{\"id\":4,\"category\":\"resolved\","
      + "\"team_label\":\"Done\",\"customer_label\":\"Finished\",\"archived\":true}";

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

  private static Page awaitPage(CompletableFuture<Page> future) throws Exception {
    return future.get(5, TimeUnit.SECONDS);
  }

  @Test
  @Tag("RES-333")
  void listRequestsTicketStatesAndReturnsSinglePageList() throws Exception {
    server.stubFor(get(urlEqualTo("/ticket_states"))
        .willReturn(aResponse().withStatus(200)
            .withBody("{\"ticket_states\":[" + STATE + "]}")));
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        Page page = async
            ? awaitPage(client.ticketStates().listAsync())
            : client.ticketStates().list();
        assertEquals(1, page.size());
        assertFalse(page.isEmpty());
        JsonNode state = page.get(0);
        assertEquals(3, state.get("id").asInt());
        assertEquals("submitted", state.get("category").asText());
        assertEquals("New", state.get("team_label").asText());
        assertEquals("Received", state.get("customer_label").asText());
        assertFalse(state.get("archived").asBoolean());
        assertTrue(page.pages().isEmpty());
        assertFalse(page.hasNextPage());
        assertNull(page.nextPage());
      }
    }
    List<LoggedRequest> requests = server.findAll(getRequestedFor(urlEqualTo("/ticket_states")));
    assertEquals(2, requests.size());
    for (LoggedRequest request : requests) {
      assertEquals("Bearer tok", request.getHeader("Authorization"));
      assertEquals("application/json", request.getHeader("Accept"));
      assertFalse(request.containsHeader("Content-Type"));
    }
  }

  @Test
  @Tag("RES-334")
  void listIncludesArchivedTicketStatesAndNeverExposesNextPage() throws Exception {
    server.stubFor(get(urlEqualTo("/ticket_states"))
        .willReturn(aResponse().withStatus(200)
            .withBody("{\"ticket_states\":[" + STATE + "," + ARCHIVED_STATE + "]}")));
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        Page page = async
            ? awaitPage(client.ticketStates().listAsync())
            : client.ticketStates().list();
        assertEquals(2, page.size());
        assertEquals(3, page.get(0).get("id").asInt());
        assertEquals("submitted", page.get(0).get("category").asText());
        assertFalse(page.get(0).get("archived").asBoolean());
        assertEquals(4, page.get(1).get("id").asInt());
        assertEquals("resolved", page.get(1).get("category").asText());
        assertEquals("Done", page.get(1).get("team_label").asText());
        assertEquals("Finished", page.get(1).get("customer_label").asText());
        assertTrue(page.get(1).get("archived").asBoolean());
        assertTrue(page.pages().isEmpty());
        assertFalse(page.hasNextPage());
        assertNull(page.nextPage());
      }
    }
    List<LoggedRequest> requests = server.findAll(getRequestedFor(urlEqualTo("/ticket_states")));
    assertEquals(2, requests.size());
    for (LoggedRequest request : requests) {
      assertEquals("/ticket_states", request.getUrl());
    }
  }
}
