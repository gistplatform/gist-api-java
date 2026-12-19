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

/** Deals resource: lookup rejection, filters, CRUD, markers and async parity. */
@ExtendWith(ExecutedCaseTracker.class)
class DealsTest {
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
  @Tag("RES-135")
  void listRejectsExternalIdLookupBeforeIo() throws Exception {
    Map<String, Object> query = TestSupport.map("external_id", "ext-1", "status", "open");
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        if (!async) {
          IllegalArgumentException error = assertThrows(
              IllegalArgumentException.class, () -> client.deals().list(query));
          assertEquals(
              "external_id looks up one record; use deals.find_by", error.getMessage());
        } else {
          assertAsyncIllegalArgument(
              client.deals().listAsync(query),
              "external_id looks up one record; use deals.find_by");
        }
      }
    }
    server.verify(0, anyRequestedFor(anyUrl()));
  }

  @Test
  @Tag("RES-136")
  void listRequestsFilterParamsAndReturnsPage() throws Exception {
    server.stubFor(get(urlEqualTo(
            "/deals?pipeline_id=3&stage_id=7&status=open&contact_id=5"))
        .willReturn(aResponse().withStatus(200).withBody(
            "{\"deals\":[{\"id\":1,\"name\":\"Acme\"}],\"pages\":{}}")));
    Map<String, Object> query = TestSupport.map(
        "pipeline_id", 3, "stage_id", 7, "status", "open", "contact_id", 5);
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        Page page = async
            ? await(client.deals().listAsync(query))
            : client.deals().list(query);
        assertEquals(1, page.size());
        assertEquals(1, page.get(0).get("id").asInt());
        assertEquals("Acme", page.get(0).get("name").asText());
        assertEquals(0, page.pages().size());
      }
    }
    server.verify(2, getRequestedFor(urlEqualTo(
        "/deals?pipeline_id=3&stage_id=7&status=open&contact_id=5")));
  }

  @Test
  void listWithoutQueryAndNullQueryEntriesWorkInBothModes() throws Exception {
    server.stubFor(get(urlEqualTo("/deals"))
        .willReturn(aResponse().withStatus(200).withBody("{\"deals\":[],\"pages\":{}}")));
    server.stubFor(get(urlEqualTo("/deals?page=2"))
        .willReturn(aResponse().withStatus(200).withBody("{\"deals\":[],\"pages\":{}}")));
    Map<String, Object> query = TestSupport.map("page", 2, "pipeline_id", null);
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        Page all = async ? await(client.deals().listAsync()) : client.deals().list();
        assertTrue(all.isEmpty());
        Page filtered = async
            ? await(client.deals().listAsync(query))
            : client.deals().list(query);
        assertTrue(filtered.isEmpty());
      }
    }
    assertTrue(query.containsKey("pipeline_id"));
    server.verify(2, getRequestedFor(urlEqualTo("/deals")));
    server.verify(2, getRequestedFor(urlEqualTo("/deals?page=2")));
  }

  @Test
  @Tag("RES-137")
  void findFetchesDealByIdAndUnwrapsEnvelope() throws Exception {
    server.stubFor(get(urlEqualTo("/deals/11"))
        .willReturn(aResponse().withStatus(200)
            .withBody("{\"deal\":{\"id\":11,\"name\":\"Acme\"}}")));
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        JsonNode deal = async
            ? await(client.deals().findAsync(11))
            : client.deals().find(11);
        assertEquals(11, deal.get("id").asInt());
        assertEquals("Acme", deal.get("name").asText());
      }
    }
    server.verify(2, getRequestedFor(urlEqualTo("/deals/11")));
  }

  @Test
  @Tag("RES-138")
  void findRejectsNullAndDotIdsBeforeIo() throws Exception {
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        if (!async) {
          assertEquals("id is required", assertThrows(
              IllegalArgumentException.class, () -> client.deals().find(null)).getMessage());
          assertEquals("id is invalid", assertThrows(
              IllegalArgumentException.class, () -> client.deals().find(".")).getMessage());
        } else {
          assertAsyncIllegalArgument(client.deals().findAsync(null), "id is required");
          assertAsyncIllegalArgument(client.deals().findAsync("."), "id is invalid");
        }
      }
    }
    server.verify(0, anyRequestedFor(anyUrl()));
  }

  @Test
  @Tag("RES-139")
  void findByRaisesNotFoundWhenNoDealMatches() throws Exception {
    server.stubFor(get(urlEqualTo("/deals?external_id=missing"))
        .willReturn(aResponse().withStatus(404).withBody(
            "{\"errors\":[{\"code\":\"not_found\",\"message\":\"Couldn't find Deal\"}]}")));
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        if (!async) {
          NotFoundError error = assertThrows(
              NotFoundError.class,
              () -> client.deals().findBy(TestSupport.map("external_id", "missing")));
          assertEquals("Couldn't find Deal", error.getMessage());
        } else {
          Throwable failure = asyncFailure(
              client.deals().findByAsync(TestSupport.map("external_id", "missing")));
          NotFoundError error = assertInstanceOf(NotFoundError.class, failure);
          assertEquals("Couldn't find Deal", error.getMessage());
        }
      }
    }
    server.verify(2, getRequestedFor(urlEqualTo("/deals?external_id=missing")));
  }

  @Test
  @Tag("RES-140")
  void findByExternalIdFetchesAndUnwrapsDeal() throws Exception {
    server.stubFor(get(urlEqualTo("/deals?external_id=ext-1"))
        .willReturn(aResponse().withStatus(200)
            .withBody("{\"deal\":{\"id\":11,\"external_id\":\"ext-1\"}}")));
    Map<String, Object> lookup = TestSupport.map("external_id", "ext-1");
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        JsonNode deal = async
            ? await(client.deals().findByAsync(lookup))
            : client.deals().findBy(lookup);
        assertEquals(11, deal.get("id").asInt());
        assertEquals("ext-1", deal.get("external_id").asText());
      }
    }
    server.verify(2, getRequestedFor(urlEqualTo("/deals?external_id=ext-1")));
  }

  @Test
  @Tag("RES-141")
  void findByRejectsBlankExternalIdBeforeIo() throws Exception {
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        for (String value : new String[] {"", " "}) {
          Map<String, Object> lookup = TestSupport.map("external_id", value);
          if (!async) {
            assertEquals("external_id must not be blank", assertThrows(
                IllegalArgumentException.class, () -> client.deals().findBy(lookup))
                .getMessage());
          } else {
            assertAsyncIllegalArgument(
                client.deals().findByAsync(lookup), "external_id must not be blank");
          }
        }
      }
    }
    server.verify(0, anyRequestedFor(anyUrl()));
  }

  @Test
  void findByRejectsMissingExternalIdAndAcceptsIntegerValue() throws Exception {
    server.stubFor(get(urlEqualTo("/deals?external_id=12345"))
        .willReturn(aResponse().withStatus(200)
            .withBody("{\"deal\":{\"id\":11,\"external_id\":\"12345\"}}")));
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        if (!async) {
          assertEquals("external_id must not be blank", assertThrows(
              IllegalArgumentException.class,
              () -> client.deals().findBy(new LinkedHashMap<String, Object>()))
              .getMessage());
        } else {
          assertAsyncIllegalArgument(
              client.deals().findByAsync(new LinkedHashMap<String, Object>()),
              "external_id must not be blank");
        }
        JsonNode deal = async
            ? await(client.deals().findByAsync(TestSupport.map("external_id", 12345)))
            : client.deals().findBy(TestSupport.map("external_id", 12345));
        assertEquals(11, deal.get("id").asInt());
      }
    }
    server.verify(2, getRequestedFor(urlEqualTo("/deals?external_id=12345")));
  }

  @Test
  @Tag("RES-142")
  void createPostsAttributesAndUnwrapsDealEnvelope() throws Exception {
    server.stubFor(post(urlEqualTo("/deals"))
        .willReturn(aResponse().withStatus(201)
            .withBody("{\"deal\":{\"id\":11,\"name\":\"Acme\"}}")));
    Map<String, Object> attrs = TestSupport.map("name", "Acme", "pipeline_id", 3);
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        JsonNode deal = async
            ? await(client.deals().createAsync(attrs))
            : client.deals().create(attrs);
        assertEquals(11, deal.get("id").asInt());
        assertEquals("Acme", deal.get("name").asText());
      }
    }
    server.verify(2, postRequestedFor(urlEqualTo("/deals"))
        .withRequestBody(equalTo("{\"name\":\"Acme\",\"pipeline_id\":3}"))
        .withHeader("Content-Type", equalTo("application/json")));
  }

  @Test
  @Tag("RES-143")
  void updatePatchesAttributesAndUnwrapsDealEnvelope() throws Exception {
    server.stubFor(patch(urlEqualTo("/deals/11"))
        .willReturn(aResponse().withStatus(200)
            .withBody("{\"deal\":{\"id\":11,\"status\":\"won\"}}")));
    Map<String, Object> attrs = TestSupport.map("status", "won");
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        JsonNode deal = async
            ? await(client.deals().updateAsync(11, attrs))
            : client.deals().update(11, attrs);
        assertEquals(11, deal.get("id").asInt());
        assertEquals("won", deal.get("status").asText());
      }
    }
    assertEquals(TestSupport.map("status", "won"), attrs);
    server.verify(2, patchRequestedFor(urlEqualTo("/deals/11"))
        .withRequestBody(equalTo("{\"status\":\"won\"}"))
        .withHeader("Content-Type", equalTo("application/json")));
  }

  @Test
  @Tag("RES-144")
  void updateRejectsNullAndDotIdsBeforeIo() throws Exception {
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        Map<String, Object> attrs = TestSupport.map("status", "won");
        if (!async) {
          assertEquals("id is required", assertThrows(
              IllegalArgumentException.class,
              () -> client.deals().update(null, attrs)).getMessage());
          assertEquals("id is invalid", assertThrows(
              IllegalArgumentException.class,
              () -> client.deals().update(".", attrs)).getMessage());
        } else {
          assertAsyncIllegalArgument(
              client.deals().updateAsync(null, attrs), "id is required");
          assertAsyncIllegalArgument(
              client.deals().updateAsync(".", attrs), "id is invalid");
        }
      }
    }
    server.verify(0, anyRequestedFor(anyUrl()));
  }

  @Test
  @Tag("RES-145")
  void deleteDeletesDealByIdAndUnwrapsEnvelope() throws Exception {
    server.stubFor(delete(urlEqualTo("/deals/11"))
        .willReturn(aResponse().withStatus(200)
            .withBody("{\"deal\":{\"id\":11,\"deleted\":true}}")));
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        JsonNode deal = async
            ? await(client.deals().deleteAsync(11))
            : client.deals().delete(11);
        assertEquals(11, deal.get("id").asInt());
        assertTrue(deal.get("deleted").asBoolean());
      }
    }
    server.verify(2, deleteRequestedFor(urlEqualTo("/deals/11")));
  }

  @Test
  @Tag("RES-146")
  void deleteRejectsNullAndDotIdsBeforeIo() throws Exception {
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        if (!async) {
          assertEquals("id is required", assertThrows(
              IllegalArgumentException.class, () -> client.deals().delete(null)).getMessage());
          assertEquals("id is invalid", assertThrows(
              IllegalArgumentException.class, () -> client.deals().delete(".")).getMessage());
        } else {
          assertAsyncIllegalArgument(client.deals().deleteAsync(null), "id is required");
          assertAsyncIllegalArgument(client.deals().deleteAsync("."), "id is invalid");
        }
      }
    }
    server.verify(0, anyRequestedFor(anyUrl()));
  }

  @Test
  @Tag("RES-147")
  void createRaisesOnHttp200ErrorsBody() throws Exception {
    server.stubFor(post(urlEqualTo("/deals"))
        .willReturn(aResponse().withStatus(200).withBody("{\"errors\":[\"x\"]}")));
    TestSupport.RecordingPause pause = new TestSupport.RecordingPause();
    try (GistClient client = client(2, pause)) {
      for (boolean async : new boolean[] {false, true}) {
        Map<String, Object> attrs = TestSupport.map("name", "Acme");
        if (!async) {
          UnprocessableEntityError error = assertThrows(
              UnprocessableEntityError.class, () -> client.deals().create(attrs));
          assertEquals(Integer.valueOf(200), error.getStatus());
          assertEquals("x", error.getMessage());
        } else {
          Throwable failure = asyncFailure(client.deals().createAsync(attrs));
          UnprocessableEntityError error =
              assertInstanceOf(UnprocessableEntityError.class, failure);
          assertEquals(Integer.valueOf(200), error.getStatus());
          assertEquals("x", error.getMessage());
        }
      }
    }
    assertTrue(pause.delays.isEmpty());
    server.verify(2, postRequestedFor(urlEqualTo("/deals")));
  }

  @Test
  void createPreservesCallerInputAndLiteralNestedValues() throws Exception {
    server.stubFor(post(urlEqualTo("/deals"))
        .willReturn(aResponse().withStatus(201)
            .withBody("{\"deal\":{\"id\":11,\"name\":\"Acme\"}}")));
    Map<String, Object> custom = new LinkedHashMap<>();
    custom.put("tier", "gold");
    List<Object> contactIds = new ArrayList<>();
    contactIds.add(1);
    contactIds.add(2);
    Map<String, Object> attrs = new LinkedHashMap<>();
    attrs.put("name", "Acme");
    attrs.put("stage_id", 7);
    attrs.put("custom_properties", custom);
    attrs.put("contact_ids", contactIds);
    attrs.put("close_at", null);
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        JsonNode deal = async
            ? await(client.deals().createAsync(attrs))
            : client.deals().create(attrs);
        assertEquals(11, deal.get("id").asInt());
      }
    }
    assertEquals(5, attrs.size());
    assertTrue(attrs.containsKey("close_at"));
    assertEquals("gold", custom.get("tier"));
    assertEquals(List.of(1, 2), contactIds);
    server.verify(2, postRequestedFor(urlEqualTo("/deals"))
        .withRequestBody(equalTo(
            "{\"name\":\"Acme\",\"stage_id\":7,\"custom_properties\":{\"tier\":\"gold\"},"
                + "\"contact_ids\":[1,2],\"close_at\":null}"))
        .withHeader("Content-Type", equalTo("application/json")));
  }
}
