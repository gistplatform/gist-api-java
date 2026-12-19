package com.getgist.api;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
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

/** Segments resource operations through GistClient in sync and async modes. */
@ExtendWith(ExecutedCaseTracker.class)
class SegmentsTest {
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
  @Tag("RES-257")
  void listPassesListParamsAndReturnsPage() throws Exception {
    server.stubFor(get(urlEqualTo("/segments?page=2&per_page=10&include_count=true"))
        .willReturn(aResponse().withStatus(200)
            .withBody("{\"segments\":[{\"id\":1,\"name\":\"Active\"}],\"pages\":{}}")));
    Map<String, Object> query =
        TestSupport.map("page", 2, "per_page", 10, "include_count", true);
    Map<String, Object> snapshot = new LinkedHashMap<>(query);
    for (boolean async : new boolean[] {false, true}) {
      Page page = async
          ? awaitPage(defaultClient.segments().listAsync(query))
          : defaultClient.segments().list(query);
      assertEquals(1, page.size());
      assertEquals(Json.parse("{\"id\":1,\"name\":\"Active\"}"), page.get(0));
      assertEquals(0, page.pages().size());
      assertFalse(page.hasNextPage());
    }
    assertEquals(snapshot, query);
    server.verify(2, getRequestedFor(
        urlEqualTo("/segments?page=2&per_page=10&include_count=true")));
  }

  @Test
  void listWithoutQueryUsesBarePath() throws Exception {
    server.stubFor(get(urlEqualTo("/segments"))
        .willReturn(aResponse().withStatus(200).withBody("{\"segments\":[],\"pages\":{}}")));
    for (boolean async : new boolean[] {false, true}) {
      Page page = async
          ? awaitPage(defaultClient.segments().listAsync())
          : defaultClient.segments().list();
      assertTrue(page.isEmpty());
    }
    server.verify(2, getRequestedFor(urlEqualTo("/segments")));
  }

  @Test
  @Tag("RES-258")
  void findFetchesWithQueryParamsAndUnwrapsSegment() throws Exception {
    server.stubFor(get(urlEqualTo("/segments/7?include_count=true"))
        .willReturn(aResponse().withStatus(200)
            .withBody("{\"segment\":{\"id\":7,\"name\":\"Active\"}}")));
    Map<String, Object> query = TestSupport.map("include_count", true);
    Map<String, Object> snapshot = new LinkedHashMap<>(query);
    for (boolean async : new boolean[] {false, true}) {
      JsonNode result = async
          ? await(defaultClient.segments().findAsync(7, query))
          : defaultClient.segments().find(7, query);
      assertEquals(Json.parse("{\"id\":7,\"name\":\"Active\"}"), result);
    }
    assertEquals(snapshot, query);
    server.verify(2, getRequestedFor(urlEqualTo("/segments/7?include_count=true")));
  }

  @Test
  void findWithoutQueryUsesBarePath() throws Exception {
    server.stubFor(get(urlEqualTo("/segments/7"))
        .willReturn(aResponse().withStatus(200)
            .withBody("{\"segment\":{\"id\":7,\"name\":\"Active\"}}")));
    for (boolean async : new boolean[] {false, true}) {
      JsonNode result = async
          ? await(defaultClient.segments().findAsync(7))
          : defaultClient.segments().find(7);
      assertEquals(Json.parse("{\"id\":7,\"name\":\"Active\"}"), result);
    }
    server.verify(2, getRequestedFor(urlEqualTo("/segments/7")));
  }

  @Test
  @Tag("RES-259")
  void listRaisesAuthenticationErrorOn401() throws Exception {
    server.stubFor(get(urlEqualTo("/segments"))
        .willReturn(aResponse().withStatus(401).withBody("{\"message\":\"Unauthorized\"}")));
    try (GistClient client = client(2)) {
      AuthenticationError syncError =
          assertThrows(AuthenticationError.class, () -> client.segments().list());
      assertEquals("Unauthorized", syncError.getMessage());
      assertEquals(Integer.valueOf(401), syncError.getStatus());
      Throwable asyncError = asyncFailure(client.segments().listAsync());
      AuthenticationError asyncAuth =
          assertInstanceOf(AuthenticationError.class, asyncError);
      assertEquals("Unauthorized", asyncAuth.getMessage());
    }
    server.verify(2, getRequestedFor(urlEqualTo("/segments"))
        .withHeader("Accept", equalTo("application/json")));
  }

  @Test
  @Tag("RES-260")
  void findRejectsNullAndBlankIdsBeforeIo() throws Exception {
    try (GistClient client = client(0)) {
      for (Object id : new Object[] {null, " ", ""}) {
        assertInvalid(
            () -> client.segments().find(id),
            () -> client.segments().findAsync(id),
            "id is required");
      }
      assertInvalid(
          () -> client.segments().find(null, TestSupport.map("include_count", true)),
          () -> client.segments().findAsync(null, TestSupport.map("include_count", true)),
          "id is required");
      assertInvalid(
          () -> client.segments().find(" "),
          () -> client.segments().findAsync(" "),
          "id is required");
    }
    assertEquals(0, server.getAllServeEvents().size());
  }

  @Test
  void findPreservesFalseQueryValue() throws Exception {
    server.stubFor(get(urlEqualTo("/segments/7?include_count=false"))
        .willReturn(aResponse().withStatus(200)
            .withBody("{\"segment\":{\"id\":7,\"name\":\"Active\"}}")));
    for (boolean async : new boolean[] {false, true}) {
      JsonNode result = async
          ? await(defaultClient.segments().findAsync(
              7, TestSupport.map("include_count", false)))
          : defaultClient.segments().find(7, TestSupport.map("include_count", false));
      assertEquals(Json.parse("{\"id\":7,\"name\":\"Active\"}"), result);
    }
    server.verify(2, getRequestedFor(urlEqualTo("/segments/7?include_count=false")));
  }
}
