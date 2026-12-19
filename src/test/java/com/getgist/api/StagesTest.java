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
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.github.tomakehurst.wiremock.WireMockServer;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

/** Stages resource: pipeline-scoped paths, parent-first validation and async parity. */
@ExtendWith(ExecutedCaseTracker.class)
class StagesTest {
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
    return client(0, new TestSupport.RecordingPause());
  }

  private static GistClient client(int maxRetries, TestSupport.RecordingPause pause) {
    return TestSupport.clientBuilder(server.baseUrl(), maxRetries, pause).build();
  }

  private static <T> T await(CompletableFuture<T> future) throws Exception {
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

  private static void assertAsyncIllegalArgument(
      CompletableFuture<?> future, String message) throws Exception {
    Throwable failure = asyncFailure(future);
    IllegalArgumentException error = assertInstanceOf(IllegalArgumentException.class, failure);
    assertEquals(message, error.getMessage());
  }

  @Test
  @Tag("RES-261")
  void listRequestsPipelineStagesAndReturnsPage() throws Exception {
    server.stubFor(get(urlEqualTo("/pipelines/3/stages"))
        .willReturn(aResponse().withStatus(200).withBody(
            "{\"stages\":[{\"id\":1,\"name\":\"Qualified\"}],\"pages\":{}}")));
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        Page page = async
            ? await(client.stages().listAsync(3))
            : client.stages().list(3);
        assertEquals(1, page.size());
        assertEquals(1, page.get(0).get("id").asInt());
        assertEquals("Qualified", page.get(0).get("name").asText());
        assertEquals(0, page.pages().size());
      }
    }
    server.verify(2, getRequestedFor(urlEqualTo("/pipelines/3/stages")));
  }

  @Test
  @Tag("RES-262")
  void listRejectsNullAndDotPipelineId() throws Exception {
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        if (!async) {
          assertEquals("pipeline_id is required", assertThrows(
              IllegalArgumentException.class, () -> client.stages().list(null)).getMessage());
          assertEquals("pipeline_id is invalid", assertThrows(
              IllegalArgumentException.class, () -> client.stages().list(".")).getMessage());
        } else {
          assertAsyncIllegalArgument(
              client.stages().listAsync(null), "pipeline_id is required");
          assertAsyncIllegalArgument(
              client.stages().listAsync("."), "pipeline_id is invalid");
        }
      }
    }
    server.verify(0, anyRequestedFor(anyUrl()));
  }

  @Test
  @Tag("RES-263")
  void findFetchesStageByIdAndUnwrapsEnvelope() throws Exception {
    server.stubFor(get(urlEqualTo("/pipelines/3/stages/7"))
        .willReturn(aResponse().withStatus(200)
            .withBody("{\"stage\":{\"id\":7,\"name\":\"Qualified\"}}")));
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        JsonNode stage = async
            ? await(client.stages().findAsync(3, 7))
            : client.stages().find(3, 7);
        assertEquals(7, stage.get("id").asInt());
        assertEquals("Qualified", stage.get("name").asText());
      }
    }
    server.verify(2, getRequestedFor(urlEqualTo("/pipelines/3/stages/7")));
  }

  @Test
  @Tag("RES-264")
  void findRejectsNullAndDotPipelineIdOrId() throws Exception {
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        if (!async) {
          assertEquals("pipeline_id is required", assertThrows(
              IllegalArgumentException.class,
              () -> client.stages().find(null, 7)).getMessage());
          assertEquals("pipeline_id is invalid", assertThrows(
              IllegalArgumentException.class,
              () -> client.stages().find(".", 7)).getMessage());
          assertEquals("id is required", assertThrows(
              IllegalArgumentException.class,
              () -> client.stages().find(3, null)).getMessage());
          assertEquals("id is invalid", assertThrows(
              IllegalArgumentException.class,
              () -> client.stages().find(3, ".")).getMessage());
        } else {
          assertAsyncIllegalArgument(
              client.stages().findAsync(null, 7), "pipeline_id is required");
          assertAsyncIllegalArgument(
              client.stages().findAsync(".", 7), "pipeline_id is invalid");
          assertAsyncIllegalArgument(
              client.stages().findAsync(3, null), "id is required");
          assertAsyncIllegalArgument(
              client.stages().findAsync(3, "."), "id is invalid");
        }
      }
    }
    server.verify(0, anyRequestedFor(anyUrl()));
  }

  @Test
  @Tag("RES-265")
  void createPostsAttributesUnderPipelineAndUnwrapsStageEnvelope() throws Exception {
    server.stubFor(post(urlEqualTo("/pipelines/3/stages"))
        .willReturn(aResponse().withStatus(201)
            .withBody("{\"stage\":{\"id\":7,\"name\":\"Qualified\"}}")));
    Map<String, Object> attrs = TestSupport.map("name", "Qualified");
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        JsonNode stage = async
            ? await(client.stages().createAsync(3, attrs))
            : client.stages().create(3, attrs);
        assertEquals(7, stage.get("id").asInt());
        assertEquals("Qualified", stage.get("name").asText());
      }
    }
    server.verify(2, postRequestedFor(urlEqualTo("/pipelines/3/stages"))
        .withRequestBody(equalTo("{\"name\":\"Qualified\"}"))
        .withHeader("Content-Type", equalTo("application/json")));
  }

  @Test
  @Tag("RES-266")
  void createRejectsNullAndDotPipelineId() throws Exception {
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        Map<String, Object> attrs = TestSupport.map("name", "Qualified");
        if (!async) {
          assertEquals("pipeline_id is required", assertThrows(
              IllegalArgumentException.class,
              () -> client.stages().create(null, attrs)).getMessage());
          assertEquals("pipeline_id is invalid", assertThrows(
              IllegalArgumentException.class,
              () -> client.stages().create(".", attrs)).getMessage());
        } else {
          assertAsyncIllegalArgument(
              client.stages().createAsync(null, attrs), "pipeline_id is required");
          assertAsyncIllegalArgument(
              client.stages().createAsync(".", attrs), "pipeline_id is invalid");
        }
      }
    }
    server.verify(0, anyRequestedFor(anyUrl()));
  }

  @Test
  @Tag("RES-267")
  void updatePatchesAttributesAndUnwrapsStageEnvelope() throws Exception {
    server.stubFor(patch(urlEqualTo("/pipelines/3/stages/7"))
        .willReturn(aResponse().withStatus(200)
            .withBody("{\"stage\":{\"id\":7,\"name\":\"Won\"}}")));
    Map<String, Object> attrs = TestSupport.map("name", "Won");
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        JsonNode stage = async
            ? await(client.stages().updateAsync(3, 7, attrs))
            : client.stages().update(3, 7, attrs);
        assertEquals(7, stage.get("id").asInt());
        assertEquals("Won", stage.get("name").asText());
      }
    }
    server.verify(2, patchRequestedFor(urlEqualTo("/pipelines/3/stages/7"))
        .withRequestBody(equalTo("{\"name\":\"Won\"}"))
        .withHeader("Content-Type", equalTo("application/json")));
  }

  @Test
  @Tag("RES-268")
  void updateRejectsNullAndDotPipelineIdOrId() throws Exception {
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        Map<String, Object> attrs = TestSupport.map("name", "Won");
        if (!async) {
          assertEquals("pipeline_id is required", assertThrows(
              IllegalArgumentException.class,
              () -> client.stages().update(null, 7, attrs)).getMessage());
          assertEquals("pipeline_id is invalid", assertThrows(
              IllegalArgumentException.class,
              () -> client.stages().update(".", 7, attrs)).getMessage());
          assertEquals("id is required", assertThrows(
              IllegalArgumentException.class,
              () -> client.stages().update(3, null, attrs)).getMessage());
          assertEquals("id is invalid", assertThrows(
              IllegalArgumentException.class,
              () -> client.stages().update(3, ".", attrs)).getMessage());
        } else {
          assertAsyncIllegalArgument(
              client.stages().updateAsync(null, 7, attrs), "pipeline_id is required");
          assertAsyncIllegalArgument(
              client.stages().updateAsync(".", 7, attrs), "pipeline_id is invalid");
          assertAsyncIllegalArgument(
              client.stages().updateAsync(3, null, attrs), "id is required");
          assertAsyncIllegalArgument(
              client.stages().updateAsync(3, ".", attrs), "id is invalid");
        }
      }
    }
    server.verify(0, anyRequestedFor(anyUrl()));
  }

  @Test
  @Tag("RES-269")
  void deleteDeletesStageByIdAndUnwrapsEnvelope() throws Exception {
    server.stubFor(delete(urlEqualTo("/pipelines/3/stages/7"))
        .willReturn(aResponse().withStatus(200)
            .withBody("{\"stage\":{\"id\":7,\"deleted\":true}}")));
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        JsonNode stage = async
            ? await(client.stages().deleteAsync(3, 7))
            : client.stages().delete(3, 7);
        assertEquals(7, stage.get("id").asInt());
        assertTrue(stage.get("deleted").asBoolean());
      }
    }
    server.verify(2, deleteRequestedFor(urlEqualTo("/pipelines/3/stages/7")));
  }

  @Test
  @Tag("RES-270")
  void deleteRejectsNullAndDotPipelineIdOrId() throws Exception {
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        if (!async) {
          assertEquals("pipeline_id is required", assertThrows(
              IllegalArgumentException.class,
              () -> client.stages().delete(null, 7)).getMessage());
          assertEquals("pipeline_id is invalid", assertThrows(
              IllegalArgumentException.class,
              () -> client.stages().delete(".", 7)).getMessage());
          assertEquals("id is required", assertThrows(
              IllegalArgumentException.class,
              () -> client.stages().delete(3, null)).getMessage());
          assertEquals("id is invalid", assertThrows(
              IllegalArgumentException.class,
              () -> client.stages().delete(3, ".")).getMessage());
        } else {
          assertAsyncIllegalArgument(
              client.stages().deleteAsync(null, 7), "pipeline_id is required");
          assertAsyncIllegalArgument(
              client.stages().deleteAsync(".", 7), "pipeline_id is invalid");
          assertAsyncIllegalArgument(
              client.stages().deleteAsync(3, null), "id is required");
          assertAsyncIllegalArgument(
              client.stages().deleteAsync(3, "."), "id is invalid");
        }
      }
    }
    server.verify(0, anyRequestedFor(anyUrl()));
  }

  @Test
  @Tag("RES-271")
  void createRaisesOnHttp200ErrorsBody() throws Exception {
    server.stubFor(post(urlEqualTo("/pipelines/3/stages"))
        .willReturn(aResponse().withStatus(200).withBody("{\"errors\":[\"x\"]}")));
    TestSupport.RecordingPause pause = new TestSupport.RecordingPause();
    try (GistClient client = client(2, pause)) {
      for (boolean async : new boolean[] {false, true}) {
        Map<String, Object> attrs = TestSupport.map("name", "Qualified");
        if (!async) {
          UnprocessableEntityError error = assertThrows(
              UnprocessableEntityError.class,
              () -> client.stages().create(3, attrs));
          assertEquals(Integer.valueOf(200), error.getStatus());
          assertEquals("x", error.getMessage());
        } else {
          Throwable failure = asyncFailure(client.stages().createAsync(3, attrs));
          UnprocessableEntityError error =
              assertInstanceOf(UnprocessableEntityError.class, failure);
          assertEquals(Integer.valueOf(200), error.getStatus());
          assertEquals("x", error.getMessage());
        }
      }
    }
    assertTrue(pause.delays.isEmpty());
    server.verify(2, postRequestedFor(urlEqualTo("/pipelines/3/stages")));
  }

  @Test
  void createAndUpdatePreserveCallerInputAndLiteralWireValues() throws Exception {
    server.stubFor(post(urlEqualTo("/pipelines/3/stages"))
        .willReturn(aResponse().withStatus(201)
            .withBody("{\"stage\":{\"id\":7,\"name\":\"Qualified\"}}")));
    server.stubFor(patch(urlEqualTo("/pipelines/3/stages/7"))
        .willReturn(aResponse().withStatus(200)
            .withBody("{\"stage\":{\"id\":7,\"name\":\"Won\"}}")));
    Map<String, Object> createAttrs = new LinkedHashMap<>();
    createAttrs.put("name", "Qualified");
    createAttrs.put("probability", 50);
    createAttrs.put("position", null);
    Map<String, Object> updateAttrs = new LinkedHashMap<>();
    updateAttrs.put("name", "Won");
    updateAttrs.put("probability", 100);
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        JsonNode created = async
            ? await(client.stages().createAsync(3, createAttrs))
            : client.stages().create(3, createAttrs);
        assertEquals(7, created.get("id").asInt());
        JsonNode updated = async
            ? await(client.stages().updateAsync(3, 7, updateAttrs))
            : client.stages().update(3, 7, updateAttrs);
        assertEquals(7, updated.get("id").asInt());
      }
    }
    assertEquals(3, createAttrs.size());
    assertTrue(createAttrs.containsKey("position"));
    assertEquals(2, updateAttrs.size());
    server.verify(2, postRequestedFor(urlEqualTo("/pipelines/3/stages"))
        .withRequestBody(equalTo(
            "{\"name\":\"Qualified\",\"probability\":50,\"position\":null}"))
        .withHeader("Content-Type", equalTo("application/json")));
    server.verify(2, patchRequestedFor(urlEqualTo("/pipelines/3/stages/7"))
        .withRequestBody(equalTo("{\"name\":\"Won\",\"probability\":100}"))
        .withHeader("Content-Type", equalTo("application/json")));
  }

  @Test
  void deleteMapsConflictsAndProtectedStageErrorsWithoutRetries() throws Exception {
    String path = "/pipelines/3/stages/7";
    for (int status : new int[] {409, 422}) {
      server.resetAll();
      String message = status == 409 ? "Stage has deals" : "Cannot delete a won stage";
      server.stubFor(delete(urlEqualTo(path)).willReturn(aResponse().withStatus(status)
          .withBody("{\"errors\":[{\"message\":\"" + message + "\"}]}")));
      TestSupport.RecordingPause pause = new TestSupport.RecordingPause();
      try (GistClient client = client(2, pause)) {
        for (boolean async : new boolean[] {false, true}) {
          Throwable failure = async
              ? asyncFailure(client.stages().deleteAsync(3, 7))
              : assertThrows(ApiError.class, () -> client.stages().delete(3, 7));
          assertEquals(status == 409 ? ApiError.class : UnprocessableEntityError.class,
              failure.getClass());
          assertEquals(status, ((ApiError) failure).getStatus());
          assertEquals(message, failure.getMessage());
        }
      }
      server.verify(2, deleteRequestedFor(urlEqualTo(path)));
      assertTrue(pause.delays.isEmpty());
    }
  }

  @Test
  void updateValidatesParentBeforeChild() throws Exception {
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        Map<String, Object> attrs = TestSupport.map("name", "Qualified");
        if (!async) {
          assertEquals("pipeline_id is required", assertThrows(
              IllegalArgumentException.class,
              () -> client.stages().update(null, null, attrs)).getMessage());
        } else {
          assertAsyncIllegalArgument(
              client.stages().updateAsync(null, null, attrs), "pipeline_id is required");
        }
      }
    }
    server.verify(0, anyRequestedFor(anyUrl()));
  }
}
