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
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.github.tomakehurst.wiremock.WireMockServer;
import java.util.LinkedHashMap;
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

/** Campaigns resource operations through GistClient in sync and async modes. */
@ExtendWith(ExecutedCaseTracker.class)
class CampaignsTest {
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
    defaultClient = client(0);
    server.resetAll();
  }

  private static GistClient client(int maxRetries) {
    return TestSupport.clientBuilder(
        server.baseUrl(), maxRetries, new TestSupport.RecordingPause()).build();
  }

  private static GistClient client(TestSupport.RecordingPause pause, int maxRetries) {
    return TestSupport.clientBuilder(server.baseUrl(), maxRetries, pause).build();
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

  private static void assertInvalid(
      Supplier<?> syncCall,
      Supplier<? extends CompletableFuture<?>> asyncCall,
      String message) throws Exception {
    IllegalArgumentException syncError =
        assertThrows(IllegalArgumentException.class, () -> syncCall.get());
    assertEquals(message, syncError.getMessage());
    Throwable asyncError = asyncFailure(asyncCall.get());
    IllegalArgumentException asyncInvalid =
        assertInstanceOf(IllegalArgumentException.class, asyncError);
    assertEquals(message, asyncInvalid.getMessage());
  }

  @Test
  @Tag("RES-027")
  void listPassesListParamsAndReturnsPage() throws Exception {
    server.stubFor(get(urlEqualTo("/campaigns?page=2"))
        .willReturn(aResponse().withStatus(200)
            .withBody("{\"campaigns\":[{\"id\":1,\"name\":\"Launch\"}],\"pages\":{}}")));
    Map<String, Object> query = TestSupport.map("page", 2);
    Map<String, Object> snapshot = new LinkedHashMap<>(query);
    for (boolean async : new boolean[] {false, true}) {
      Page page = async
          ? awaitPage(defaultClient.campaigns().listAsync(query))
          : defaultClient.campaigns().list(query);
      assertEquals(1, page.size());
      assertEquals(Json.parse("{\"id\":1,\"name\":\"Launch\"}"), page.get(0));
      assertEquals(0, page.pages().size());
      assertFalse(page.hasNextPage());
    }
    assertEquals(snapshot, query);
    server.verify(2, getRequestedFor(urlEqualTo("/campaigns?page=2")));
  }

  @Test
  void listWithoutQueryUsesBarePath() throws Exception {
    server.stubFor(get(urlEqualTo("/campaigns"))
        .willReturn(aResponse().withStatus(200).withBody("{\"campaigns\":[],\"pages\":{}}")));
    for (boolean async : new boolean[] {false, true}) {
      Page page = async
          ? awaitPage(defaultClient.campaigns().listAsync())
          : defaultClient.campaigns().list();
      assertTrue(page.isEmpty());
    }
    server.verify(2, getRequestedFor(urlEqualTo("/campaigns")));
  }

  @Test
  @Tag("RES-028")
  void findFetchesByIdAndUnwrapsCampaign() throws Exception {
    server.stubFor(get(urlEqualTo("/campaigns/9"))
        .willReturn(aResponse().withStatus(200)
            .withBody("{\"campaign\":{\"id\":9,\"name\":\"Launch\"}}")));
    for (boolean async : new boolean[] {false, true}) {
      JsonNode result = async
          ? await(defaultClient.campaigns().findAsync(9))
          : defaultClient.campaigns().find(9);
      assertEquals(Json.parse("{\"id\":9,\"name\":\"Launch\"}"), result);
    }
    server.verify(2, getRequestedFor(urlEqualTo("/campaigns/9")));
  }

  @Test
  @Tag("RES-029")
  void subscribePostsAttributesWithCampaignIdAndReturnsWholeBody() throws Exception {
    String response = "{\"id\":39,\"email\":\"a@x.com\"}";
    server.stubFor(post(urlEqualTo("/campaigns"))
        .withRequestBody(equalToJson("{\"email\":\"a@x.com\",\"id\":39}"))
        .withHeader("Content-Type", equalTo("application/json"))
        .willReturn(aResponse().withStatus(200).withBody(response)));
    Map<String, Object> attrs = TestSupport.map("email", "a@x.com");
    Map<String, Object> snapshot = new LinkedHashMap<>(attrs);
    for (boolean async : new boolean[] {false, true}) {
      JsonNode result = async
          ? await(defaultClient.campaigns().subscribeAsync(39, attrs))
          : defaultClient.campaigns().subscribe(39, attrs);
      assertEquals(Json.parse(response), result);
    }
    assertEquals(snapshot, attrs);
    server.verify(2, postRequestedFor(urlEqualTo("/campaigns"))
        .withRequestBody(equalToJson("{\"email\":\"a@x.com\",\"id\":39}"))
        .withHeader("Content-Type", equalTo("application/json")));
  }

  @Test
  @Tag("RES-030")
  void subscribeForcesCampaignIdOverCallerValue() throws Exception {
    String response = "{\"id\":39,\"email\":\"a@x.com\"}";
    server.stubFor(post(urlEqualTo("/campaigns"))
        .withRequestBody(equalToJson("{\"email\":\"a@x.com\",\"id\":39}"))
        .willReturn(aResponse().withStatus(200).withBody(response)));
    Map<String, Object> attrs =
        TestSupport.map("email", "a@x.com", "id", 999);
    Map<String, Object> snapshot = new LinkedHashMap<>(attrs);
    for (boolean async : new boolean[] {false, true}) {
      JsonNode result = async
          ? await(defaultClient.campaigns().subscribeAsync(39, attrs))
          : defaultClient.campaigns().subscribe(39, attrs);
      assertEquals(Json.parse(response), result);
    }
    assertEquals(snapshot, attrs);
    assertEquals(Integer.valueOf(999), attrs.get("id"));
    server.verify(2, postRequestedFor(urlEqualTo("/campaigns"))
        .withRequestBody(equalToJson("{\"email\":\"a@x.com\",\"id\":39}")));
  }

  @Test
  @Tag("RES-031")
  void unsubscribePostsAttributesWithIdAndUnsubscribedTrue() throws Exception {
    String response = "{\"id\":3,\"email\":\"a@example.com\",\"unsubscribed\":true}";
    server.stubFor(post(urlEqualTo("/campaigns"))
        .withRequestBody(equalToJson(
            "{\"email\":\"a@example.com\",\"id\":3,\"unsubscribed\":true}"))
        .willReturn(aResponse().withStatus(200).withBody(response)));
    Map<String, Object> attrs = TestSupport.map("email", "a@example.com");
    Map<String, Object> snapshot = new LinkedHashMap<>(attrs);
    for (boolean async : new boolean[] {false, true}) {
      JsonNode result = async
          ? await(defaultClient.campaigns().unsubscribeAsync(3, attrs))
          : defaultClient.campaigns().unsubscribe(3, attrs);
      assertEquals(Json.parse(response), result);
    }
    assertEquals(snapshot, attrs);
    server.verify(2, postRequestedFor(urlEqualTo("/campaigns"))
        .withRequestBody(equalToJson(
            "{\"email\":\"a@example.com\",\"id\":3,\"unsubscribed\":true}")));
  }

  @Test
  @Tag("RES-032")
  void unsubscribeForcesIdAndUnsubscribedOverCallerValues() throws Exception {
    String response = "{\"id\":3}";
    server.stubFor(post(urlEqualTo("/campaigns"))
        .withRequestBody(equalToJson(
            "{\"email\":\"a@example.com\",\"id\":3,\"unsubscribed\":true}"))
        .willReturn(aResponse().withStatus(200).withBody(response)));
    Map<String, Object> attrs =
        TestSupport.map("email", "a@example.com", "id", 999, "unsubscribed", false);
    Map<String, Object> snapshot = new LinkedHashMap<>(attrs);
    for (boolean async : new boolean[] {false, true}) {
      JsonNode result = async
          ? await(defaultClient.campaigns().unsubscribeAsync(3, attrs))
          : defaultClient.campaigns().unsubscribe(3, attrs);
      assertEquals(Json.parse(response), result);
    }
    assertEquals(snapshot, attrs);
    assertEquals(Integer.valueOf(999), attrs.get("id"));
    assertEquals(Boolean.FALSE, attrs.get("unsubscribed"));
    server.verify(2, postRequestedFor(urlEqualTo("/campaigns"))
        .withRequestBody(equalToJson(
            "{\"email\":\"a@example.com\",\"id\":3,\"unsubscribed\":true}")));
  }

  @Test
  @Tag("RES-033")
  void idValidationRejectsNullAndBlankIds() throws Exception {
    try (GistClient client = client(0)) {
      Map<String, Object> attrs = TestSupport.map("email", "a@x.com");
      for (Object id : new Object[] {null, " "}) {
        assertInvalid(
            () -> client.campaigns().find(id),
            () -> client.campaigns().findAsync(id),
            "id is required");
      }
      assertInvalid(
          () -> client.campaigns().subscribe(null, attrs),
          () -> client.campaigns().subscribeAsync(null, attrs),
          "id is required");
      assertInvalid(
          () -> client.campaigns().unsubscribe(null, attrs),
          () -> client.campaigns().unsubscribeAsync(null, attrs),
          "id is required");
      assertInvalid(
          () -> client.campaigns().unsubscribe(" ", attrs),
          () -> client.campaigns().unsubscribeAsync(" ", attrs),
          "id is required");
    }
    assertEquals(0, server.getAllServeEvents().size());
  }

  @Test
  @Tag("CORE-030")
  void subscribeLeavesErrorsAlone() throws Exception {
    server.stubFor(post(urlEqualTo("/campaigns"))
        .willReturn(aResponse().withStatus(200).withBody("{\"errors\":[\"x\"]}")));
    Map<String, Object> attrs = TestSupport.map("email", "a@example.com");
    for (boolean async : new boolean[] {false, true}) {
      JsonNode result = async
          ? await(defaultClient.campaigns().subscribeAsync(3, attrs))
          : defaultClient.campaigns().subscribe(3, attrs);
      assertEquals(Json.parse("{\"errors\":[\"x\"]}"), result);
    }
    server.verify(2, postRequestedFor(urlEqualTo("/campaigns")));
  }

  @Test
  void subscribeAndUnsubscribeAcceptNullAttributes() throws Exception {
    server.stubFor(post(urlEqualTo("/campaigns"))
        .withRequestBody(equalToJson("{\"id\":3}"))
        .willReturn(aResponse().withStatus(200).withBody("{\"id\":3}")));
    server.stubFor(post(urlEqualTo("/campaigns"))
        .withRequestBody(equalToJson("{\"id\":3,\"unsubscribed\":true}"))
        .willReturn(aResponse().withStatus(200).withBody("{\"id\":3}")));
    for (boolean async : new boolean[] {false, true}) {
      JsonNode subscribed = async
          ? await(defaultClient.campaigns().subscribeAsync(3, null))
          : defaultClient.campaigns().subscribe(3, null);
      assertEquals(Json.parse("{\"id\":3}"), subscribed);
      JsonNode unsubscribed = async
          ? await(defaultClient.campaigns().unsubscribeAsync(3, null))
          : defaultClient.campaigns().unsubscribe(3, null);
      assertEquals(Json.parse("{\"id\":3}"), unsubscribed);
    }
    server.verify(2, postRequestedFor(urlEqualTo("/campaigns"))
        .withRequestBody(equalToJson("{\"id\":3}")));
    server.verify(2, postRequestedFor(urlEqualTo("/campaigns"))
        .withRequestBody(equalToJson("{\"id\":3,\"unsubscribed\":true}")));
  }

  @Test
  void subscribeReturnsWholeBodyUnwrappedAndPreservesErrorsWithoutMarker() throws Exception {
    server.stubFor(post(urlEqualTo("/campaigns"))
        .willReturn(aResponse().withStatus(200)
            .withBody("{\"campaign\":{\"id\":3},\"errors\":[\"x\"]}")));
    for (boolean async : new boolean[] {false, true}) {
      JsonNode result = async
          ? await(defaultClient.campaigns().subscribeAsync(
              3, TestSupport.map("email", "a@x.com")))
          : defaultClient.campaigns().subscribe(3, TestSupport.map("email", "a@x.com"));
      assertEquals(Json.parse("{\"campaign\":{\"id\":3},\"errors\":[\"x\"]}"), result);
    }
    server.verify(2, postRequestedFor(urlEqualTo("/campaigns")));
  }
}
