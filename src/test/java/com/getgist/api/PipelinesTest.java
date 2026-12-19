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
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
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

/** Pipelines resource: wire, validation, conflict mapping and async parity. */
@ExtendWith(ExecutedCaseTracker.class)
class PipelinesTest {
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
  @Tag("RES-247")
  void listRequestsPipelinesAndReturnsPage() throws Exception {
    server.stubFor(get(urlEqualTo("/pipelines"))
        .willReturn(aResponse().withStatus(200).withBody(
            "{\"pipelines\":[{\"id\":1,\"name\":\"Sales\"}],\"pages\":{}}")));
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        Page page = async
            ? await(client.pipelines().listAsync())
            : client.pipelines().list();
        assertEquals(1, page.size());
        assertEquals(1, page.get(0).get("id").asInt());
        assertEquals("Sales", page.get(0).get("name").asText());
        assertEquals(0, page.pages().size());
      }
    }
    server.verify(2, getRequestedFor(urlEqualTo("/pipelines")));
  }

  @Test
  @Tag("RES-248")
  void findFetchesPipelineByIdAndUnwrapsEnvelope() throws Exception {
    server.stubFor(get(urlEqualTo("/pipelines/3"))
        .willReturn(aResponse().withStatus(200)
            .withBody("{\"pipeline\":{\"id\":3,\"name\":\"Sales\"}}")));
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        JsonNode pipeline = async
            ? await(client.pipelines().findAsync(3))
            : client.pipelines().find(3);
        assertEquals(3, pipeline.get("id").asInt());
        assertEquals("Sales", pipeline.get("name").asText());
      }
    }
    server.verify(2, getRequestedFor(urlEqualTo("/pipelines/3")));
  }

  @Test
  @Tag("RES-249")
  void findRejectsNullAndDotIdsBeforeIo() throws Exception {
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        if (!async) {
          assertEquals("id is required", assertThrows(
              IllegalArgumentException.class,
              () -> client.pipelines().find(null)).getMessage());
          assertEquals("id is invalid", assertThrows(
              IllegalArgumentException.class,
              () -> client.pipelines().find(".")).getMessage());
        } else {
          assertAsyncIllegalArgument(client.pipelines().findAsync(null), "id is required");
          assertAsyncIllegalArgument(client.pipelines().findAsync("."), "id is invalid");
        }
      }
    }
    server.verify(0, anyRequestedFor(anyUrl()));
  }

  @Test
  @Tag("RES-250")
  void createPostsAttributesAndUnwrapsPipelineEnvelope() throws Exception {
    server.stubFor(post(urlEqualTo("/pipelines"))
        .willReturn(aResponse().withStatus(201)
            .withBody("{\"pipeline\":{\"id\":3,\"name\":\"Sales\"}}")));
    Map<String, Object> attrs = TestSupport.map("name", "Sales");
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        JsonNode pipeline = async
            ? await(client.pipelines().createAsync(attrs))
            : client.pipelines().create(attrs);
        assertEquals(3, pipeline.get("id").asInt());
        assertEquals("Sales", pipeline.get("name").asText());
      }
    }
    server.verify(2, postRequestedFor(urlEqualTo("/pipelines"))
        .withRequestBody(equalTo("{\"name\":\"Sales\"}"))
        .withHeader("Content-Type", equalTo("application/json")));
  }

  @Test
  @Tag("RES-251")
  void updatePatchesAttributesAndUnwrapsPipelineEnvelope() throws Exception {
    server.stubFor(patch(urlEqualTo("/pipelines/3"))
        .willReturn(aResponse().withStatus(200)
            .withBody("{\"pipeline\":{\"id\":3,\"name\":\"Renamed\"}}")));
    Map<String, Object> attrs = TestSupport.map("name", "Renamed");
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        JsonNode pipeline = async
            ? await(client.pipelines().updateAsync(3, attrs))
            : client.pipelines().update(3, attrs);
        assertEquals(3, pipeline.get("id").asInt());
        assertEquals("Renamed", pipeline.get("name").asText());
      }
    }
    server.verify(2, patchRequestedFor(urlEqualTo("/pipelines/3"))
        .withRequestBody(equalTo("{\"name\":\"Renamed\"}"))
        .withHeader("Content-Type", equalTo("application/json")));
  }

  @Test
  @Tag("RES-252")
  void updateRejectsNullAndDotIdsBeforeIo() throws Exception {
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        Map<String, Object> attrs = TestSupport.map("name", "Renamed");
        if (!async) {
          assertEquals("id is required", assertThrows(
              IllegalArgumentException.class,
              () -> client.pipelines().update(null, attrs)).getMessage());
          assertEquals("id is invalid", assertThrows(
              IllegalArgumentException.class,
              () -> client.pipelines().update(".", attrs)).getMessage());
        } else {
          assertAsyncIllegalArgument(
              client.pipelines().updateAsync(null, attrs), "id is required");
          assertAsyncIllegalArgument(
              client.pipelines().updateAsync(".", attrs), "id is invalid");
        }
      }
    }
    server.verify(0, anyRequestedFor(anyUrl()));
  }

  @Test
  @Tag("RES-253")
  void deleteDeletesPipelineByIdAndUnwrapsEnvelope() throws Exception {
    server.stubFor(delete(urlEqualTo("/pipelines/3"))
        .willReturn(aResponse().withStatus(200)
            .withBody("{\"pipeline\":{\"id\":3,\"deleted\":true}}")));
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        JsonNode pipeline = async
            ? await(client.pipelines().deleteAsync(3))
            : client.pipelines().delete(3);
        assertEquals(3, pipeline.get("id").asInt());
        assertTrue(pipeline.get("deleted").asBoolean());
      }
    }
    server.verify(2, deleteRequestedFor(urlEqualTo("/pipelines/3")));
  }

  @Test
  @Tag("RES-254")
  void deleteRejectsNullAndDotIdsBeforeIo() throws Exception {
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        if (!async) {
          assertEquals("id is required", assertThrows(
              IllegalArgumentException.class, () -> client.pipelines().delete(null)).getMessage());
          assertEquals("id is invalid", assertThrows(
              IllegalArgumentException.class, () -> client.pipelines().delete(".")).getMessage());
        } else {
          assertAsyncIllegalArgument(client.pipelines().deleteAsync(null), "id is required");
          assertAsyncIllegalArgument(client.pipelines().deleteAsync("."), "id is invalid");
        }
      }
    }
    server.verify(0, anyRequestedFor(anyUrl()));
  }

  @Test
  @Tag("RES-255")
  void deleteRaisesPlainApiErrorOnConflict() throws Exception {
    server.stubFor(delete(urlEqualTo("/pipelines/3"))
        .willReturn(aResponse().withStatus(409).withBody(
            "{\"errors\":[{\"code\":\"conflict\",\"message\":\"Pipeline has deals\"}]}")));
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        ApiError error;
        if (!async) {
          error = assertThrows(ApiError.class, () -> client.pipelines().delete(3));
        } else {
          Throwable failure = asyncFailure(client.pipelines().deleteAsync(3));
          assertEquals(ApiError.class, failure.getClass());
          error = (ApiError) failure;
        }
        assertEquals(ApiError.class, error.getClass());
        assertEquals(Integer.valueOf(409), error.getStatus());
        assertEquals("Pipeline has deals", error.getMessage());
      }
    }
    server.verify(2, deleteRequestedFor(urlEqualTo("/pipelines/3")));
  }

  @Test
  @Tag("RES-256")
  void createRaisesOnHttp200ErrorsBody() throws Exception {
    server.stubFor(post(urlEqualTo("/pipelines"))
        .willReturn(aResponse().withStatus(200).withBody("{\"errors\":[\"x\"]}")));
    TestSupport.RecordingPause pause = new TestSupport.RecordingPause();
    try (GistClient client = client(2, pause)) {
      for (boolean async : new boolean[] {false, true}) {
        Map<String, Object> attrs = TestSupport.map("name", "Sales");
        if (!async) {
          UnprocessableEntityError error = assertThrows(
              UnprocessableEntityError.class, () -> client.pipelines().create(attrs));
          assertEquals(Integer.valueOf(200), error.getStatus());
          assertEquals("x", error.getMessage());
        } else {
          Throwable failure = asyncFailure(client.pipelines().createAsync(attrs));
          UnprocessableEntityError error =
              assertInstanceOf(UnprocessableEntityError.class, failure);
          assertEquals(Integer.valueOf(200), error.getStatus());
          assertEquals("x", error.getMessage());
        }
      }
    }
    assertTrue(pause.delays.isEmpty());
    server.verify(2, postRequestedFor(urlEqualTo("/pipelines")));
  }

  @Test
  void createPreservesCallerInputAndLiteralNestedValues() throws Exception {
    server.stubFor(post(urlEqualTo("/pipelines"))
        .willReturn(aResponse().withStatus(201)
            .withBody("{\"pipeline\":{\"id\":3,\"name\":\"Sales\"}}")));
    Map<String, Object> stage = new LinkedHashMap<>();
    stage.put("name", "Qualified");
    stage.put("probability", 50);
    List<Object> stages = new ArrayList<>();
    stages.add(stage);
    Map<String, Object> attrs = new LinkedHashMap<>();
    attrs.put("name", "Sales");
    attrs.put("stages", stages);
    attrs.put("is_default", true);
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        JsonNode pipeline = async
            ? await(client.pipelines().createAsync(attrs))
            : client.pipelines().create(attrs);
        assertEquals(3, pipeline.get("id").asInt());
      }
    }
    assertEquals(3, attrs.size());
    assertEquals(1, stages.size());
    assertEquals("Qualified", stage.get("name"));
    assertEquals(50, stage.get("probability"));
    server.verify(2, postRequestedFor(urlEqualTo("/pipelines"))
        .withRequestBody(equalTo(
            "{\"name\":\"Sales\",\"stages\":[{\"name\":\"Qualified\",\"probability\":50}],"
                + "\"is_default\":true}"))
        .withHeader("Content-Type", equalTo("application/json")));
  }
}
