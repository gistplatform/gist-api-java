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

/** Forms resource operations through GistClient in sync and async modes. */
@ExtendWith(ExecutedCaseTracker.class)
class FormsTest {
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
  @Tag("RES-206")
  void listPassesListParamsAndReturnsPage() throws Exception {
    server.stubFor(get(urlEqualTo("/forms?page=2"))
        .willReturn(aResponse().withStatus(200)
            .withBody("{\"forms\":[{\"id\":3,\"title\":\"Contact us\"}],\"page\":{}}")));
    Map<String, Object> query = TestSupport.map("page", 2);
    Map<String, Object> snapshot = new LinkedHashMap<>(query);
    for (boolean async : new boolean[] {false, true}) {
      Page page = async
          ? awaitPage(client().forms().listAsync(query))
          : client().forms().list(query);
      assertEquals(1, page.size());
      assertEquals(Json.parse("{\"id\":3,\"title\":\"Contact us\"}"), page.get(0));
      assertEquals(0, page.pages().size());
      assertFalse(page.hasNextPage());
    }
    assertEquals(snapshot, query);
    server.verify(2, getRequestedFor(urlEqualTo("/forms?page=2")));
  }

  @Test
  void listWithoutQueryUsesBarePath() throws Exception {
    server.stubFor(get(urlEqualTo("/forms"))
        .willReturn(aResponse().withStatus(200).withBody("{\"forms\":[],\"page\":{}}")));
    for (boolean async : new boolean[] {false, true}) {
      Page page = async ? awaitPage(client().forms().listAsync()) : client().forms().list();
      assertTrue(page.isEmpty());
    }
    server.verify(2, getRequestedFor(urlEqualTo("/forms")));
  }

  @Test
  @Tag("RES-207")
  void findLooksUpByFormIdQueryAndUnwrapsForm() throws Exception {
    server.stubFor(get(urlEqualTo("/forms?form_id=12"))
        .willReturn(aResponse().withStatus(200)
            .withBody("{\"form\":{\"id\":12,\"title\":\"Contact us\"}}")));
    for (boolean async : new boolean[] {false, true}) {
      JsonNode result = async
          ? await(client().forms().findAsync(12))
          : client().forms().find(12);
      assertEquals(Json.parse("{\"id\":12,\"title\":\"Contact us\"}"), result);
    }
    server.verify(2, getRequestedFor(urlEqualTo("/forms?form_id=12")));
  }

  @Test
  @Tag("RES-208")
  void findEncodesSpacesInFormIdQuery() throws Exception {
    server.stubFor(get(urlEqualTo("/forms?form_id=abc+1"))
        .willReturn(aResponse().withStatus(200)
            .withBody("{\"form\":{\"id\":\"abc 1\"}}")));
    for (boolean async : new boolean[] {false, true}) {
      JsonNode result = async
          ? await(client().forms().findAsync("abc 1"))
          : client().forms().find("abc 1");
      assertEquals(Json.parse("{\"id\":\"abc 1\"}"), result);
    }
    server.verify(2, getRequestedFor(urlEqualTo("/forms?form_id=abc+1")));
  }

