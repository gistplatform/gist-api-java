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
import static org.junit.jupiter.api.Assertions.assertFalse;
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

/** Articles resource contract cases RES-001 through RES-014, sync and async through GistClient. */
@ExtendWith(ExecutedCaseTracker.class)
class ArticlesTest {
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

  private static Page nextPage(Page page, boolean async) throws Exception {
    return async ? page.nextPageAsync().get(5, TimeUnit.SECONDS) : page.nextPage();
  }

  @Test
  @Tag("RES-001")
  void listRequestsQueryParamsAndFollowsPageNextLink() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      server.resetAll();
      server.stubFor(get(urlEqualTo("/articles?page=1&per_page=10"))
          .willReturn(aResponse().withStatus(200).withBody(
              "{\"articles\":[{\"id\":1,\"slug_id\":\"how-to\"}],"
                  + "\"page\":{\"next\":\"https://api.getgist.com/articles?page=2\"}}")));
      server.stubFor(get(urlEqualTo("/articles?page=2"))
          .willReturn(aResponse().withStatus(200)
              .withBody("{\"articles\":[{\"id\":2,\"slug_id\":\"next-article\"}]}")));
      try (GistClient client = client()) {
        Page page = async
            ? awaitPage(client.articles().listAsync(TestSupport.map("page", 1, "per_page", 10)))
            : client.articles().list(TestSupport.map("page", 1, "per_page", 10));
        assertEquals(1, page.size());
        assertEquals(1, page.get(0).get("id").asInt());
        assertEquals("how-to", page.get(0).get("slug_id").asText());
        assertTrue(page.hasNextPage());
        Page second = nextPage(page, async);
        assertEquals(1, second.size());
        assertEquals(2, second.get(0).get("id").asInt());
        assertEquals("next-article", second.get(0).get("slug_id").asText());
      }
      server.verify(1, getRequestedFor(urlEqualTo("/articles?page=1&per_page=10")));
      server.verify(1, getRequestedFor(urlEqualTo("/articles?page=2")));
    }
  }

  @Test
  @Tag("RES-002")
  void findFetchesArticleBySlugIdAndUnwrapsEnvelope() throws Exception {
    server.stubFor(get(urlEqualTo("/articles/how-to"))
        .willReturn(aResponse().withStatus(200)
            .withBody("{\"article\":{\"id\":1,\"slug_id\":\"how-to\"}}")));
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        JsonNode article = async
            ? await(client.articles().findAsync("how-to"))
            : client.articles().find("how-to");
        assertEquals(1, article.get("id").asInt());
        assertEquals("how-to", article.get("slug_id").asText());
      }
    }
    server.verify(2, getRequestedFor(urlEqualTo("/articles/how-to")));
  }

  @Test
  @Tag("RES-003")
  void findRejectsNullOrDotIdBeforeIo() throws Exception {
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        assertLocalFailure(
            async,
            () -> client.articles().find(null),
            () -> client.articles().findAsync(null),
            "id is required");
        assertLocalFailure(
            async,
            () -> client.articles().find("."),
            () -> client.articles().findAsync("."),
            "id is invalid");
      }
    }
    server.verify(0, anyRequestedFor(anyUrl()));
  }

  @Test
  @Tag("RES-004")
  void createPostsKeywordAttributesAndUnwrapsArticleEnvelope() throws Exception {
    String body = "{\"translations\":{\"en\":{\"title\":\"How to\"}}}";
    for (boolean async : new boolean[] {false, true}) {
      server.resetAll();
      server.stubFor(post(urlEqualTo("/articles"))
          .withRequestBody(equalTo(body))
          .willReturn(aResponse().withStatus(201)
              .withBody("{\"article\":{\"id\":1,\"title\":\"How to\"}}")));
      Map<String, Object> attrs = TestSupport.map(
          "translations", TestSupport.map("en", TestSupport.map("title", "How to")));
      try (GistClient client = client()) {
        JsonNode article = async
            ? await(client.articles().createAsync(attrs))
            : client.articles().create(attrs);
        assertEquals(1, article.get("id").asInt());
        assertEquals("How to", article.get("title").asText());
      }
      server.verify(1, postRequestedFor(urlEqualTo("/articles"))
          .withRequestBody(equalTo(body))
          .withHeader("Content-Type", equalTo("application/json")));
    }
  }

  @Test
  @Tag("RES-005")
  void createRaisesOnHttp200ErrorsBody() throws Exception {
    TestSupport.RecordingPause pause = new TestSupport.RecordingPause();
    for (boolean async : new boolean[] {false, true}) {
      server.resetAll();
      server.stubFor(post(urlEqualTo("/articles"))
          .willReturn(aResponse().withStatus(200).withBody("{\"errors\":[\"x\"]}")));
      Map<String, Object> attrs = TestSupport.map(
          "translations", TestSupport.map("en", TestSupport.map("title", "How to")));
      try (GistClient client = client(2, pause)) {
        if (!async) {
          UnprocessableEntityError error = assertThrows(
              UnprocessableEntityError.class, () -> client.articles().create(attrs));
          assertEquals("x", error.getMessage());
          assertEquals(Integer.valueOf(200), error.getStatus());
        } else {
          Throwable failure = asyncFailure(client.articles().createAsync(attrs));
          UnprocessableEntityError error =
              assertInstanceOf(UnprocessableEntityError.class, failure);
          assertEquals("x", error.getMessage());
          assertEquals(Integer.valueOf(200), error.getStatus());
        }
      }
      server.verify(1, postRequestedFor(urlEqualTo("/articles")));
      assertTrue(pause.delays.isEmpty());
    }
  }

  @Test
  @Tag("RES-006")
  void updatePatchesKeywordAttributesAndUnwrapsArticleEnvelope() throws Exception {
    String body = "{\"title\":\"Updated\"}";
    for (boolean async : new boolean[] {false, true}) {
      server.resetAll();
      server.stubFor(patch(urlEqualTo("/articles/how-to"))
          .withRequestBody(equalTo(body))
          .willReturn(aResponse().withStatus(200)
              .withBody("{\"article\":{\"id\":1,\"title\":\"Updated\"}}")));
      try (GistClient client = client()) {
        JsonNode article = async
            ? await(client.articles().updateAsync("how-to", TestSupport.map("title", "Updated")))
            : client.articles().update("how-to", TestSupport.map("title", "Updated"));
        assertEquals(1, article.get("id").asInt());
        assertEquals("Updated", article.get("title").asText());
      }
      server.verify(1, patchRequestedFor(urlEqualTo("/articles/how-to"))
          .withRequestBody(equalTo(body))
          .withHeader("Content-Type", equalTo("application/json")));
    }
  }

  @Test
  @Tag("RES-007")
  void updateRejectsNullOrDotIdBeforeIo() throws Exception {
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        assertLocalFailure(
            async,
            () -> client.articles().update(null, TestSupport.map("title", "Updated")),
            () -> client.articles().updateAsync(null, TestSupport.map("title", "Updated")),
            "id is required");
        assertLocalFailure(
            async,
            () -> client.articles().update(".", TestSupport.map("title", "Updated")),
            () -> client.articles().updateAsync(".", TestSupport.map("title", "Updated")),
            "id is invalid");
      }
    }
    server.verify(0, anyRequestedFor(anyUrl()));
  }

  @Test
  @Tag("RES-008")
  void updateRaisesOnHttp200ErrorsBody() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      server.resetAll();
      server.stubFor(patch(urlEqualTo("/articles/how-to"))
          .willReturn(aResponse().withStatus(200).withBody("{\"errors\":[\"x\"]}")));
      try (GistClient client = client()) {
        if (!async) {
          UnprocessableEntityError error = assertThrows(
              UnprocessableEntityError.class,
              () -> client.articles().update("how-to", TestSupport.map("title", "Updated")));
          assertEquals("x", error.getMessage());
        } else {
          Throwable failure = asyncFailure(
              client.articles().updateAsync("how-to", TestSupport.map("title", "Updated")));
          UnprocessableEntityError error =
              assertInstanceOf(UnprocessableEntityError.class, failure);
          assertEquals("x", error.getMessage());
        }
      }
      server.verify(1, patchRequestedFor(urlEqualTo("/articles/how-to")));
    }
  }

  @Test
  @Tag("RES-009")
  void deleteArticleReturnsWholeBody() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      server.resetAll();
      server.stubFor(delete(urlEqualTo("/articles/how-to"))
          .willReturn(aResponse().withStatus(200)
              .withBody("{\"message\":\"Article deleted successfully.\"}")));
      try (GistClient client = client()) {
        JsonNode result = async
            ? await(client.articles().deleteAsync("how-to"))
            : client.articles().delete("how-to");
        assertEquals("Article deleted successfully.", result.get("message").asText());
        assertEquals(1, result.size());
      }
      server.verify(1, deleteRequestedFor(urlEqualTo("/articles/how-to")));
    }
  }

  @Test
  @Tag("RES-010")
  void deleteRejectsNullOrDotIdBeforeIo() throws Exception {
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        assertLocalFailure(
            async,
            () -> client.articles().delete(null),
            () -> client.articles().deleteAsync(null),
            "id is required");
        assertLocalFailure(
            async,
            () -> client.articles().delete("."),
            () -> client.articles().deleteAsync("."),
            "id is invalid");
      }
    }
    server.verify(0, anyRequestedFor(anyUrl()));
  }

  @Test
  @Tag("RES-011")
  void deleteRaisesOnHttp200ErrorsBody() throws Exception {
    String message = "Something went wrong. Please try again later.";
    for (boolean async : new boolean[] {false, true}) {
      server.resetAll();
      server.stubFor(delete(urlEqualTo("/articles/how-to"))
          .willReturn(aResponse().withStatus(200)
              .withBody("{\"errors\":[\"" + message + "\"]}")));
      try (GistClient client = client()) {
        if (!async) {
          UnprocessableEntityError error = assertThrows(
              UnprocessableEntityError.class, () -> client.articles().delete("how-to"));
          assertEquals(message, error.getMessage());
        } else {
          Throwable failure = asyncFailure(client.articles().deleteAsync("how-to"));
          UnprocessableEntityError error =
              assertInstanceOf(UnprocessableEntityError.class, failure);
          assertEquals(message, error.getMessage());
        }
      }
      server.verify(1, deleteRequestedFor(urlEqualTo("/articles/how-to")));
    }
  }

  @Test
  @Tag("RES-012")
  void searchWithSearchTextReturnsList() throws Exception {
    server.stubFor(get(urlEqualTo("/articles/search?search_text=refund"))
        .willReturn(aResponse().withStatus(200)
            .withBody("{\"articles\":[{\"id\":3,\"slug_id\":\"refunds\"}]}")));
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        Page page = async
            ? awaitPage(client.articles().searchAsync(TestSupport.map("search_text", "refund")))
            : client.articles().search(TestSupport.map("search_text", "refund"));
        assertEquals(1, page.size());
        assertEquals(3, page.get(0).get("id").asInt());
        assertEquals("refunds", page.get(0).get("slug_id").asText());
      }
    }
    server.verify(2, getRequestedFor(urlEqualTo("/articles/search?search_text=refund")));
  }

  @Test
  @Tag("RES-013")
  void searchAllowsSearchWithoutSearchText() throws Exception {
    server.stubFor(get(urlEqualTo("/articles/search"))
        .willReturn(aResponse().withStatus(200)
            .withBody("{\"articles\":[{\"id\":4,\"slug_id\":\"all\"}]}")));
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        Page page = async
            ? awaitPage(client.articles().searchAsync())
            : client.articles().search();
        assertEquals(1, page.size());
        assertEquals(4, page.get(0).get("id").asInt());
        assertEquals("all", page.get(0).get("slug_id").asText());
      }
    }
    server.verify(2, getRequestedFor(urlEqualTo("/articles/search")));
  }

  @Test
  @Tag("RES-014")
  void settingsFetchesAndUnwrapsKnowledgebaseSetting() throws Exception {
    server.stubFor(get(urlEqualTo("/articles/settings"))
        .willReturn(aResponse().withStatus(200)
            .withBody("{\"knowledgebase_setting\":{\"enabled\":true}}")));
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        JsonNode settings = async
            ? await(client.articles().settingsAsync())
            : client.articles().settings();
        assertEquals(1, settings.size());
        assertTrue(settings.get("enabled").asBoolean());
      }
    }
    server.verify(2, getRequestedFor(urlEqualTo("/articles/settings")));
  }

  @Test
  void localValidationHandlesBlankDotDotEncodingAndIntegerIds() throws Exception {
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        for (String id : List.of("", "   ")) {
          assertLocalFailure(
              async,
              () -> client.articles().find(id),
              () -> client.articles().findAsync(id),
              "id is required");
        }
        assertLocalFailure(
            async,
            () -> client.articles().find(".."),
            () -> client.articles().findAsync(".."),
            "id is invalid");
        assertLocalFailure(
            async,
            () -> client.articles().update(" ", TestSupport.map("title", "x")),
            () -> client.articles().updateAsync(" ", TestSupport.map("title", "x")),
            "id is required");
        assertLocalFailure(
            async,
            () -> client.articles().delete(".."),
            () -> client.articles().deleteAsync(".."),
            "id is invalid");
      }
      server.stubFor(get(urlEqualTo("/articles/a%2Fb%2Ec"))
          .willReturn(aResponse().withStatus(200).withBody("{\"article\":{\"id\":\"a/b.c\"}}")));
      for (boolean async : new boolean[] {false, true}) {
        JsonNode article = async
            ? await(client.articles().findAsync("a/b.c"))
            : client.articles().find("a/b.c");
        assertEquals("a/b.c", article.get("id").asText());
      }
      server.stubFor(get(urlEqualTo("/articles/7"))
          .willReturn(aResponse().withStatus(200).withBody("{\"article\":{\"id\":7}}")));
      assertEquals(7, client.articles().find(7).get("id").asInt());
    }
  }

  @Test
  void attributesAndQueryInputsAreNotMutatedAcrossSyncAndAsync() throws Exception {
    Map<String, Object> en = new LinkedHashMap<>();
    en.put("title", "How to");
    Map<String, Object> translations = new LinkedHashMap<>();
    translations.put("en", en);
    List<String> secondary = new ArrayList<>(List.of("cat-1"));
    Map<String, Object> attrs = new LinkedHashMap<>();
    attrs.put("translations", translations);
    attrs.put("secondary_ids", secondary);
    attrs.put("unknown_key", false);
    String expectedBody = "{\"translations\":{\"en\":{\"title\":\"How to\"}},"
        + "\"secondary_ids\":[\"cat-1\"],\"unknown_key\":false}";
    Map<String, Object> query = TestSupport.map(
        "page", 1, "per_page", 10, "order_by", "updated_at", "unused", null);
    Map<String, Object> querySnapshot = new LinkedHashMap<>(query);

    server.stubFor(get(urlEqualTo("/articles?page=1&per_page=10&order_by=updated_at"))
        .willReturn(aResponse().withStatus(200).withBody("{\"articles\":[]}")));
    server.stubFor(post(urlEqualTo("/articles"))
        .willReturn(aResponse().withStatus(201).withBody("{\"article\":{\"id\":1}}")));
    server.stubFor(patch(urlEqualTo("/articles/how-to"))
        .willReturn(aResponse().withStatus(200).withBody("{\"article\":{\"id\":1}}")));

    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        Page page = async ? awaitPage(client.articles().listAsync(query))
            : client.articles().list(query);
        assertEquals(0, page.size());
        JsonNode created = async ? await(client.articles().createAsync(attrs))
            : client.articles().create(attrs);
        assertEquals(1, created.get("id").asInt());
        JsonNode updated = async ? await(client.articles().updateAsync("how-to", attrs))
            : client.articles().update("how-to", attrs);
        assertEquals(1, updated.get("id").asInt());
      }
    }
    assertEquals(querySnapshot, query);
    assertEquals(3, attrs.size());
    assertSame(translations, attrs.get("translations"));
    assertSame(en, translations.get("en"));
    assertEquals("How to", en.get("title"));
    assertSame(secondary, attrs.get("secondary_ids"));
    assertEquals(List.of("cat-1"), secondary);
    assertEquals(Boolean.FALSE, attrs.get("unknown_key"));
    server.verify(2, getRequestedFor(urlEqualTo("/articles?page=1&per_page=10&order_by=updated_at")));
    server.verify(2, postRequestedFor(urlEqualTo("/articles"))
        .withRequestBody(equalTo(expectedBody)));
    server.verify(2, patchRequestedFor(urlEqualTo("/articles/how-to"))
        .withRequestBody(equalTo(expectedBody)));
  }

  @Test
  void nonEnvelopedAndUnexpectedShapesStillFollowResourceContract() throws Exception {
    server.stubFor(get(urlEqualTo("/articles/how-to"))
        .willReturn(aResponse().withStatus(200).withBody("{\"id\":5,\"slug_id\":\"how-to\"}")));
    server.stubFor(get(urlEqualTo("/articles/search"))
        .willReturn(aResponse().withStatus(200).withBody("{\"articles\":{},\"page\":{}}")));
    try (GistClient client = client()) {
      JsonNode article = client.articles().find("how-to");
      assertEquals(5, article.get("id").asInt());
      assertFalse(article.has("article"));
      Page page = client.articles().search();
      assertTrue(page.isEmpty());
    }
  }
}
