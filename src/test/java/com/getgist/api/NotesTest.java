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

/** Contact and company notes: shared parent-bound resource, validation and async parity. */
@ExtendWith(ExecutedCaseTracker.class)
class NotesTest {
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

  private static void assertNoteIdAndBody(JsonNode note, int id, String body) {
    assertEquals(id, note.get("id").asInt());
    assertEquals(body, note.get("body").asText());
    assertFalse(note.has("note"));
  }

  @Test
  @Tag("RES-233")
  void contactNotesListRequestsQueryParamsAsPage() throws Exception {
    server.stubFor(get(urlEqualTo("/contacts/5/notes?page=2&per_page=10"))
        .willReturn(aResponse().withStatus(200).withBody(
            "{\"notes\":[{\"id\":1,\"body\":\"Called\"}],\"pages\":{}}")));
    Map<String, Object> query = TestSupport.map("page", 2, "per_page", 10);
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        Page page = async
            ? await(client.contactNotes().listAsync(5, query))
            : client.contactNotes().list(5, query);
        assertEquals(1, page.size());
        assertEquals(1, page.get(0).get("id").asInt());
        assertEquals("Called", page.get(0).get("body").asText());
        assertEquals(0, page.pages().size());
      }
    }
    server.verify(2, getRequestedFor(urlEqualTo("/contacts/5/notes?page=2&per_page=10")));
  }

  @Test
  @Tag("RES-234")
  void contactNotesListRejectsNullAndDotContactId() throws Exception {
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        if (!async) {
          assertEquals("contact_id is required", assertThrows(
              IllegalArgumentException.class, () -> client.contactNotes().list(null)).getMessage());
          assertEquals("contact_id is invalid", assertThrows(
              IllegalArgumentException.class, () -> client.contactNotes().list(".")).getMessage());
        } else {
          assertAsyncIllegalArgument(
              client.contactNotes().listAsync(null), "contact_id is required");
          assertAsyncIllegalArgument(
              client.contactNotes().listAsync("."), "contact_id is invalid");
        }
      }
    }
    server.verify(0, anyRequestedFor(anyUrl()));
  }

  @Test
  @Tag("RES-235")
  void contactNotesFindFetchesNoteAndUnwrapsEnvelope() throws Exception {
    server.stubFor(get(urlEqualTo("/contacts/5/notes/9"))
        .willReturn(aResponse().withStatus(200)
            .withBody("{\"note\":{\"id\":9,\"body\":\"Called\"}}")));
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        JsonNode note = async
            ? await(client.contactNotes().findAsync(5, 9))
            : client.contactNotes().find(5, 9);
        assertNoteIdAndBody(note, 9, "Called");
      }
    }
    server.verify(2, getRequestedFor(urlEqualTo("/contacts/5/notes/9")));
  }

  @Test
  @Tag("RES-236")
  void contactNotesFindRejectsNullAndDotParentOrId() throws Exception {
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        if (!async) {
          assertEquals("contact_id is required", assertThrows(
              IllegalArgumentException.class,
              () -> client.contactNotes().find(null, 9)).getMessage());
          assertEquals("contact_id is invalid", assertThrows(
              IllegalArgumentException.class,
              () -> client.contactNotes().find(".", 9)).getMessage());
          assertEquals("id is required", assertThrows(
              IllegalArgumentException.class,
              () -> client.contactNotes().find(5, null)).getMessage());
          assertEquals("id is invalid", assertThrows(
              IllegalArgumentException.class,
              () -> client.contactNotes().find(5, ".")).getMessage());
        } else {
          assertAsyncIllegalArgument(
              client.contactNotes().findAsync(null, 9), "contact_id is required");
          assertAsyncIllegalArgument(
              client.contactNotes().findAsync(".", 9), "contact_id is invalid");
          assertAsyncIllegalArgument(
              client.contactNotes().findAsync(5, null), "id is required");
          assertAsyncIllegalArgument(
              client.contactNotes().findAsync(5, "."), "id is invalid");
        }
      }
    }
    server.verify(0, anyRequestedFor(anyUrl()));
  }

  @Test
  @Tag("RES-237")
  void contactNotesCreatePostsAttributesAndUnwrapsNoteEnvelope() throws Exception {
    server.stubFor(post(urlEqualTo("/contacts/5/notes"))
        .willReturn(aResponse().withStatus(201)
            .withBody("{\"note\":{\"id\":9,\"body\":\"Called\"}}")));
    Map<String, Object> attrs = TestSupport.map("body", "Called");
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        JsonNode note = async
            ? await(client.contactNotes().createAsync(5, attrs))
            : client.contactNotes().create(5, attrs);
        assertNoteIdAndBody(note, 9, "Called");
      }
    }
    server.verify(2, postRequestedFor(urlEqualTo("/contacts/5/notes"))
        .withRequestBody(equalTo("{\"body\":\"Called\"}"))
        .withHeader("Content-Type", equalTo("application/json")));
  }

  @Test
  @Tag("RES-238")
  void contactNotesCreateRejectsNullAndDotContactId() throws Exception {
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        if (!async) {
          assertEquals("contact_id is required", assertThrows(
              IllegalArgumentException.class,
              () -> client.contactNotes().create(null, TestSupport.map("body", "Called")))
              .getMessage());
          assertEquals("contact_id is invalid", assertThrows(
              IllegalArgumentException.class,
              () -> client.contactNotes().create(".", TestSupport.map("body", "Called")))
              .getMessage());
        } else {
          assertAsyncIllegalArgument(
              client.contactNotes().createAsync(null, TestSupport.map("body", "Called")),
              "contact_id is required");
          assertAsyncIllegalArgument(
              client.contactNotes().createAsync(".", TestSupport.map("body", "Called")),
              "contact_id is invalid");
        }
      }
    }
    server.verify(0, anyRequestedFor(anyUrl()));
  }

  @Test
  @Tag("RES-239")
  void contactNotesUpdatePatchesAttributesAndUnwrapsNoteEnvelope() throws Exception {
    server.stubFor(patch(urlEqualTo("/contacts/5/notes/9"))
        .willReturn(aResponse().withStatus(200)
            .withBody("{\"note\":{\"id\":9,\"body\":\"Updated\"}}")));
    Map<String, Object> attrs = TestSupport.map("body", "Updated");
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        JsonNode note = async
            ? await(client.contactNotes().updateAsync(5, 9, attrs))
            : client.contactNotes().update(5, 9, attrs);
        assertNoteIdAndBody(note, 9, "Updated");
      }
    }
    server.verify(2, patchRequestedFor(urlEqualTo("/contacts/5/notes/9"))
        .withRequestBody(equalTo("{\"body\":\"Updated\"}"))
        .withHeader("Content-Type", equalTo("application/json")));
  }

  @Test
  @Tag("RES-240")
  void contactNotesUpdateRejectsNullAndDotParentOrId() throws Exception {
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        Map<String, Object> attrs = TestSupport.map("body", "Updated");
        if (!async) {
          assertEquals("contact_id is required", assertThrows(
              IllegalArgumentException.class,
              () -> client.contactNotes().update(null, 9, attrs)).getMessage());
          assertEquals("contact_id is invalid", assertThrows(
              IllegalArgumentException.class,
              () -> client.contactNotes().update(".", 9, attrs)).getMessage());
          assertEquals("id is required", assertThrows(
              IllegalArgumentException.class,
              () -> client.contactNotes().update(5, null, attrs)).getMessage());
          assertEquals("id is invalid", assertThrows(
              IllegalArgumentException.class,
              () -> client.contactNotes().update(5, ".", attrs)).getMessage());
        } else {
          assertAsyncIllegalArgument(
              client.contactNotes().updateAsync(null, 9, attrs), "contact_id is required");
          assertAsyncIllegalArgument(
              client.contactNotes().updateAsync(".", 9, attrs), "contact_id is invalid");
          assertAsyncIllegalArgument(
              client.contactNotes().updateAsync(5, null, attrs), "id is required");
          assertAsyncIllegalArgument(
              client.contactNotes().updateAsync(5, ".", attrs), "id is invalid");
        }
      }
    }
    server.verify(0, anyRequestedFor(anyUrl()));
  }

  @Test
  @Tag("RES-241")
  void contactNotesDeleteDeletesNoteAndUnwrapsEnvelope() throws Exception {
    server.stubFor(delete(urlEqualTo("/contacts/5/notes/9"))
        .willReturn(aResponse().withStatus(200)
            .withBody("{\"note\":{\"id\":9,\"deleted\":true}}")));
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        JsonNode note = async
            ? await(client.contactNotes().deleteAsync(5, 9))
            : client.contactNotes().delete(5, 9);
        assertEquals(9, note.get("id").asInt());
        assertTrue(note.get("deleted").asBoolean());
      }
    }
    server.verify(2, deleteRequestedFor(urlEqualTo("/contacts/5/notes/9")));
  }

  @Test
  @Tag("RES-242")
  void contactNotesDeleteRejectsNullAndDotParentOrId() throws Exception {
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        if (!async) {
          assertEquals("contact_id is required", assertThrows(
              IllegalArgumentException.class,
              () -> client.contactNotes().delete(null, 9)).getMessage());
          assertEquals("contact_id is invalid", assertThrows(
              IllegalArgumentException.class,
              () -> client.contactNotes().delete(".", 9)).getMessage());
          assertEquals("id is required", assertThrows(
              IllegalArgumentException.class,
              () -> client.contactNotes().delete(5, null)).getMessage());
          assertEquals("id is invalid", assertThrows(
              IllegalArgumentException.class,
              () -> client.contactNotes().delete(5, ".")).getMessage());
        } else {
          assertAsyncIllegalArgument(
              client.contactNotes().deleteAsync(null, 9), "contact_id is required");
          assertAsyncIllegalArgument(
              client.contactNotes().deleteAsync(".", 9), "contact_id is invalid");
          assertAsyncIllegalArgument(
              client.contactNotes().deleteAsync(5, null), "id is required");
          assertAsyncIllegalArgument(
              client.contactNotes().deleteAsync(5, "."), "id is invalid");
        }
      }
    }
    server.verify(0, anyRequestedFor(anyUrl()));
  }

  @Test
  @Tag("RES-243")
  void companyNotesListRequestsQueryParamsAsPage() throws Exception {
    server.stubFor(get(urlEqualTo("/companies/7/notes?page=2"))
        .willReturn(aResponse().withStatus(200).withBody(
            "{\"notes\":[{\"id\":2,\"body\":\"Renewal\"}],\"pages\":{}}")));
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        Page page = async
            ? await(client.companyNotes().listAsync(7, TestSupport.map("page", 2)))
            : client.companyNotes().list(7, TestSupport.map("page", 2));
        assertEquals(1, page.size());
        assertEquals(2, page.get(0).get("id").asInt());
        assertEquals("Renewal", page.get(0).get("body").asText());
        assertEquals(0, page.pages().size());
      }
    }
    server.verify(2, getRequestedFor(urlEqualTo("/companies/7/notes?page=2")));
  }

  @Test
  @Tag("RES-244")
  void companyNotesCreatePostsAttributesAndUnwrapsNoteEnvelope() throws Exception {
    server.stubFor(post(urlEqualTo("/companies/7/notes"))
        .willReturn(aResponse().withStatus(201)
            .withBody("{\"note\":{\"id\":2,\"body\":\"Renewal\"}}")));
    Map<String, Object> attrs = TestSupport.map("body", "Renewal");
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        JsonNode note = async
            ? await(client.companyNotes().createAsync(7, attrs))
            : client.companyNotes().create(7, attrs);
        assertNoteIdAndBody(note, 2, "Renewal");
      }
    }
    server.verify(2, postRequestedFor(urlEqualTo("/companies/7/notes"))
        .withRequestBody(equalTo("{\"body\":\"Renewal\"}"))
        .withHeader("Content-Type", equalTo("application/json")));
  }

  @Test
  @Tag("RES-245")
  void companyNotesListNamesParentArgumentCompanyId() throws Exception {
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        if (!async) {
          assertEquals("company_id is required", assertThrows(
              IllegalArgumentException.class, () -> client.companyNotes().list(null)).getMessage());
          assertEquals("company_id is invalid", assertThrows(
              IllegalArgumentException.class, () -> client.companyNotes().list(".")).getMessage());
        } else {
          assertAsyncIllegalArgument(
              client.companyNotes().listAsync(null), "company_id is required");
          assertAsyncIllegalArgument(
              client.companyNotes().listAsync("."), "company_id is invalid");
        }
      }
    }
    server.verify(0, anyRequestedFor(anyUrl()));
  }

  @Test
  @Tag("RES-246")
  void contactNotesCreateRaisesOnHttp200ErrorsBody() throws Exception {
    server.stubFor(post(urlEqualTo("/contacts/5/notes"))
        .willReturn(aResponse().withStatus(200).withBody("{\"errors\":[\"x\"]}")));
    TestSupport.RecordingPause pause = new TestSupport.RecordingPause();
    try (GistClient client = client(2, pause)) {
      for (boolean async : new boolean[] {false, true}) {
        Map<String, Object> attrs = TestSupport.map("body", "Called");
        if (!async) {
          UnprocessableEntityError error = assertThrows(
              UnprocessableEntityError.class,
              () -> client.contactNotes().create(5, attrs));
          assertEquals(Integer.valueOf(200), error.getStatus());
          assertEquals("x", error.getMessage());
        } else {
          Throwable failure = asyncFailure(client.contactNotes().createAsync(5, attrs));
          UnprocessableEntityError error =
              assertInstanceOf(UnprocessableEntityError.class, failure);
          assertEquals(Integer.valueOf(200), error.getStatus());
          assertEquals("x", error.getMessage());
        }
      }
    }
    assertTrue(pause.delays.isEmpty());
    server.verify(2, postRequestedFor(urlEqualTo("/contacts/5/notes")));
  }

  @Test
  void companyNotesFindWorksUnderCompanyPath() throws Exception {
    server.stubFor(get(urlEqualTo("/companies/7/notes/2"))
        .willReturn(aResponse().withStatus(200)
            .withBody("{\"note\":{\"id\":2,\"body\":\"Renewal\"}}")));
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        JsonNode note = async
            ? await(client.companyNotes().findAsync(7, 2))
            : client.companyNotes().find(7, 2);
        assertNoteIdAndBody(note, 2, "Renewal");
      }
    }
    server.verify(2, getRequestedFor(urlEqualTo("/companies/7/notes/2")));
  }

  @Test
  void companyNotesUpdateWorksUnderCompanyPath() throws Exception {
    server.stubFor(patch(urlEqualTo("/companies/7/notes/2"))
        .willReturn(aResponse().withStatus(200)
            .withBody("{\"note\":{\"id\":2,\"body\":\"Updated\"}}")));
    Map<String, Object> attrs = TestSupport.map("body", "Updated");
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        JsonNode note = async
            ? await(client.companyNotes().updateAsync(7, 2, attrs))
            : client.companyNotes().update(7, 2, attrs);
        assertNoteIdAndBody(note, 2, "Updated");
      }
    }
    server.verify(2, patchRequestedFor(urlEqualTo("/companies/7/notes/2"))
        .withRequestBody(equalTo("{\"body\":\"Updated\"}"))
        .withHeader("Content-Type", equalTo("application/json")));
  }

  @Test
  void companyNotesDeleteWorksUnderCompanyPath() throws Exception {
    server.stubFor(delete(urlEqualTo("/companies/7/notes/2"))
        .willReturn(aResponse().withStatus(200)
            .withBody("{\"note\":{\"id\":2,\"deleted\":true}}")));
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        JsonNode note = async
            ? await(client.companyNotes().deleteAsync(7, 2))
            : client.companyNotes().delete(7, 2);
        assertEquals(2, note.get("id").asInt());
        assertTrue(note.get("deleted").asBoolean());
      }
    }
    server.verify(2, deleteRequestedFor(urlEqualTo("/companies/7/notes/2")));
  }

  @Test
  void companyNotesValidateParentBeforeChildAndUseCompanyIdName() throws Exception {
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        Map<String, Object> attrs = TestSupport.map("body", "Renewal");
        if (!async) {
          assertEquals("company_id is required", assertThrows(
              IllegalArgumentException.class,
              () -> client.companyNotes().find(null, null)).getMessage());
          assertEquals("company_id is invalid", assertThrows(
              IllegalArgumentException.class,
              () -> client.companyNotes().find(".", 2)).getMessage());
          assertEquals("id is required", assertThrows(
              IllegalArgumentException.class,
              () -> client.companyNotes().find(7, null)).getMessage());
          assertEquals("id is invalid", assertThrows(
              IllegalArgumentException.class,
              () -> client.companyNotes().find(7, ".")).getMessage());
          assertEquals("company_id is required", assertThrows(
              IllegalArgumentException.class,
              () -> client.companyNotes().update(null, 2, attrs)).getMessage());
          assertEquals("company_id is invalid", assertThrows(
              IllegalArgumentException.class,
              () -> client.companyNotes().create(".", attrs)).getMessage());
          assertEquals("id is invalid", assertThrows(
              IllegalArgumentException.class,
              () -> client.companyNotes().delete(7, ".")).getMessage());
        } else {
          assertAsyncIllegalArgument(
              client.companyNotes().findAsync(null, null), "company_id is required");
          assertAsyncIllegalArgument(
              client.companyNotes().findAsync(".", 2), "company_id is invalid");
          assertAsyncIllegalArgument(
              client.companyNotes().findAsync(7, null), "id is required");
          assertAsyncIllegalArgument(
              client.companyNotes().findAsync(7, "."), "id is invalid");
          assertAsyncIllegalArgument(
              client.companyNotes().updateAsync(null, 2, attrs), "company_id is required");
          assertAsyncIllegalArgument(
              client.companyNotes().createAsync(".", attrs), "company_id is invalid");
          assertAsyncIllegalArgument(
              client.companyNotes().deleteAsync(7, "."), "id is invalid");
        }
      }
    }
    server.verify(0, anyRequestedFor(anyUrl()));
  }

  @Test
  void listsWithoutQueryWorkUnderBothParentsInBothModes() throws Exception {
    server.stubFor(get(urlEqualTo("/contacts/5/notes"))
        .willReturn(aResponse().withStatus(200)
            .withBody("{\"notes\":[{\"id\":1}],\"pages\":{}}")));
    server.stubFor(get(urlEqualTo("/companies/7/notes"))
        .willReturn(aResponse().withStatus(200)
            .withBody("{\"notes\":[{\"id\":2}],\"pages\":{}}")));
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        Page contactPage = async
            ? await(client.contactNotes().listAsync(5))
            : client.contactNotes().list(5);
        Page companyPage = async
            ? await(client.companyNotes().listAsync(7))
            : client.companyNotes().list(7);
        assertEquals(1, contactPage.get(0).get("id").asInt());
        assertEquals(2, companyPage.get(0).get("id").asInt());
      }
    }
    server.verify(2, getRequestedFor(urlEqualTo("/contacts/5/notes")));
    server.verify(2, getRequestedFor(urlEqualTo("/companies/7/notes")));
  }

  @Test
  void companyNotesCreateRaisesOnHttp200ErrorsBody() throws Exception {
    server.stubFor(post(urlEqualTo("/companies/7/notes"))
        .willReturn(aResponse().withStatus(200).withBody("{\"errors\":[\"x\"]}")));
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        Map<String, Object> attrs = TestSupport.map("body", "Renewal");
        if (!async) {
          UnprocessableEntityError error = assertThrows(
              UnprocessableEntityError.class,
              () -> client.companyNotes().create(7, attrs));
          assertEquals(Integer.valueOf(200), error.getStatus());
        } else {
          Throwable failure = asyncFailure(client.companyNotes().createAsync(7, attrs));
          assertInstanceOf(UnprocessableEntityError.class, failure);
        }
      }
    }
    server.verify(2, postRequestedFor(urlEqualTo("/companies/7/notes")));
  }

  @Test
  void writesPreserveCallerInputAndLiteralValues() throws Exception {
    server.stubFor(post(urlEqualTo("/contacts/5/notes"))
        .willReturn(aResponse().withStatus(201)
            .withBody("{\"note\":{\"id\":9,\"body\":\"Called\"}}")));
    server.stubFor(patch(urlEqualTo("/companies/7/notes/2"))
        .willReturn(aResponse().withStatus(200)
            .withBody("{\"note\":{\"id\":2,\"body\":\"Renewal\"}}")));
    Map<String, Object> nested = new LinkedHashMap<>();
    nested.put("key", "value");
    List<Object> items = new ArrayList<>();
    items.add(1);
    Map<String, Object> createAttrs = new LinkedHashMap<>();
    createAttrs.put("body", "Called");
    createAttrs.put("author_id", null);
    createAttrs.put("meta", nested);
    createAttrs.put("items", items);
    Map<String, Object> updateAttrs = new LinkedHashMap<>();
    updateAttrs.put("content", "Renewal");
    updateAttrs.put("updated_by_id", null);
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        JsonNode created = async
            ? await(client.contactNotes().createAsync(5, createAttrs))
            : client.contactNotes().create(5, createAttrs);
        assertEquals(9, created.get("id").asInt());
        JsonNode updated = async
            ? await(client.companyNotes().updateAsync(7, 2, updateAttrs))
            : client.companyNotes().update(7, 2, updateAttrs);
        assertEquals(2, updated.get("id").asInt());
      }
    }
    assertEquals(4, createAttrs.size());
    assertEquals("value", nested.get("key"));
    assertEquals(List.of(1), items);
    assertEquals(2, updateAttrs.size());
    server.verify(2, postRequestedFor(urlEqualTo("/contacts/5/notes"))
        .withRequestBody(equalTo(
            "{\"body\":\"Called\",\"author_id\":null,\"meta\":{\"key\":\"value\"},\"items\":[1]}"))
        .withHeader("Content-Type", equalTo("application/json")));
    server.verify(2, patchRequestedFor(urlEqualTo("/companies/7/notes/2"))
        .withRequestBody(equalTo("{\"content\":\"Renewal\",\"updated_by_id\":null}"))
        .withHeader("Content-Type", equalTo("application/json")));
  }
}
