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

/** SubscriptionTypes resource operations through GistClient in sync and async modes. */
@ExtendWith(ExecutedCaseTracker.class)
class SubscriptionTypesTest {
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
  @Tag("RES-272")
  void listReturnsSubscriptionTypesPage() throws Exception {
    server.stubFor(get(urlEqualTo("/subscription_types"))
        .willReturn(aResponse().withStatus(200)
            .withBody("{\"subscription_types\":[{\"id\":1,\"name\":\"Newsletter\"}],"
                + "\"pages\":{}}")));
    for (boolean async : new boolean[] {false, true}) {
      Page page = async
          ? awaitPage(defaultClient.subscriptionTypes().listAsync())
          : defaultClient.subscriptionTypes().list();
      assertEquals(1, page.size());
      assertEquals(Json.parse("{\"id\":1,\"name\":\"Newsletter\"}"), page.get(0));
      assertEquals(0, page.pages().size());
      assertFalse(page.hasNextPage());
    }
    server.verify(2, getRequestedFor(urlEqualTo("/subscription_types")));
  }

  @Test
  @Tag("RES-273")
  void findFetchesByIdAndUnwrapsSubscriptionType() throws Exception {
    server.stubFor(get(urlEqualTo("/subscription_types/5"))
        .willReturn(aResponse().withStatus(200)
            .withBody("{\"subscription_type\":{\"id\":5,\"name\":\"Newsletter\"}}")));
    for (boolean async : new boolean[] {false, true}) {
      JsonNode result = async
          ? await(defaultClient.subscriptionTypes().findAsync(5))
          : defaultClient.subscriptionTypes().find(5);
      assertEquals(Json.parse("{\"id\":5,\"name\":\"Newsletter\"}"), result);
    }
    server.verify(2, getRequestedFor(urlEqualTo("/subscription_types/5")));
  }

  @Test
  @Tag("RES-274")
  void subscribePostsAttributesWithSubscribedStatusTrueAndReturnsWholeBody()
      throws Exception {
    String response = "{\"id\":77,\"email\":\"a@x.com\",\"subscribed_status\":true}";
    server.stubFor(post(urlEqualTo("/subscription_types/5"))
        .withRequestBody(equalToJson(
            "{\"email\":\"a@x.com\",\"subscribed_status\":true}"))
        .withHeader("Content-Type", equalTo("application/json"))
        .willReturn(aResponse().withStatus(200).withBody(response)));
    Map<String, Object> attrs = TestSupport.map("email", "a@x.com");
    Map<String, Object> snapshot = new LinkedHashMap<>(attrs);
    for (boolean async : new boolean[] {false, true}) {
      JsonNode result = async
          ? await(defaultClient.subscriptionTypes().subscribeAsync(5, attrs))
          : defaultClient.subscriptionTypes().subscribe(5, attrs);
      assertEquals(Json.parse(response), result);
    }
    assertEquals(snapshot, attrs);
    server.verify(2, postRequestedFor(urlEqualTo("/subscription_types/5"))
        .withRequestBody(equalToJson(
            "{\"email\":\"a@x.com\",\"subscribed_status\":true}"))
        .withHeader("Content-Type", equalTo("application/json")));
  }

  @Test
  @Tag("RES-275")
  void subscribeSendsSameBodyForSeparateAttributeMaps() throws Exception {
    // Java adaptation: Ruby keyword and positional hashes become two distinct map instances.
    String response = "{\"id\":77,\"email\":\"a@x.com\",\"subscribed_status\":true}";
    server.stubFor(post(urlEqualTo("/subscription_types/5"))
        .withRequestBody(equalToJson(
            "{\"email\":\"a@x.com\",\"subscribed_status\":true}"))
        .willReturn(aResponse().withStatus(200).withBody(response)));
    for (boolean async : new boolean[] {false, true}) {
      Map<String, Object> first = new LinkedHashMap<>();
      first.put("email", "a@x.com");
      Map<String, Object> second = TestSupport.map("email", "a@x.com");
      JsonNode firstResult = async
          ? await(defaultClient.subscriptionTypes().subscribeAsync(5, first))
          : defaultClient.subscriptionTypes().subscribe(5, first);
      JsonNode secondResult = async
          ? await(defaultClient.subscriptionTypes().subscribeAsync(5, second))
          : defaultClient.subscriptionTypes().subscribe(5, second);
      assertEquals(Json.parse(response), firstResult);
      assertEquals(Json.parse(response), secondResult);
      assertEquals(TestSupport.map("email", "a@x.com"), first);
      assertEquals(TestSupport.map("email", "a@x.com"), second);
    }
    server.verify(4, postRequestedFor(urlEqualTo("/subscription_types/5"))
        .withRequestBody(equalToJson(
            "{\"email\":\"a@x.com\",\"subscribed_status\":true}")));
  }

  @Test
  @Tag("RES-276")
  void subscribeForcesSubscribedStatusTrueOverCallerFalse() throws Exception {
    String response = "{\"id\":77,\"email\":\"a@x.com\",\"subscribed_status\":true}";
    server.stubFor(post(urlEqualTo("/subscription_types/5"))
        .withRequestBody(equalToJson(
            "{\"email\":\"a@x.com\",\"subscribed_status\":true}"))
        .willReturn(aResponse().withStatus(200).withBody(response)));
    Map<String, Object> attrs =
        TestSupport.map("email", "a@x.com", "subscribed_status", false);
    Map<String, Object> snapshot = new LinkedHashMap<>(attrs);
    for (boolean async : new boolean[] {false, true}) {
      JsonNode result = async
          ? await(defaultClient.subscriptionTypes().subscribeAsync(5, attrs))
          : defaultClient.subscriptionTypes().subscribe(5, attrs);
      assertEquals(Json.parse(response), result);
    }
    assertEquals(snapshot, attrs);
    assertEquals(Boolean.FALSE, attrs.get("subscribed_status"));
    server.verify(2, postRequestedFor(urlEqualTo("/subscription_types/5"))
        .withRequestBody(equalToJson(
            "{\"email\":\"a@x.com\",\"subscribed_status\":true}")));
  }

