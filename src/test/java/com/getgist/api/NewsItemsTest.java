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
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.github.tomakehurst.wiremock.WireMockServer;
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

/** NewsItems resource contract cases RES-217 through RES-232, sync and async. */
@ExtendWith(ExecutedCaseTracker.class)
class NewsItemsTest {
  private static final String BASE = "/news_centers/7/news_items";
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
    return TestSupport.clientBuilder(server.baseUrl(), maxRetries, pause).build();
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
}
