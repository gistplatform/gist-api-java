package com.getgist.api;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.anyRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.anyUrl;
import static com.github.tomakehurst.wiremock.client.WireMock.delete;
import static com.github.tomakehurst.wiremock.client.WireMock.deleteRequestedFor;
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
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.verification.LoggedRequest;
import java.net.SocketTimeoutException;
import java.time.Duration;
import java.util.ArrayList;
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

/** NewsItems resource contract cases RES-217 through RES-232 and RES-427 through RES-428. */
@ExtendWith(ExecutedCaseTracker.class)
class NewsItemsTest {
  private static final String BASE = "/news_centers/7/news_items";
  private static final String SHIPPING_PATH = "/news_centers/3/news_items/shipping_preview";
  private static final String SHIPPING_PREVIEW =
      "{\"review\":\"shipping-review-token-3\","
          + "\"changes\":["
          + "{\"topic_id\":42,\"idea\":\"open\",\"next_idea\":\"shipped\","
          + "\"post\":\"planned\",\"next_post\":\"planned\",\"state\":\"published\","
          + "\"live_title\":\"Export reports\",\"can_update_both\":true,"
          + "\"notification\":\"followers\",\"stops_release\":false,"
          + "\"shared_release\":false,\"server_note\":\"kept\"},"
          + "{\"topic_id\":57,\"idea\":\"planned\",\"next_idea\":\"shipped\","
          + "\"post\":null,\"next_post\":null,\"state\":null,"
          + "\"live_title\":null,\"can_update_both\":false,"
          + "\"notification\":\"none\",\"stops_release\":false,"
          + "\"shared_release\":false,\"server_note\":\"kept-57\"}"
          + "],\"server_extra\":\"kept\"}";
  private static final String SHIPPING_READ_ONLY = "sk-gist-read-only";
  private static final String SHIPPING_OAUTH_DENIED = "oauth-no-news";
  private static final String SHIPPING_INVALID_RECORD =
      "{\"errors\":[{\"code\":\"invalid_record\","
          + "\"message\":\"Invalid News shipping parameters\"}]}";
  private static final String SHIPPING_READ_ONLY_ERROR =
      "{\"errors\":[{\"code\":\"action_forbidden\","
          + "\"message\":\"This API key is read only\"}]}";
  private static final String SHIPPING_OAUTH_ERROR =
      "{\"errors\":[{\"code\":\"authentication_failed\","
          + "\"message\":\"Invalid access token\"}]}";
  private static final String SHIPPING_UNAVAILABLE =
      "{\"status\":\"error\",\"errors\":\"Unavailable\"}";
  private static final String SHIPPING_RATE_LIMITED = "{\"message\":\"Too many requests\"}";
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

  private static GistClient client(int maxRetries, TestSupport.RecordingPause pause) {
    return client(TestSupport.TOKEN, maxRetries, pause);
  }

