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

/** Collections resource contract cases RES-034 through RES-044, sync and async. */
@ExtendWith(ExecutedCaseTracker.class)
class CollectionsTest {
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

  @Test
  @Tag("RES-034")
  void listRequestsQueryParamsAndReturnsList() throws Exception {
    server.stubFor(get(urlEqualTo("/collections?page=2&per_page=10"))
        .willReturn(aResponse().withStatus(200).withBody(
            "{\"collections\":[{\"id\":1,\"slug_id\":\"getting-started\"}],\"page\":{}}")));
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        Page page = async
            ? awaitPage(client.collections().listAsync(TestSupport.map("page", 2, "per_page", 10)))
            : client.collections().list(TestSupport.map("page", 2, "per_page", 10));
        assertEquals(1, page.size());
        assertEquals(1, page.get(0).get("id").asInt());
        assertEquals("getting-started", page.get(0).get("slug_id").asText());
        assertTrue(page.pages().isEmpty());
      }
    }
    server.verify(2, getRequestedFor(urlEqualTo("/collections?page=2&per_page=10")));
  }

  @Test
  @Tag("RES-035")
  void findFetchesCollectionBySlugIdAndUnwrapsEnvelope() throws Exception {
    server.stubFor(get(urlEqualTo("/collections/getting-started"))
        .willReturn(aResponse().withStatus(200)
            .withBody("{\"collection\":{\"id\":1,\"slug_id\":\"getting-started\"}}")));
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        JsonNode collection = async
            ? await(client.collections().findAsync("getting-started"))
            : client.collections().find("getting-started");
        assertEquals(1, collection.get("id").asInt());
        assertEquals("getting-started", collection.get("slug_id").asText());
      }
    }
    server.verify(2, getRequestedFor(urlEqualTo("/collections/getting-started")));
  }

  @Test
  @Tag("RES-036")
  void findRejectsNullOrDotIdBeforeIo() throws Exception {
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        assertLocalFailure(
            async,
            () -> client.collections().find(null),
            () -> client.collections().findAsync(null),
            "id is required");
        assertLocalFailure(
            async,
            () -> client.collections().find("."),
            () -> client.collections().findAsync("."),
            "id is invalid");
      }
    }
    server.verify(0, anyRequestedFor(anyUrl()));
  }

  @Test
  @Tag("RES-037")
  void createPostsKeywordAttributesAndUnwrapsCollectionEnvelope() throws Exception {
    String body = "{\"translations\":{\"en\":{\"name\":\"Getting started\"}}}";
    for (boolean async : new boolean[] {false, true}) {
      server.resetAll();
      server.stubFor(post(urlEqualTo("/collections"))
          .withRequestBody(equalTo(body))
          .willReturn(aResponse().withStatus(201)
              .withBody("{\"collection\":{\"id\":1,\"name\":\"Getting started\"}}")));
      Map<String, Object> attrs = TestSupport.map(
          "translations", TestSupport.map("en", TestSupport.map("name", "Getting started")));
      try (GistClient client = client()) {
        JsonNode collection = async
            ? await(client.collections().createAsync(attrs))
            : client.collections().create(attrs);
        assertEquals(1, collection.get("id").asInt());
        assertEquals("Getting started", collection.get("name").asText());
      }
      server.verify(1, postRequestedFor(urlEqualTo("/collections"))
          .withRequestBody(equalTo(body))
          .withHeader("Content-Type", equalTo("application/json")));
    }
  }

  @Test
  @Tag("RES-038")
  void createRaisesOnHttp200ErrorsBody() throws Exception {
    TestSupport.RecordingPause pause = new TestSupport.RecordingPause();
    for (boolean async : new boolean[] {false, true}) {
      server.resetAll();
      server.stubFor(post(urlEqualTo("/collections"))
          .willReturn(aResponse().withStatus(200).withBody("{\"errors\":[\"x\"]}")));
      Map<String, Object> attrs = TestSupport.map(
          "translations", TestSupport.map("en", TestSupport.map("name", "Getting started")));
      try (GistClient client = client(2, pause)) {
        if (!async) {
          UnprocessableEntityError error = assertThrows(
              UnprocessableEntityError.class, () -> client.collections().create(attrs));
          assertEquals("x", error.getMessage());
          assertEquals(Integer.valueOf(200), error.getStatus());
        } else {
          Throwable failure = asyncFailure(client.collections().createAsync(attrs));
          UnprocessableEntityError error =
              assertInstanceOf(UnprocessableEntityError.class, failure);
          assertEquals("x", error.getMessage());
        }
      }
      server.verify(1, postRequestedFor(urlEqualTo("/collections")));
      assertTrue(pause.delays.isEmpty());
    }
  }

  @Test
  @Tag("RES-039")
  void updatePatchesKeywordAttributesAndUnwrapsCollectionEnvelope() throws Exception {
    String body = "{\"name\":\"Updated\"}";
    for (boolean async : new boolean[] {false, true}) {
      server.resetAll();
      server.stubFor(patch(urlEqualTo("/collections/getting-started"))
          .withRequestBody(equalTo(body))
          .willReturn(aResponse().withStatus(200)
              .withBody("{\"collection\":{\"id\":1,\"name\":\"Updated\"}}")));
      try (GistClient client = client()) {
        JsonNode collection = async
            ? await(client.collections().updateAsync(
                "getting-started", TestSupport.map("name", "Updated")))
            : client.collections().update("getting-started", TestSupport.map("name", "Updated"));
        assertEquals(1, collection.get("id").asInt());
        assertEquals("Updated", collection.get("name").asText());
      }
      server.verify(1, patchRequestedFor(urlEqualTo("/collections/getting-started"))
          .withRequestBody(equalTo(body))
          .withHeader("Content-Type", equalTo("application/json")));
    }
  }

  @Test
  @Tag("RES-040")
  void updateRejectsNullOrDotIdBeforeIo() throws Exception {
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        assertLocalFailure(
            async,
            () -> client.collections().update(null, TestSupport.map("name", "Updated")),
            () -> client.collections().updateAsync(null, TestSupport.map("name", "Updated")),
            "id is required");
        assertLocalFailure(
            async,
            () -> client.collections().update(".", TestSupport.map("name", "Updated")),
            () -> client.collections().updateAsync(".", TestSupport.map("name", "Updated")),
            "id is invalid");
      }
    }
    server.verify(0, anyRequestedFor(anyUrl()));
  }

  @Test
  @Tag("RES-041")
  void updateRaisesOnHttp200ErrorsBody() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      server.resetAll();
      server.stubFor(patch(urlEqualTo("/collections/getting-started"))
          .willReturn(aResponse().withStatus(200).withBody("{\"errors\":[\"x\"]}")));
      try (GistClient client = client()) {
        if (!async) {
          UnprocessableEntityError error = assertThrows(
              UnprocessableEntityError.class,
              () -> client.collections().update(
                  "getting-started", TestSupport.map("name", "Updated")));
          assertEquals("x", error.getMessage());
        } else {
          Throwable failure = asyncFailure(client.collections().updateAsync(
              "getting-started", TestSupport.map("name", "Updated")));
          UnprocessableEntityError error =
              assertInstanceOf(UnprocessableEntityError.class, failure);
          assertEquals("x", error.getMessage());
        }
      }
      server.verify(1, patchRequestedFor(urlEqualTo("/collections/getting-started")));
    }
  }

  @Test
  @Tag("RES-042")
  void deleteCollectionReturnsWholeBody() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      server.resetAll();
      server.stubFor(delete(urlEqualTo("/collections/getting-started"))
          .willReturn(aResponse().withStatus(200)
              .withBody("{\"message\":\"Collection deleted successfully.\"}")));
      try (GistClient client = client()) {
        JsonNode result = async
            ? await(client.collections().deleteAsync("getting-started"))
            : client.collections().delete("getting-started");
        assertEquals("Collection deleted successfully.", result.get("message").asText());
        assertEquals(1, result.size());
      }
      server.verify(1, deleteRequestedFor(urlEqualTo("/collections/getting-started")));
    }
  }

  @Test
  @Tag("RES-043")
  void deleteRejectsNullOrDotIdBeforeIo() throws Exception {
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        assertLocalFailure(
            async,
            () -> client.collections().delete(null),
            () -> client.collections().deleteAsync(null),
            "id is required");
        assertLocalFailure(
            async,
            () -> client.collections().delete("."),
            () -> client.collections().deleteAsync("."),
            "id is invalid");
      }
    }
    server.verify(0, anyRequestedFor(anyUrl()));
  }

  @Test
  @Tag("RES-044")
  void deleteRaisesOnHttp200ErrorsBody() throws Exception {
    String message = "Something went wrong. Please try again later.";
    for (boolean async : new boolean[] {false, true}) {
      server.resetAll();
      server.stubFor(delete(urlEqualTo("/collections/getting-started"))
          .willReturn(aResponse().withStatus(200)
              .withBody("{\"errors\":[\"" + message + "\"]}")));
      try (GistClient client = client()) {
        if (!async) {
          UnprocessableEntityError error = assertThrows(
              UnprocessableEntityError.class,
              () -> client.collections().delete("getting-started"));
          assertEquals(message, error.getMessage());
        } else {
          Throwable failure = asyncFailure(client.collections().deleteAsync("getting-started"));
          UnprocessableEntityError error =
              assertInstanceOf(UnprocessableEntityError.class, failure);
          assertEquals(message, error.getMessage());
        }
      }
      server.verify(1, deleteRequestedFor(urlEqualTo("/collections/getting-started")));
    }
  }

  @Test
  void localValidationHandlesBlankDotDotEncodingAndIntegerIds() throws Exception {
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        for (String id : List.of("", "   ")) {
          assertLocalFailure(
              async,
              () -> client.collections().find(id),
              () -> client.collections().findAsync(id),
              "id is required");
        }
        assertLocalFailure(
            async,
            () -> client.collections().find(".."),
            () -> client.collections().findAsync(".."),
            "id is invalid");
        assertLocalFailure(
            async,
            () -> client.collections().update(" ", TestSupport.map("name", "x")),
            () -> client.collections().updateAsync(" ", TestSupport.map("name", "x")),
            "id is required");
        assertLocalFailure(
            async,
            () -> client.collections().delete(".."),
            () -> client.collections().deleteAsync(".."),
            "id is invalid");
      }
      server.stubFor(get(urlEqualTo("/collections/a%2Fb%2Ec"))
          .willReturn(aResponse().withStatus(200).withBody("{\"collection\":{\"id\":\"a/b.c\"}}")));
      for (boolean async : new boolean[] {false, true}) {
        JsonNode collection = async
            ? await(client.collections().findAsync("a/b.c"))
            : client.collections().find("a/b.c");
        assertEquals("a/b.c", collection.get("id").asText());
      }
      server.stubFor(get(urlEqualTo("/collections/7"))
          .willReturn(aResponse().withStatus(200).withBody("{\"collection\":{\"id\":7}}")));
      assertEquals(7, client.collections().find(7).get("id").asInt());
    }
  }

  @Test
  void attributesAndQueryInputsAreNotMutatedAcrossSyncAndAsync() throws Exception {
    Map<String, Object> en = new LinkedHashMap<>();
    en.put("name", "Getting started");
    en.put("icon", "book");
    Map<String, Object> translations = new LinkedHashMap<>();
    translations.put("en", en);
    List<String> tags = new ArrayList<>(List.of("docs"));
    Map<String, Object> attrs = new LinkedHashMap<>();
    attrs.put("translations", translations);
    attrs.put("parent_collection_id", "root");
    attrs.put("secondary_ids", tags);
    String expectedBody = "{\"translations\":{\"en\":{\"name\":\"Getting started\",\"icon\":\"book\"}},"
        + "\"parent_collection_id\":\"root\",\"secondary_ids\":[\"docs\"]}";
    Map<String, Object> query = TestSupport.map(
        "page", 2, "per_page", 10, "order", "asc", "unused", null);
    Map<String, Object> querySnapshot = new LinkedHashMap<>(query);

    server.stubFor(get(urlEqualTo("/collections?page=2&per_page=10&order=asc"))
        .willReturn(aResponse().withStatus(200).withBody("{\"collections\":[]}")));
    server.stubFor(post(urlEqualTo("/collections"))
        .willReturn(aResponse().withStatus(201).withBody("{\"collection\":{\"id\":1}}")));
    server.stubFor(patch(urlEqualTo("/collections/getting-started"))
        .willReturn(aResponse().withStatus(200).withBody("{\"collection\":{\"id\":1}}")));

    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        Page page = async ? awaitPage(client.collections().listAsync(query))
            : client.collections().list(query);
        assertEquals(0, page.size());
        JsonNode created = async ? await(client.collections().createAsync(attrs))
            : client.collections().create(attrs);
        assertEquals(1, created.get("id").asInt());
        JsonNode updated = async ? await(client.collections().updateAsync("getting-started", attrs))
            : client.collections().update("getting-started", attrs);
        assertEquals(1, updated.get("id").asInt());
      }
    }
    assertEquals(querySnapshot, query);
    assertEquals(3, attrs.size());
    assertSame(translations, attrs.get("translations"));
    assertSame(en, translations.get("en"));
    assertEquals("Getting started", en.get("name"));
    assertSame(tags, attrs.get("secondary_ids"));
    assertEquals(List.of("docs"), tags);
    server.verify(2, getRequestedFor(urlEqualTo("/collections?page=2&per_page=10&order=asc")));
    server.verify(2, postRequestedFor(urlEqualTo("/collections"))
        .withRequestBody(equalTo(expectedBody)));
    server.verify(2, patchRequestedFor(urlEqualTo("/collections/getting-started"))
        .withRequestBody(equalTo(expectedBody)));
  }

  @Test
  void listWithoutParamsOmitsQuestionMark() throws Exception {
    server.stubFor(get(urlEqualTo("/collections"))
        .willReturn(aResponse().withStatus(200).withBody("{\"collections\":[]}")));
    try (GistClient client = client()) {
      assertEquals(0, client.collections().list().size());
      assertEquals(0, client.collections().listAsync().get(5, TimeUnit.SECONDS).size());
    }
    server.verify(2, getRequestedFor(urlEqualTo("/collections")));
  }
}
