package com.getgist.api;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.equalToJson;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.github.tomakehurst.wiremock.WireMockServer;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

/** Events resource operations through GistClient in sync and async modes. */
@ExtendWith(ExecutedCaseTracker.class)
class EventsTest {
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

  @org.junit.jupiter.api.AutoClose
  private GistClient defaultClient;

  @BeforeEach
  void reset() {
    defaultClient = client();
    server.resetAll();
  }

  private static GistClient client() {
    return TestSupport.clientBuilder(
        server.baseUrl(), 0, new TestSupport.RecordingPause()).build();
  }

  private static JsonNode await(CompletableFuture<JsonNode> future) throws Exception {
    return future.get(5, TimeUnit.SECONDS);
  }

  private static Page awaitPage(CompletableFuture<Page> future) throws Exception {
    return future.get(5, TimeUnit.SECONDS);
  }

  @Test
  @Tag("RES-203")
  void listPassesQueryAndReturnsPage() throws Exception {
    server.stubFor(get(urlEqualTo("/events?event_type=all&page=2"))
        .willReturn(aResponse().withStatus(200)
            .withBody("{\"events\":[{\"id\":1,\"name\":\"signup\"}],\"pages\":{}}")));
    Map<String, Object> query = TestSupport.map("event_type", "all", "page", 2);
    Map<String, Object> snapshot = new LinkedHashMap<>(query);
    for (boolean async : new boolean[] {false, true}) {
      Page page = async
          ? awaitPage(defaultClient.events().listAsync(query))
          : defaultClient.events().list(query);
      assertEquals(1, page.size());
      assertEquals(Json.parse("{\"id\":1,\"name\":\"signup\"}"), page.get(0));
      assertEquals(0, page.pages().size());
      assertFalse(page.hasNextPage());
    }
    assertEquals(snapshot, query);
    server.verify(2, getRequestedFor(urlEqualTo("/events?event_type=all&page=2")));
  }

  @Test
  @Tag("RES-204")
  void listAddsNoDefaultEventType() throws Exception {
    server.stubFor(get(urlEqualTo("/events"))
        .willReturn(aResponse().withStatus(200)
            .withBody("{\"events\":[],\"pages\":{}}")));
    for (boolean async : new boolean[] {false, true}) {
      Page page = async ? awaitPage(defaultClient.events().listAsync()) : defaultClient.events().list();
      assertTrue(page.isEmpty());
      assertEquals(0, page.pages().size());
    }
    server.verify(2, getRequestedFor(urlEqualTo("/events")));
  }

  @Test
  @Tag("RES-205")
  void trackPostsAttributesAndUnwrapsEvent() throws Exception {
    server.stubFor(post(urlEqualTo("/events"))
        .withRequestBody(equalToJson("{\"event_name\":\"signup\",\"contact_id\":5}"))
        .withHeader("Content-Type", equalTo("application/json"))
        .willReturn(aResponse().withStatus(201)
            .withBody("{\"event\":{\"id\":8,\"event_name\":\"signup\"}}")));
    Map<String, Object> attrs = TestSupport.map("event_name", "signup", "contact_id", 5);
    Map<String, Object> snapshot = new LinkedHashMap<>(attrs);
    for (boolean async : new boolean[] {false, true}) {
      JsonNode event = async
          ? await(defaultClient.events().trackAsync(attrs))
          : defaultClient.events().track(attrs);
      assertEquals(Json.parse("{\"id\":8,\"event_name\":\"signup\"}"), event);
    }
    assertEquals(snapshot, attrs);
    server.verify(2, postRequestedFor(urlEqualTo("/events"))
        .withRequestBody(equalToJson("{\"event_name\":\"signup\",\"contact_id\":5}"))
        .withHeader("Content-Type", equalTo("application/json")));
  }

  @Test
  void trackPreservesNestedPropertiesAndLiteralKeysWithoutMutation() throws Exception {
    String expected =
        "{\"event_name\":\"signup\",\"email\":\"a@x.com\",\"properties\":{\"plan\":\"pro\","
            + "\"seats\":3},\"occurred_at\":1700000000}";
    server.stubFor(post(urlEqualTo("/events"))
        .withRequestBody(equalToJson(expected))
        .willReturn(aResponse().withStatus(201).withBody("{\"event\":{\"id\":8}}")));
    Map<String, Object> properties = TestSupport.map("plan", "pro", "seats", 3);
    Map<String, Object> propertiesSnapshot = new LinkedHashMap<>(properties);
    Map<String, Object> attrs = TestSupport.map(
        "event_name", "signup",
        "email", "a@x.com",
        "properties", properties,
        "occurred_at", 1700000000L);
    Map<String, Object> snapshot = new LinkedHashMap<>(attrs);
    for (boolean async : new boolean[] {false, true}) {
      JsonNode result = async
          ? await(defaultClient.events().trackAsync(attrs))
          : defaultClient.events().track(attrs);
      assertEquals(Json.parse("{\"id\":8}"), result);
    }
    assertEquals(snapshot, attrs);
    assertEquals(propertiesSnapshot, properties);
    assertFalse(attrs.containsKey("eventName"));
    server.verify(2, postRequestedFor(urlEqualTo("/events"))
        .withRequestBody(equalToJson(expected)));
  }
}