  @Test
  @Tag("RES-209")
  void submissionsReturnsPageSupportingNextPage() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      server.resetAll();
      server.stubFor(get(urlEqualTo("/forms/5/submissions"))
          .willReturn(aResponse().withStatus(200)
              .withBody("{\"form_subscriptions\":[{\"id\":101,\"email\":\"a@x.com\"}],"
                  + "\"page\":{\"next\":\"https://api.getgist.com/forms/5/submissions?page=2\"}}")));
      server.stubFor(get(urlEqualTo("/forms/5/submissions?page=2"))
          .willReturn(aResponse().withStatus(200)
              .withBody("{\"form_subscriptions\":[{\"id\":102,\"email\":\"b@x.com\"}]}")));
      try (GistClient client = client()) {
        Page first = async
            ? awaitPage(client.forms().submissionsAsync(5))
            : client.forms().submissions(5);
        assertEquals(1, first.size());
        assertEquals(Json.parse("{\"id\":101,\"email\":\"a@x.com\"}"), first.get(0));
        assertTrue(first.hasNextPage());
        Page second = async
            ? first.nextPageAsync().get(5, TimeUnit.SECONDS)
            : first.nextPage();
        assertEquals(1, second.size());
        assertEquals(Json.parse("{\"id\":102,\"email\":\"b@x.com\"}"), second.get(0));
        assertFalse(second.hasNextPage());
      }
      server.verify(1, getRequestedFor(urlEqualTo("/forms/5/submissions")));
      server.verify(1, getRequestedFor(
          urlEqualTo("/forms/5/submissions?page=2")));
    }
  }

  @Test
  @Tag("RES-210")
  void submissionsPassesQueryParamsToEndpoint() throws Exception {
    server.stubFor(get(urlEqualTo("/forms/5/submissions?per_page=10"))
        .willReturn(aResponse().withStatus(200)
            .withBody("{\"form_subscriptions\":[{\"id\":101}]}")));
    Map<String, Object> query = TestSupport.map("per_page", 10);
    Map<String, Object> snapshot = new LinkedHashMap<>(query);
    for (boolean async : new boolean[] {false, true}) {
      Page page = async
          ? awaitPage(client().forms().submissionsAsync(5, query))
          : client().forms().submissions(5, query);
      assertEquals(1, page.size());
      assertEquals(Json.parse("{\"id\":101}"), page.get(0));
    }
    assertEquals(snapshot, query);
    server.verify(2, getRequestedFor(
        urlEqualTo("/forms/5/submissions?per_page=10")));
  }

  @Test
  @Tag("RES-211")
  void subscribePostsAttributesAndReturnsWholeBody() throws Exception {
    String response = "{\"id\":101,\"email\":\"a@x.com\"}";
    server.stubFor(post(urlEqualTo("/forms/5/subscribe"))
        .withRequestBody(equalToJson("{\"email\":\"a@x.com\"}"))
        .withHeader("Content-Type", equalTo("application/json"))
        .willReturn(aResponse().withStatus(200).withBody(response)));
    Map<String, Object> attrs = TestSupport.map("email", "a@x.com");
    Map<String, Object> snapshot = new LinkedHashMap<>(attrs);
    for (boolean async : new boolean[] {false, true}) {
      JsonNode result = async
          ? await(client().forms().subscribeAsync(5, attrs))
          : client().forms().subscribe(5, attrs);
      assertEquals(Json.parse(response), result);
    }
    assertEquals(snapshot, attrs);
    server.verify(2, postRequestedFor(urlEqualTo("/forms/5/subscribe"))
        .withRequestBody(equalToJson("{\"email\":\"a@x.com\"}"))
        .withHeader("Content-Type", equalTo("application/json")));
  }

  @Test
  @Tag("RES-212")
  void idValidationRejectsNullAndBlankIds() throws Exception {
    try (GistClient client = client()) {
      for (Object id : new Object[] {null, " "}) {
        assertInvalid(
            () -> client.forms().find(id),
            () -> client.forms().findAsync(id),
            "id is required");
      }
      assertInvalid(
          () -> client.forms().subscribe(null, TestSupport.map("email", "a@x.com")),
          () -> client.forms().subscribeAsync(null, TestSupport.map("email", "a@x.com")),
          "id is required");
      assertInvalid(
          () -> client.forms().submissions(null),
          () -> client.forms().submissionsAsync(null),
          "id is required");
    }
    server.verify(0, getRequestedFor(urlEqualTo("/forms")));
    server.verify(0, postRequestedFor(urlEqualTo("/forms/5/subscribe")));
  }

  @Test
  void subscribePreservesNestedFieldsAndReturnsHttp200ErrorsBodyUnchanged()
      throws Exception {
    Map<String, Object> fields = TestSupport.map("email", "a@x.com", "name", "Ada");
    Map<String, Object> fieldsSnapshot = new LinkedHashMap<>(fields);
    Map<String, Object> attrs = TestSupport.map(
        "fields", fields, "consent_to_process", true);
    Map<String, Object> snapshot = new LinkedHashMap<>(attrs);
    server.stubFor(post(urlEqualTo("/forms/5/subscribe"))
        .withRequestBody(equalToJson(
            "{\"fields\":{\"email\":\"a@x.com\",\"name\":\"Ada\"},"
                + "\"consent_to_process\":true}"))
        .willReturn(aResponse().withStatus(200).withBody("{\"errors\":[\"x\"]}")));
    for (boolean async : new boolean[] {false, true}) {
      JsonNode result = async
          ? await(client().forms().subscribeAsync(5, attrs))
          : client().forms().subscribe(5, attrs);
      assertEquals(Json.parse("{\"errors\":[\"x\"]}"), result);
    }
    assertEquals(snapshot, attrs);
    assertEquals(fieldsSnapshot, fields);
    assertFalse(attrs.containsKey("fields_"));
    assertEquals(List.of("email", "name"), new java.util.ArrayList<>(fields.keySet()).subList(0, 2));
    server.verify(2, postRequestedFor(urlEqualTo("/forms/5/subscribe"))
        .withRequestBody(equalToJson(
            "{\"fields\":{\"email\":\"a@x.com\",\"name\":\"Ada\"},"
                + "\"consent_to_process\":true}")));
  }
}