  @Test
  @Tag("RES-277")
  void unsubscribePostsAttributesWithSubscribedStatusFalseAndReturnsWholeBody()
      throws Exception {
    String response = "{\"id\":77,\"email\":\"a@x.com\",\"subscribed_status\":false}";
    server.stubFor(post(urlEqualTo("/subscription_types/5"))
        .withRequestBody(equalToJson(
            "{\"email\":\"a@x.com\",\"subscribed_status\":false}"))
        .willReturn(aResponse().withStatus(200).withBody(response)));
    Map<String, Object> attrs = TestSupport.map("email", "a@x.com");
    Map<String, Object> snapshot = new LinkedHashMap<>(attrs);
    for (boolean async : new boolean[] {false, true}) {
      JsonNode result = async
          ? await(defaultClient.subscriptionTypes().unsubscribeAsync(5, attrs))
          : defaultClient.subscriptionTypes().unsubscribe(5, attrs);
      assertEquals(Json.parse(response), result);
    }
    assertEquals(snapshot, attrs);
    server.verify(2, postRequestedFor(urlEqualTo("/subscription_types/5"))
        .withRequestBody(equalToJson(
            "{\"email\":\"a@x.com\",\"subscribed_status\":false}")));
  }

  @Test
  @Tag("RES-278")
  void unsubscribeForcesSubscribedStatusFalseOverCallerTrue() throws Exception {
    String response = "{\"id\":77,\"email\":\"a@x.com\",\"subscribed_status\":false}";
    server.stubFor(post(urlEqualTo("/subscription_types/5"))
        .withRequestBody(equalToJson(
            "{\"email\":\"a@x.com\",\"subscribed_status\":false}"))
        .willReturn(aResponse().withStatus(200).withBody(response)));
    Map<String, Object> attrs =
        TestSupport.map("email", "a@x.com", "subscribed_status", true);
    Map<String, Object> snapshot = new LinkedHashMap<>(attrs);
    for (boolean async : new boolean[] {false, true}) {
      JsonNode result = async
          ? await(defaultClient.subscriptionTypes().unsubscribeAsync(5, attrs))
          : defaultClient.subscriptionTypes().unsubscribe(5, attrs);
      assertEquals(Json.parse(response), result);
    }
    assertEquals(snapshot, attrs);
    assertEquals(Boolean.TRUE, attrs.get("subscribed_status"));
    server.verify(2, postRequestedFor(urlEqualTo("/subscription_types/5"))
        .withRequestBody(equalToJson(
            "{\"email\":\"a@x.com\",\"subscribed_status\":false}")));
  }

  @Test
  @Tag("RES-279")
  void idValidationRejectsNullAndBlankIds() throws Exception {
    try (GistClient client = client()) {
      Map<String, Object> attrs = TestSupport.map("email", "a@x.com");
      for (Object id : new Object[] {null, " ", ""}) {
        assertInvalid(
            () -> client.subscriptionTypes().find(id),
            () -> client.subscriptionTypes().findAsync(id),
            "id is required");
      }
      assertInvalid(
          () -> client.subscriptionTypes().subscribe(null, attrs),
          () -> client.subscriptionTypes().subscribeAsync(null, attrs),
          "id is required");
      assertInvalid(
          () -> client.subscriptionTypes().unsubscribe(null, attrs),
          () -> client.subscriptionTypes().unsubscribeAsync(null, attrs),
          "id is required");
    }
    assertEquals(0, server.getAllServeEvents().size());
  }

  @Test
  void subscribeAndUnsubscribeReturnHttp200ErrorsBodyUnchanged() throws Exception {
    server.stubFor(post(urlEqualTo("/subscription_types/5"))
        .willReturn(aResponse().withStatus(200).withBody("{\"errors\":[\"x\"]}")));
    for (boolean async : new boolean[] {false, true}) {
      JsonNode subscribed = async
          ? await(defaultClient.subscriptionTypes().subscribeAsync(
              5, TestSupport.map("email", "a@x.com")))
          : defaultClient.subscriptionTypes().subscribe(5, TestSupport.map("email", "a@x.com"));
      assertEquals(Json.parse("{\"errors\":[\"x\"]}"), subscribed);
      JsonNode unsubscribed = async
          ? await(defaultClient.subscriptionTypes().unsubscribeAsync(
              5, TestSupport.map("email", "a@x.com")))
          : defaultClient.subscriptionTypes().unsubscribe(5, TestSupport.map("email", "a@x.com"));
      assertEquals(Json.parse("{\"errors\":[\"x\"]}"), unsubscribed);
    }
    server.verify(4, postRequestedFor(urlEqualTo("/subscription_types/5")));
  }

  @Test
  void nullAttributesStillSendForcedStatus() throws Exception {
    server.stubFor(post(urlEqualTo("/subscription_types/5"))
        .willReturn(aResponse().withStatus(200).withBody("{\"id\":1}")));
    for (boolean async : new boolean[] {false, true}) {
      JsonNode result = async
          ? await(defaultClient.subscriptionTypes().subscribeAsync(5, null))
          : defaultClient.subscriptionTypes().subscribe(5, null);
      assertEquals(Json.parse("{\"id\":1}"), result);
    }
    server.verify(2, postRequestedFor(urlEqualTo("/subscription_types/5"))
        .withRequestBody(equalToJson("{\"subscribed_status\":true}")));
  }
}