  private static GistClient client(
      String token, int maxRetries, TestSupport.RecordingPause pause) {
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
    return client(0, new TestSupport.RecordingPause());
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

  private static void assertJson(String expected, JsonNode actual) throws Exception {
    assertEquals(Json.parse(expected), actual);
  }

  private static boolean hasCause(Throwable failure, Class<? extends Throwable> expected) {
    Throwable current = failure;
    while (current != null) {
      if (expected.isInstance(current)) {
        return true;
      }
      current = current.getCause();
    }
    return false;
  }

  private static void assertNoSecrets(String diagnostic, String... secrets) {
    assertNotNull(diagnostic);
    for (String secret : secrets) {
      assertFalse(diagnostic.contains(secret), "diagnostic contained sensitive data");
    }
  }

  private static void assertApiError(
      Throwable failure,
      Class<? extends ApiError> expectedClass,
      int status,
      String code,
      String message,
      String body) throws Exception {
    ApiError error = assertInstanceOf(expectedClass, failure);
    assertEquals(expectedClass, error.getClass());
    assertEquals(Integer.valueOf(status), error.getStatus());
    assertEquals(code, error.getCode());
    assertEquals(message, error.getMessage());
    assertEquals(body, error.getBody());
  }

  private static void assertLocalFailure(
      boolean async,
      Executable syncCall,
      Supplier<CompletableFuture<?>> asyncCall,
      String message) throws Exception {
    if (!async) {
      IllegalArgumentException error =
          assertThrows(IllegalArgumentException.class, syncCall);
      assertEquals(message, error.getMessage());
    } else {
      CompletableFuture<?> future = asyncCall.get();
      IllegalArgumentException error =
          assertInstanceOf(IllegalArgumentException.class, asyncFailure(future));
      assertEquals(message, error.getMessage());
    }
  }

  private static void assertUnprocessable(
      String message,
      boolean async,
      Executable syncCall,
      Supplier<CompletableFuture<?>> asyncCall) throws Exception {
    if (!async) {
      UnprocessableEntityError error =
          assertThrows(UnprocessableEntityError.class, syncCall);
      assertEquals(message, error.getMessage());
    } else {
      Throwable failure = asyncFailure(asyncCall.get());
      UnprocessableEntityError error =
          assertInstanceOf(UnprocessableEntityError.class, failure);
      assertEquals(message, error.getMessage());
    }
  }

  @Test
  @Tag("RES-217")
  void listRequestsItemsForNewsCenterWithQueryParams() throws Exception {
    server.stubFor(get(urlEqualTo(BASE + "?page=2&per_page=10"))
        .willReturn(aResponse().withStatus(200).withBody(
            "{\"news_items\":[{\"id\":11,\"title\":\"Shipping update\"}],\"page\":{}}")));
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        Page page = async
            ? awaitPage(client.newsItems().listAsync(
                7, TestSupport.map("page", 2, "per_page", 10)))
            : client.newsItems().list(7, TestSupport.map("page", 2, "per_page", 10));
        assertEquals(1, page.size());
        assertEquals(11, page.get(0).get("id").asInt());
        assertEquals("Shipping update", page.get(0).get("title").asText());
      }
    }
    server.verify(2, getRequestedFor(urlEqualTo(BASE + "?page=2&per_page=10")));
  }

  @Test
  @Tag("RES-218")
  void listRejectsNullOrDotNewsCenterIdBeforeIo() throws Exception {
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        assertLocalFailure(
            async,
            () -> client.newsItems().list(null),
            () -> client.newsItems().listAsync(null),
            "news_center_id is required");
        assertLocalFailure(
            async,
            () -> client.newsItems().list(".", TestSupport.map("page", 1)),
            () -> client.newsItems().listAsync(".", TestSupport.map("page", 1)),
            "news_center_id is invalid");
      }
    }
    server.verify(0, anyRequestedFor(anyUrl()));
  }

  @Test
  @Tag("RES-219")
  void findFetchesNewsItemAndUnwrapsEnvelope() throws Exception {
    server.stubFor(get(urlEqualTo(BASE + "/11"))
        .willReturn(aResponse().withStatus(200)
            .withBody("{\"news_item\":{\"id\":11,\"title\":\"Shipping update\"}}")));
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        JsonNode item = async
            ? await(client.newsItems().findAsync(7, 11))
            : client.newsItems().find(7, 11);
        assertEquals(11, item.get("id").asInt());
        assertEquals("Shipping update", item.get("title").asText());
      }
    }
    server.verify(2, getRequestedFor(urlEqualTo(BASE + "/11")));
  }

  @Test
  @Tag("RES-220")
  void findRejectsNullOrDotNewsCenterIdBeforeIo() throws Exception {
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        assertLocalFailure(
            async,
            () -> client.newsItems().find(null, 11),
            () -> client.newsItems().findAsync(null, 11),
            "news_center_id is required");
        assertLocalFailure(
            async,
            () -> client.newsItems().find(".", 11),
            () -> client.newsItems().findAsync(".", 11),
            "news_center_id is invalid");
      }
    }
    server.verify(0, anyRequestedFor(anyUrl()));
  }

  @Test
  @Tag("RES-221")
  void findRejectsNullOrDotIdBeforeIo() throws Exception {
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        assertLocalFailure(
            async,
            () -> client.newsItems().find(7, null),
            () -> client.newsItems().findAsync(7, null),
            "id is required");
        assertLocalFailure(
            async,
            () -> client.newsItems().find(7, "."),
            () -> client.newsItems().findAsync(7, "."),
            "id is invalid");
      }
    }
    server.verify(0, anyRequestedFor(anyUrl()));
  }

  @Test
  @Tag("RES-222")
  void createPostsKeywordAttributesAndUnwrapsNewsItemEnvelope() throws Exception {
    String body = "{\"title\":\"Shipping update\"}";
    for (boolean async : new boolean[] {false, true}) {
      server.resetAll();
      server.stubFor(post(urlEqualTo(BASE))
          .withRequestBody(equalTo(body))
          .willReturn(aResponse().withStatus(201)
              .withBody("{\"news_item\":{\"id\":11,\"title\":\"Shipping update\"}}")));
      try (GistClient client = client()) {
        JsonNode item = async
            ? await(client.newsItems().createAsync(
                7, TestSupport.map("title", "Shipping update")))
            : client.newsItems().create(7, TestSupport.map("title", "Shipping update"));
        assertEquals(11, item.get("id").asInt());
        assertEquals("Shipping update", item.get("title").asText());
      }
      server.verify(1, postRequestedFor(urlEqualTo(BASE))
          .withRequestBody(equalTo(body))
          .withHeader("Content-Type", equalTo("application/json")));
    }
  }

  @Test
  @Tag("RES-223")
  void createRejectsNullOrDotNewsCenterIdBeforeIo() throws Exception {
    Map<String, Object> attrs = TestSupport.map("title", "Shipping update");
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        assertLocalFailure(
            async,
            () -> client.newsItems().create(null, attrs),
            () -> client.newsItems().createAsync(null, attrs),
            "news_center_id is required");
        assertLocalFailure(
            async,
            () -> client.newsItems().create(".", attrs),
            () -> client.newsItems().createAsync(".", attrs),
            "news_center_id is invalid");
      }
    }
    server.verify(0, anyRequestedFor(anyUrl()));
  }

  @Test
  @Tag("RES-224")
  void createRaisesOnHttp200ErrorsBody() throws Exception {
    Map<String, Object> attrs = TestSupport.map("title", "Shipping update");
    for (boolean async : new boolean[] {false, true}) {
      server.resetAll();
      server.stubFor(post(urlEqualTo(BASE))
          .willReturn(aResponse().withStatus(200).withBody("{\"errors\":[\"x\"]}")));
      TestSupport.RecordingPause pause = new TestSupport.RecordingPause();
      try (GistClient client = client(2, pause)) {
        assertUnprocessable(
            "x",
            async,
            () -> client.newsItems().create(7, attrs),
            () -> client.newsItems().createAsync(7, attrs));
      }
      server.verify(1, postRequestedFor(urlEqualTo(BASE)));
      assertTrue(pause.delays.isEmpty());
    }
  }

  @Test
  @Tag("RES-225")
  void updatePatchesKeywordAttributesAndUnwrapsNewsItemEnvelope() throws Exception {
    String body = "{\"title\":\"Updated\"}";
    for (boolean async : new boolean[] {false, true}) {
      server.resetAll();
      server.stubFor(patch(urlEqualTo(BASE + "/11"))
          .withRequestBody(equalTo(body))
          .willReturn(aResponse().withStatus(200)
              .withBody("{\"news_item\":{\"id\":11,\"title\":\"Updated\"}}")));
      try (GistClient client = client()) {
        JsonNode item = async
            ? await(client.newsItems().updateAsync(7, 11, TestSupport.map("title", "Updated")))
            : client.newsItems().update(7, 11, TestSupport.map("title", "Updated"));
        assertEquals(11, item.get("id").asInt());
        assertEquals("Updated", item.get("title").asText());
      }
      server.verify(1, patchRequestedFor(urlEqualTo(BASE + "/11"))
          .withRequestBody(equalTo(body))
          .withHeader("Content-Type", equalTo("application/json")));
    }
  }

  @Test
  @Tag("RES-226")
  void updateRejectsNullOrDotNewsCenterIdBeforeIo() throws Exception {
    Map<String, Object> attrs = TestSupport.map("title", "Updated");
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        assertLocalFailure(
            async,
            () -> client.newsItems().update(null, 11, attrs),
            () -> client.newsItems().updateAsync(null, 11, attrs),
            "news_center_id is required");
        assertLocalFailure(
            async,
            () -> client.newsItems().update(".", 11, attrs),
            () -> client.newsItems().updateAsync(".", 11, attrs),
            "news_center_id is invalid");
      }
    }
    server.verify(0, anyRequestedFor(anyUrl()));
  }

  @Test
  @Tag("RES-227")
  void updateRejectsNullOrDotIdBeforeIo() throws Exception {
    Map<String, Object> attrs = TestSupport.map("title", "Updated");
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        assertLocalFailure(
            async,
            () -> client.newsItems().update(7, null, attrs),
            () -> client.newsItems().updateAsync(7, null, attrs),
            "id is required");
        assertLocalFailure(
            async,
            () -> client.newsItems().update(7, ".", attrs),
            () -> client.newsItems().updateAsync(7, ".", attrs),
            "id is invalid");
      }
    }
    server.verify(0, anyRequestedFor(anyUrl()));
  }

  @Test
  @Tag("RES-228")
  void updateRaisesOnHttp200ErrorsBody() throws Exception {
    Map<String, Object> attrs = TestSupport.map("title", "Updated");
    for (boolean async : new boolean[] {false, true}) {
      server.resetAll();
      server.stubFor(patch(urlEqualTo(BASE + "/11"))
          .willReturn(aResponse().withStatus(200).withBody("{\"errors\":[\"x\"]}")));
      TestSupport.RecordingPause pause = new TestSupport.RecordingPause();
      try (GistClient client = client(2, pause)) {
        assertUnprocessable(
            "x",
            async,
            () -> client.newsItems().update(7, 11, attrs),
            () -> client.newsItems().updateAsync(7, 11, attrs));
      }
      server.verify(1, patchRequestedFor(urlEqualTo(BASE + "/11")));
      assertTrue(pause.delays.isEmpty());
    }
  }

  @Test
  @Tag("RES-229")
  void deleteNewsItemReturnsWholeBody() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      server.resetAll();
      server.stubFor(delete(urlEqualTo(BASE + "/11"))
          .willReturn(aResponse().withStatus(200)
              .withBody("{\"message\":\"News item deleted successfully.\"}")));
      try (GistClient client = client()) {
        JsonNode result = async
            ? await(client.newsItems().deleteAsync(7, 11))
            : client.newsItems().delete(7, 11);
        assertEquals("News item deleted successfully.", result.get("message").asText());
        assertEquals(1, result.size());
      }
      server.verify(1, deleteRequestedFor(urlEqualTo(BASE + "/11")));
    }
  }

  @Test
  @Tag("RES-230")
  void deleteRejectsNullOrDotNewsCenterIdBeforeIo() throws Exception {
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        assertLocalFailure(
            async,
            () -> client.newsItems().delete(null, 11),
            () -> client.newsItems().deleteAsync(null, 11),
            "news_center_id is required");
        assertLocalFailure(
            async,
            () -> client.newsItems().delete(".", 11),
            () -> client.newsItems().deleteAsync(".", 11),
            "news_center_id is invalid");
      }
    }
    server.verify(0, anyRequestedFor(anyUrl()));
  }

  @Test
  @Tag("RES-231")
  void deleteRejectsNullOrDotIdBeforeIo() throws Exception {
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        assertLocalFailure(
            async,
            () -> client.newsItems().delete(7, null),
            () -> client.newsItems().deleteAsync(7, null),
            "id is required");
        assertLocalFailure(
            async,
            () -> client.newsItems().delete(7, "."),
            () -> client.newsItems().deleteAsync(7, "."),
            "id is invalid");
      }
    }
    server.verify(0, anyRequestedFor(anyUrl()));
  }

  @Test
  @Tag("RES-232")
  void deleteRaisesOnHttp200ErrorsBody() throws Exception {
    String message = "Something went wrong. Please try again later.";
    for (boolean async : new boolean[] {false, true}) {
      server.resetAll();
      server.stubFor(delete(urlEqualTo(BASE + "/11"))
          .willReturn(aResponse().withStatus(200)
              .withBody("{\"errors\":[\"" + message + "\"]}")));
      try (GistClient client = client()) {
        assertUnprocessable(
            message,
            async,
            () -> client.newsItems().delete(7, 11),
            () -> client.newsItems().deleteAsync(7, 11));
      }
      server.verify(1, deleteRequestedFor(urlEqualTo(BASE + "/11")));
    }
  }

  @Test
  void localValidationCoversBlankDotDotEncodingAndParentFirstOrder() throws Exception {
    Map<String, Object> attrs = TestSupport.map("title", "x");
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        for (String id : List.of("", "   ")) {
          assertLocalFailure(
              async,
              () -> client.newsItems().find(id, 11),
              () -> client.newsItems().findAsync(id, 11),
              "news_center_id is required");
          assertLocalFailure(
              async,
              () -> client.newsItems().find(7, id),
              () -> client.newsItems().findAsync(7, id),
              "id is required");
          assertLocalFailure(
              async,
              () -> client.newsItems().list(id),
              () -> client.newsItems().listAsync(id),
              "news_center_id is required");
        }
        assertLocalFailure(
            async,
            () -> client.newsItems().find("..", "."),
            () -> client.newsItems().findAsync("..", "."),
            "news_center_id is invalid");
        assertLocalFailure(
            async,
            () -> client.newsItems().update(".", "..", attrs),
            () -> client.newsItems().updateAsync(".", "..", attrs),
            "news_center_id is invalid");
        assertLocalFailure(
            async,
            () -> client.newsItems().update(7, "..", attrs),
            () -> client.newsItems().updateAsync(7, "..", attrs),
            "id is invalid");
        assertLocalFailure(
            async,
            () -> client.newsItems().delete(" ", 11),
            () -> client.newsItems().deleteAsync(" ", 11),
            "news_center_id is required");
        assertLocalFailure(
            async,
            () -> client.newsItems().delete(7, " "),
            () -> client.newsItems().deleteAsync(7, " "),
            "id is required");
      }
      server.stubFor(get(urlEqualTo("/news_centers/7%2F8/news_items/11%2E2"))
          .willReturn(aResponse().withStatus(200)
              .withBody("{\"news_item\":{\"id\":\"11.2\"}}")));
      for (boolean async : new boolean[] {false, true}) {
        JsonNode item = async
            ? await(client.newsItems().findAsync("7/8", "11.2"))
            : client.newsItems().find("7/8", "11.2");
        assertEquals("11.2", item.get("id").asText());
      }
      server.stubFor(get(urlEqualTo(BASE))
          .willReturn(aResponse().withStatus(200).withBody("{\"news_items\":[]}")));
      assertEquals(0, client.newsItems().list(7).size());
      assertEquals(0, client.newsItems().listAsync(7).get(5, TimeUnit.SECONDS).size());
    }
  }

  @Test
  void attributesAndQueryInputsAreNotMutatedAcrossSyncAndAsync() throws Exception {
    Map<String, Object> en = new LinkedHashMap<>();
    en.put("title", "Shipping update");
    Map<String, Object> translations = new LinkedHashMap<>();
    translations.put("en", en);
    List<String> labels = new ArrayList<>(List.of("launch"));
    Map<String, Object> attrs = new LinkedHashMap<>();
    attrs.put("translations", translations);
    attrs.put("labels", labels);
    attrs.put("is_pinned", true);
    String expectedBody = "{\"translations\":{\"en\":{\"title\":\"Shipping update\"}},"
        + "\"labels\":[\"launch\"],\"is_pinned\":true}";
    Map<String, Object> query = TestSupport.map(
        "page", 2,
        "per_page", 10,
        "status", "draft",
        "order_by", "updated_at",
        "order", "asc",
        "unused", null);
    Map<String, Object> querySnapshot = new LinkedHashMap<>(query);
    String listUrl = BASE
        + "?page=2&per_page=10&status=draft&order_by=updated_at&order=asc";

    server.stubFor(get(urlEqualTo(listUrl))
        .willReturn(aResponse().withStatus(200).withBody("{\"news_items\":[]}")));
    server.stubFor(post(urlEqualTo(BASE))
        .willReturn(aResponse().withStatus(201).withBody("{\"news_item\":{\"id\":11}}")));
    server.stubFor(patch(urlEqualTo(BASE + "/11"))
        .willReturn(aResponse().withStatus(200).withBody("{\"news_item\":{\"id\":11}}")));

    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        Page page = async ? awaitPage(client.newsItems().listAsync(7, query))
            : client.newsItems().list(7, query);
        assertEquals(0, page.size());
        JsonNode created = async ? await(client.newsItems().createAsync(7, attrs))
            : client.newsItems().create(7, attrs);
        assertEquals(11, created.get("id").asInt());
        JsonNode updated = async ? await(client.newsItems().updateAsync(7, 11, attrs))
            : client.newsItems().update(7, 11, attrs);
        assertEquals(11, updated.get("id").asInt());
      }
    }
    assertEquals(querySnapshot, query);
    assertEquals(3, attrs.size());
    assertSame(translations, attrs.get("translations"));
    assertSame(en, translations.get("en"));
    assertEquals("Shipping update", en.get("title"));
    assertSame(labels, attrs.get("labels"));
    assertEquals(List.of("launch"), labels);
    server.verify(2, getRequestedFor(urlEqualTo(listUrl)));
    server.verify(2, postRequestedFor(urlEqualTo(BASE))
        .withRequestBody(equalTo(expectedBody)));
    server.verify(2, patchRequestedFor(urlEqualTo(BASE + "/11"))
        .withRequestBody(equalTo(expectedBody)));
  }

  @Test
  @Tag("RES-427")
  void shippingPreviewOrdersIdeaIdsAndUnwrapsPreviewWithoutPublishing() throws Exception {
    String payload = "{\"idea_ids\":[42,57],\"ship_posts_on_publish\":false}";
    server.stubFor(post(urlEqualTo(SHIPPING_PATH))
        .withRequestBody(equalTo(payload))
        .willReturn(aResponse().withStatus(200).withBody(
            "{\"preview\":" + SHIPPING_PREVIEW + ",\"outer_extra\":\"ignored\"}")));
    List<Object> ideaIds = new ArrayList<>(List.of(42, 57));
    Map<String, Object> attrs = new LinkedHashMap<>();
    attrs.put("idea_ids", ideaIds);
    attrs.put("ship_posts_on_publish", false);
    Map<String, Object> snapshot = new LinkedHashMap<>(attrs);
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        JsonNode preview = async
            ? await(client.newsItems().shippingPreviewAsync(3, attrs))
            : client.newsItems().shippingPreview(3, attrs);
        assertJson(SHIPPING_PREVIEW, preview);
        assertNull(preview.get("preview"));
        assertNull(preview.get("outer_extra"));
        assertEquals("shipping-review-token-3", preview.get("review").asText());
        assertEquals(2, preview.get("changes").size());
        assertEquals(42, preview.get("changes").get(0).get("topic_id").asInt());
        assertEquals(57, preview.get("changes").get(1).get("topic_id").asInt());
        assertEquals("kept", preview.get("changes").get(0).get("server_note").asText());
        assertEquals("kept-57", preview.get("changes").get(1).get("server_note").asText());
        assertEquals("kept", preview.get("server_extra").asText());
      }
    }
    assertEquals(snapshot, attrs);
    assertSame(ideaIds, attrs.get("idea_ids"));
    assertEquals(List.of(42, 57), ideaIds);
    List<LoggedRequest> requests = server.findAll(postRequestedFor(urlEqualTo(SHIPPING_PATH)));
    assertEquals(2, requests.size());
    for (LoggedRequest request : requests) {
      assertEquals("Bearer " + TestSupport.TOKEN, request.getHeader("Authorization"));
      assertEquals("application/json", request.getHeader("Content-Type"));
      assertEquals("application/json", request.getHeader("Accept"));
      assertTrue(
          request.getHeader("User-Agent").startsWith("gist-api-java/1.1.0 java/"),
          request.getHeader("User-Agent"));
      assertEquals(payload, request.getBodyAsString());
    }
    server.verify(0, anyRequestedFor(urlMatching(".*\\?.*")));
    server.verify(0, getRequestedFor(anyUrl()));
    server.verify(0, patchRequestedFor(anyUrl()));
    server.verify(0, deleteRequestedFor(anyUrl()));
    server.verify(0, postRequestedFor(urlMatching(".*/news_items/\\d+.*")));
    server.verify(0, anyRequestedFor(urlMatching(".*/publish.*")));
    server.verify(2, postRequestedFor(urlEqualTo(SHIPPING_PATH))
        .withRequestBody(equalTo(payload)));
    server.verify(2, anyRequestedFor(anyUrl()));
  }

  @Test
  @Tag("RES-428")
  void shippingPreviewOmitsFalseRejectsLocalInputsAndCoversPermissionsRetriesAndTimeouts()
      throws Exception {
    Map<String, Object> omittedAttrs =
        TestSupport.map("idea_ids", new ArrayList<>(List.of(57, 42)));
    Map<String, Object> omittedSnapshot = new LinkedHashMap<>(omittedAttrs);
    String omittedPayload = "{\"idea_ids\":[57,42]}";
    server.stubFor(post(urlEqualTo(SHIPPING_PATH))
        .withRequestBody(equalTo(omittedPayload))
        .willReturn(aResponse().withStatus(200)
            .withBody("{\"preview\":" + SHIPPING_PREVIEW + "}")));
    String encodedPath =
        "/news_centers/launch%2F3%20%2B%40%2Ev1/news_items/shipping_preview";
    String duplicatePayload = "{\"idea_ids\":[42,42]}";
    server.stubFor(post(urlEqualTo(encodedPath))
        .withRequestBody(equalTo(duplicatePayload))
        .willReturn(aResponse().withStatus(422).withBody(SHIPPING_INVALID_RECORD)));
    String emptyPayload = "{\"idea_ids\":[]}";
    server.stubFor(post(urlEqualTo(SHIPPING_PATH))
        .withRequestBody(equalTo(emptyPayload))
        .willReturn(aResponse().withStatus(422).withBody(SHIPPING_INVALID_RECORD)));
    String nonBooleanPayload =
        "{\"idea_ids\":[43],\"ship_posts_on_publish\":\"false\"}";
    server.stubFor(post(urlEqualTo(SHIPPING_PATH))
        .withRequestBody(equalTo(nonBooleanPayload))
        .willReturn(aResponse().withStatus(422).withBody(SHIPPING_INVALID_RECORD)));
    String extraKeyPayload = "{\"idea_ids\":[44],\"note\":\"kept\"}";
    server.stubFor(post(urlEqualTo(SHIPPING_PATH))
        .withRequestBody(equalTo(extraKeyPayload))
        .willReturn(aResponse().withStatus(422).withBody(SHIPPING_INVALID_RECORD)));
    String readOnlyPayload =
        "{\"idea_ids\":[7],\"ship_posts_on_publish\":false}";
    server.stubFor(post(urlEqualTo(SHIPPING_PATH))
        .withRequestBody(equalTo(readOnlyPayload))
        .withHeader("Authorization", equalTo("Bearer " + SHIPPING_READ_ONLY))
        .willReturn(aResponse().withStatus(403).withBody(SHIPPING_READ_ONLY_ERROR)));
    String oauthPayload = "{\"idea_ids\":[8]}";
    server.stubFor(post(urlEqualTo(SHIPPING_PATH))
        .withRequestBody(equalTo(oauthPayload))
        .withHeader("Authorization", equalTo("Bearer " + SHIPPING_OAUTH_DENIED))
        .willReturn(aResponse().withStatus(401).withBody(SHIPPING_OAUTH_ERROR)));
    String retryPayload =
        "{\"idea_ids\":[101,102],\"ship_posts_on_publish\":false}";
    String retryScenario = "news-shipping-preview-429";
    server.stubFor(post(urlEqualTo(SHIPPING_PATH))
        .withRequestBody(equalTo(retryPayload))
        .inScenario(retryScenario)
        .whenScenarioStateIs(STARTED)
        .willSetStateTo("sync-success")
        .willReturn(aResponse().withStatus(429).withBody(SHIPPING_RATE_LIMITED)));
    server.stubFor(post(urlEqualTo(SHIPPING_PATH))
        .withRequestBody(equalTo(retryPayload))
        .inScenario(retryScenario)
        .whenScenarioStateIs("sync-success")
        .willSetStateTo("async-rate")
        .willReturn(aResponse().withStatus(200)
            .withBody("{\"preview\":" + SHIPPING_PREVIEW + "}")));
    server.stubFor(post(urlEqualTo(SHIPPING_PATH))
        .withRequestBody(equalTo(retryPayload))
        .inScenario(retryScenario)
        .whenScenarioStateIs("async-rate")
        .willSetStateTo("async-success")
        .willReturn(aResponse().withStatus(429).withBody(SHIPPING_RATE_LIMITED)));
    server.stubFor(post(urlEqualTo(SHIPPING_PATH))
        .withRequestBody(equalTo(retryPayload))
        .inScenario(retryScenario)
        .whenScenarioStateIs("async-success")
        .willReturn(aResponse().withStatus(200)
            .withBody("{\"preview\":" + SHIPPING_PREVIEW + "}")));
    String unavailablePayload = "{\"idea_ids\":[201]}";
    server.stubFor(post(urlEqualTo(SHIPPING_PATH))
        .withRequestBody(equalTo(unavailablePayload))
        .willReturn(aResponse().withStatus(503).withBody(SHIPPING_UNAVAILABLE)));
    Map<String, Object> baseAttrs =
        TestSupport.map("idea_ids", new ArrayList<>(List.of(42)));
    Map<String, Object> duplicateAttrs =
        TestSupport.map("idea_ids", new ArrayList<>(List.of(42, 42)));
    Map<String, Object> emptyAttrs = TestSupport.map("idea_ids", new ArrayList<>());
    Map<String, Object> nonBooleanAttrs = TestSupport.map(
        "idea_ids", new ArrayList<>(List.of(43)), "ship_posts_on_publish", "false");
    Map<String, Object> extraKeyAttrs = TestSupport.map(
        "idea_ids", new ArrayList<>(List.of(44)), "note", "kept");
    Map<String, Object> readOnlyAttrs = TestSupport.map(
        "idea_ids", new ArrayList<>(List.of(7)), "ship_posts_on_publish", false);
    Map<String, Object> oauthAttrs =
        TestSupport.map("idea_ids", new ArrayList<>(List.of(8)));
    Map<String, Object> retryAttrs = TestSupport.map(
        "idea_ids", new ArrayList<>(List.of(101, 102)), "ship_posts_on_publish", false);
    Map<String, Object> failAttrs =
        TestSupport.map("idea_ids", new ArrayList<>(List.of(201)));
    TestSupport.RecordingPause pause = new TestSupport.RecordingPause();
    try (GistClient client = client();
        GistClient readOnly = client(SHIPPING_READ_ONLY, 0, pause);
        GistClient oauth = client(SHIPPING_OAUTH_DENIED, 0, pause);
        GistClient retrying = client(TestSupport.TOKEN, 2, pause)) {
      for (boolean async : new boolean[] {false, true}) {
        for (Object invalid : new Object[] {null, "", " "}) {
          assertLocalFailure(
              async,
              () -> client.newsItems().shippingPreview(invalid, baseAttrs),
              () -> client.newsItems().shippingPreviewAsync(invalid, baseAttrs),
              "news_center_id is required");
        }
        for (String invalid : new String[] {".", ".."}) {
          assertLocalFailure(
              async,
              () -> client.newsItems().shippingPreview(invalid, baseAttrs),
              () -> client.newsItems().shippingPreviewAsync(invalid, baseAttrs),
              "news_center_id is invalid");
        }
        List<Object> reviewIdeas = new ArrayList<>(List.of(42));
        Map<String, Object> withReview = new LinkedHashMap<>();
        withReview.put("idea_ids", reviewIdeas);
        withReview.put("shipping_review", "never-send");
        Map<String, Object> reviewSnapshot = new LinkedHashMap<>(withReview);
        assertLocalFailure(
            async,
            () -> client.newsItems().shippingPreview(3, withReview),
            () -> client.newsItems().shippingPreviewAsync(3, withReview),
            "shipping_review is not accepted");
        assertEquals(reviewSnapshot, withReview);
        assertSame(reviewIdeas, withReview.get("idea_ids"));
        assertEquals(List.of(42), reviewIdeas);

        Map<String, Object> extraWithReview = new LinkedHashMap<>();
        extraWithReview.put("idea_ids", new ArrayList<>(List.of(42)));
        extraWithReview.put("note", "kept");
        extraWithReview.put("shipping_review", "never-send");
        Map<String, Object> extraSnapshot = new LinkedHashMap<>(extraWithReview);
        assertLocalFailure(
            async,
            () -> client.newsItems().shippingPreview(3, extraWithReview),
            () -> client.newsItems().shippingPreviewAsync(3, extraWithReview),
            "shipping_review is not accepted");
        assertEquals(extraSnapshot, extraWithReview);
      }
      server.verify(0, anyRequestedFor(anyUrl()));

      for (boolean async : new boolean[] {false, true}) {
        JsonNode preview = async
            ? await(client.newsItems().shippingPreviewAsync(3, omittedAttrs))
            : client.newsItems().shippingPreview(3, omittedAttrs);
        assertJson(SHIPPING_PREVIEW, preview);
        assertNull(preview.get("preview"));
      }
      assertEquals(omittedSnapshot, omittedAttrs);
      assertEquals(List.of(57, 42), omittedAttrs.get("idea_ids"));

      for (boolean async : new boolean[] {false, true}) {
        Throwable encoded = callFailure(
            async,
            () -> client.newsItems().shippingPreview("launch/3 +@.v1", duplicateAttrs),
            () -> client.newsItems().shippingPreviewAsync("launch/3 +@.v1", duplicateAttrs));
        assertApiError(
            encoded, UnprocessableEntityError.class, 422, "invalid_record",
            "Invalid News shipping parameters", SHIPPING_INVALID_RECORD);
        UnprocessableEntityError encodedError =
            assertInstanceOf(UnprocessableEntityError.class, encoded);
        assertEquals(1, encodedError.getErrors().size());
        assertEquals("invalid_record", encodedError.getErrors().get(0).get("code").asText());
        assertEquals(
            "Invalid News shipping parameters",
            encodedError.getErrors().get(0).get("message").asText());
        assertEquals(List.of(42, 42), duplicateAttrs.get("idea_ids"));

        for (Map<String, Object> invalid : List.of(
            emptyAttrs, nonBooleanAttrs, extraKeyAttrs)) {
          Throwable failure = callFailure(
              async,
              () -> client.newsItems().shippingPreview(3, invalid),
              () -> client.newsItems().shippingPreviewAsync(3, invalid));
          assertApiError(
              failure, UnprocessableEntityError.class, 422, "invalid_record",
              "Invalid News shipping parameters", SHIPPING_INVALID_RECORD);
        }

        Throwable readonlyFailure = callFailure(
            async,
            () -> readOnly.newsItems().shippingPreview(3, readOnlyAttrs),
            () -> readOnly.newsItems().shippingPreviewAsync(3, readOnlyAttrs));
        assertApiError(
            readonlyFailure, PermissionError.class, 403, "action_forbidden",
            "This API key is read only", SHIPPING_READ_ONLY_ERROR);
        assertNoSecrets(readonlyFailure.getMessage(), SHIPPING_READ_ONLY);

        Throwable oauthFailure = callFailure(
            async,
            () -> oauth.newsItems().shippingPreview(3, oauthAttrs),
            () -> oauth.newsItems().shippingPreviewAsync(3, oauthAttrs));
        assertApiError(
            oauthFailure, AuthenticationError.class, 401, "authentication_failed",
            "Invalid access token", SHIPPING_OAUTH_ERROR);
        assertNoSecrets(oauthFailure.getMessage(), SHIPPING_OAUTH_DENIED);

        pause.clear();
        JsonNode retried = async
            ? await(retrying.newsItems().shippingPreviewAsync(3, retryAttrs))
            : retrying.newsItems().shippingPreview(3, retryAttrs);
        assertJson(SHIPPING_PREVIEW, retried);
        assertEquals(1, pause.delays.size());
        assertEquals(Duration.ofSeconds(1), pause.delays.get(0));
        pause.clear();

        Throwable failedFailure = callFailure(
            async,
            () -> retrying.newsItems().shippingPreview(3, failAttrs),
            () -> retrying.newsItems().shippingPreviewAsync(3, failAttrs));
        ServerError failedError = assertInstanceOf(ServerError.class, failedFailure);
        assertEquals(Integer.valueOf(503), failedError.getStatus());
        assertEquals("Unavailable", failedError.getMessage());
        assertTrue(pause.delays.isEmpty());
        assertNoSecrets(failedError.getMessage(), TestSupport.TOKEN);
      }
      assertTrue(pause.delays.isEmpty());
      for (GistClient instance : List.of(client, readOnly, oauth, retrying)) {
        assertNoSecrets(
            instance.toString(), TestSupport.TOKEN, SHIPPING_READ_ONLY, SHIPPING_OAUTH_DENIED);
        assertNoSecrets(
            instance.newsItems().toString(),
            TestSupport.TOKEN, SHIPPING_READ_ONLY, SHIPPING_OAUTH_DENIED);
      }
    }

    Map<String, Object> timeoutAttrs =
        TestSupport.map("idea_ids", new ArrayList<>(List.of(202)));
    for (boolean async : new boolean[] {false, true}) {
      TestSupport.RecordingPause timeoutPause = new TestSupport.RecordingPause();
      try (LocalHttpFixture fixture = LocalHttpFixture.stallHeaders()) {
        try (GistClient timeoutClient =
            TestSupport.clientBuilder(fixture.baseUrl(), 2, timeoutPause)
                .readTimeout(Duration.ofMillis(150))
                .build()) {
          Throwable timeoutFailure = callFailure(
              async,
              () -> timeoutClient.newsItems().shippingPreview(3, timeoutAttrs),
              () -> timeoutClient.newsItems().shippingPreviewAsync(3, timeoutAttrs));
          ConnectionError timeoutError = assertInstanceOf(ConnectionError.class, timeoutFailure);
          assertNotNull(timeoutError.getCause());
          assertTrue(
              hasCause(timeoutError, SocketTimeoutException.class),
              String.valueOf(timeoutError.getCause()));
          assertNoSecrets(timeoutError.getMessage(), TestSupport.TOKEN);
          assertTrue(timeoutPause.delays.isEmpty());
        }
        assertEquals(1, fixture.connectionCount());
        assertEquals(1, fixture.requests().size());
        assertTrue(
            fixture.requests().get(0).startsWith(
                "POST /news_centers/3/news_items/shipping_preview "),
            fixture.requests().get(0));
      }
    }

    server.verify(2, postRequestedFor(urlEqualTo(SHIPPING_PATH))
        .withRequestBody(equalTo(omittedPayload))
        .withHeader("Authorization", equalTo("Bearer " + TestSupport.TOKEN))
        .withHeader("Content-Type", equalTo("application/json")));
    server.verify(2, postRequestedFor(urlEqualTo(encodedPath))
        .withRequestBody(equalTo(duplicatePayload))
        .withHeader("Content-Type", equalTo("application/json")));
    for (String payload : List.of(emptyPayload, nonBooleanPayload, extraKeyPayload)) {
      server.verify(2, postRequestedFor(urlEqualTo(SHIPPING_PATH))
          .withRequestBody(equalTo(payload))
          .withHeader("Authorization", equalTo("Bearer " + TestSupport.TOKEN))
          .withHeader("Content-Type", equalTo("application/json")));
    }
    server.verify(2, postRequestedFor(urlEqualTo(SHIPPING_PATH))
        .withRequestBody(equalTo(readOnlyPayload))
        .withHeader("Authorization", equalTo("Bearer " + SHIPPING_READ_ONLY))
        .withHeader("Content-Type", equalTo("application/json")));
    server.verify(2, postRequestedFor(urlEqualTo(SHIPPING_PATH))
        .withRequestBody(equalTo(oauthPayload))
        .withHeader("Authorization", equalTo("Bearer " + SHIPPING_OAUTH_DENIED))
        .withHeader("Content-Type", equalTo("application/json")));
    server.verify(4, postRequestedFor(urlEqualTo(SHIPPING_PATH))
        .withRequestBody(equalTo(retryPayload))
        .withHeader("Content-Type", equalTo("application/json")));
    server.verify(2, postRequestedFor(urlEqualTo(SHIPPING_PATH))
        .withRequestBody(equalTo(unavailablePayload))
        .withHeader("Content-Type", equalTo("application/json")));
    server.verify(0, anyRequestedFor(urlMatching(".*\\?.*")));
    server.verify(0, getRequestedFor(anyUrl()));
    server.verify(0, patchRequestedFor(anyUrl()));
    server.verify(0, deleteRequestedFor(anyUrl()));
    server.verify(0, postRequestedFor(urlMatching(".*/news_items/\\d+.*")));
    server.verify(0, anyRequestedFor(urlMatching(".*/publish.*")));
    List<LoggedRequest> posts = server.findAll(postRequestedFor(anyUrl()));
    assertEquals(20, posts.size());
    for (LoggedRequest request : posts) {
      assertFalse(request.getBodyAsString().contains("shipping_review"));
    }
    server.verify(20, anyRequestedFor(anyUrl()));
  }

  @Test
  void shippingPreviewRaisesOnHttp200ErrorsBody() throws Exception {
    String message = "Something went wrong. Please try again later.";
    Map<String, Object> attrs = TestSupport.map("idea_ids", List.of(42));
    for (boolean async : new boolean[] {false, true}) {
      server.resetAll();
      server.stubFor(post(urlEqualTo(SHIPPING_PATH))
          .willReturn(aResponse().withStatus(200)
              .withBody("{\"errors\":[\"" + message + "\"]}")));
      try (GistClient client = client()) {
        assertUnprocessable(
            message,
            async,
            () -> client.newsItems().shippingPreview(3, attrs),
            () -> client.newsItems().shippingPreviewAsync(3, attrs));
      }
      server.verify(1, postRequestedFor(urlEqualTo(SHIPPING_PATH)));
    }
  }

  @Test
  void shippingPreviewLostResponseMakesOneAttemptWithRetriesEnabled() throws Exception {
    Map<String, Object> attrs = TestSupport.map("idea_ids", List.of(202));
    for (boolean async : new boolean[] {false, true}) {
      TestSupport.RecordingPause pause = new TestSupport.RecordingPause();
      try (LocalHttpFixture fixture = LocalHttpFixture.closeWithoutResponse();
          GistClient client =
              TestSupport.clientBuilder(fixture.baseUrl(), 2, pause).build()) {
        Throwable failure = callFailure(
            async,
            () -> client.newsItems().shippingPreview(3, attrs),
            () -> client.newsItems().shippingPreviewAsync(3, attrs));
        ConnectionError error = assertInstanceOf(ConnectionError.class, failure);
        assertNotNull(error.getCause());
        assertEquals(1, fixture.connectionCount());
        assertEquals(1, fixture.requests().size());
        assertTrue(
            fixture.requests().get(0).startsWith(
                "POST /news_centers/3/news_items/shipping_preview "),
            fixture.requests().get(0));
        assertTrue(pause.delays.isEmpty());
      }
    }
  }

  @Test
  void shippingPreviewAsyncCancellationMarksFutureCancelledWithoutReplay()
      throws Exception {
    Map<String, Object> attrs = TestSupport.map("idea_ids", List.of(202));
    TestSupport.RecordingPause pause = new TestSupport.RecordingPause();
    try (LocalHttpFixture fixture = LocalHttpFixture.stallHeaders();
        GistClient client =
            TestSupport.clientBuilder(fixture.baseUrl(), 2, pause).build()) {
      CompletableFuture<JsonNode> future =
          client.newsItems().shippingPreviewAsync(3, attrs);
      assertTrue(fixture.awaitRequestReceived(2, TimeUnit.SECONDS));
      assertTrue(future.cancel(true));
      assertTrue(future.isCancelled());
      Thread.sleep(150);
      assertEquals(1, fixture.connectionCount());
      assertTrue(pause.delays.isEmpty());
      assertEquals(1, fixture.requests().size());
      assertTrue(
          fixture.requests().get(0).startsWith(
              "POST /news_centers/3/news_items/shipping_preview "),
          fixture.requests().get(0));
    }
  }
}
