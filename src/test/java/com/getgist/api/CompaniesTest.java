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
import com.github.tomakehurst.wiremock.verification.LoggedRequest;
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

/** Companies resource: wire, envelopes, lookup validation, lists, writes and async parity. */
@ExtendWith(ExecutedCaseTracker.class)
class CompaniesTest {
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
  @Tag("RES-045")
  void listRejectsSingleRecordLookupFieldsBeforeIo() throws Exception {
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        Map<String, Object> byExternalId = TestSupport.map("external_id", "ext-1");
        if (!async) {
          IllegalArgumentException error = assertThrows(
              IllegalArgumentException.class, () -> client.companies().list(byExternalId));
          assertEquals(
              "external_id looks up one record; use companies.find_by", error.getMessage());
        } else {
          assertAsyncIllegalArgument(
              client.companies().listAsync(byExternalId),
              "external_id looks up one record; use companies.find_by");
        }
        Map<String, Object> byDomain = TestSupport.map("domain", "acme.com", "page", 2);
        if (!async) {
          IllegalArgumentException error = assertThrows(
              IllegalArgumentException.class, () -> client.companies().list(byDomain));
          assertEquals("domain looks up one record; use companies.find_by", error.getMessage());
        } else {
          assertAsyncIllegalArgument(
              client.companies().listAsync(byDomain),
              "domain looks up one record; use companies.find_by");
        }
      }
    }
    server.verify(0, anyRequestedFor(anyUrl()));
  }

  @Test
  @Tag("RES-046")
  void listRequestsQueryParamsAndReturnsPage() throws Exception {
    server.stubFor(get(urlEqualTo("/companies?page=2&per_page=10"))
        .willReturn(aResponse().withStatus(200).withBody(
            "{\"companies\":[{\"id\":1,\"name\":\"Acme\"}],\"pages\":{}}")));
    Map<String, Object> query = TestSupport.map("page", 2, "per_page", 10);
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        Page page = async
            ? await(client.companies().listAsync(query))
            : client.companies().list(query);
        assertEquals(1, page.size());
        assertEquals(1, page.get(0).get("id").asInt());
        assertEquals("Acme", page.get(0).get("name").asText());
        assertTrue(page.pages().isObject());
        assertEquals(0, page.pages().size());
        assertFalse(page.hasNextPage());
      }
    }
    assertEquals(query, TestSupport.map("page", 2, "per_page", 10));
    server.verify(2, getRequestedFor(urlEqualTo("/companies?page=2&per_page=10")));
  }

  @Test
  void listWithoutQueryWorksInBothModes() throws Exception {
    server.stubFor(get(urlEqualTo("/companies"))
        .willReturn(aResponse().withStatus(200).withBody(
            "{\"companies\":[{\"id\":2,\"name\":\"Beta\"}],\"pages\":{}}")));
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        Page page = async ? await(client.companies().listAsync()) : client.companies().list();
        assertEquals(1, page.size());
        assertEquals(2, page.get(0).get("id").asInt());
      }
    }
    server.verify(2, getRequestedFor(urlEqualTo("/companies")));
  }

  @Test
  void listQueryPreservesFalseZeroOmitsNullAndDoesNotMutateInput() throws Exception {
    server.stubFor(get(urlEqualTo("/companies?page=2&per_page=0&order=false"))
        .willReturn(aResponse().withStatus(200).withBody("{\"companies\":[],\"pages\":{}}")));
    Map<String, Object> query = TestSupport.map(
        "page", 2, "per_page", 0, "order", false, "skip", null);
    Map<String, Object> expected = new LinkedHashMap<>(query);
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        Page page = async
            ? await(client.companies().listAsync(query))
            : client.companies().list(query);
        assertTrue(page.isEmpty());
      }
    }
    assertEquals(expected, query);
    server.verify(2, getRequestedFor(urlEqualTo("/companies?page=2&per_page=0&order=false")));
  }

  @Test
  @Tag("RES-047")
  void findFetchesByIdAndUnwrapsCompanyEnvelope() throws Exception {
    server.stubFor(get(urlEqualTo("/companies/5"))
        .willReturn(aResponse().withStatus(200)
            .withBody("{\"company\":{\"id\":5,\"name\":\"Acme\"}}")));
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        JsonNode company = async
            ? await(client.companies().findAsync(5))
            : client.companies().find(5);
        assertEquals(5, company.get("id").asInt());
        assertEquals("Acme", company.get("name").asText());
        assertFalse(company.has("company"));
      }
    }
    server.verify(2, getRequestedFor(urlEqualTo("/companies/5")));
  }

  @Test
  @Tag("RES-048")
  void findRejectsNullAndBlankIdsBeforeIo() throws Exception {
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        for (Object id : new Object[] {null, ""}) {
          if (!async) {
            IllegalArgumentException error = assertThrows(
                IllegalArgumentException.class, () -> client.companies().find(id));
            assertEquals("id is required", error.getMessage());
          } else {
            assertAsyncIllegalArgument(client.companies().findAsync(id), "id is required");
          }
        }
      }
    }
    server.verify(0, anyRequestedFor(anyUrl()));
  }

  @Test
  @Tag("RES-049")
  void findRejectsDotPathIdsBeforeIo() throws Exception {
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        for (String id : new String[] {".", ".."}) {
          if (!async) {
            IllegalArgumentException error = assertThrows(
                IllegalArgumentException.class, () -> client.companies().find(id));
            assertEquals("id is invalid", error.getMessage());
          } else {
            assertAsyncIllegalArgument(client.companies().findAsync(id), "id is invalid");
          }
        }
      }
    }
    server.verify(0, anyRequestedFor(anyUrl()));
  }

  @Test
  @Tag("RES-050")
  void findByRaisesNotFoundWhenNoCompanyMatches() throws Exception {
    server.stubFor(get(urlEqualTo("/companies?external_id=missing"))
        .willReturn(aResponse().withStatus(404).withBody(
            "{\"errors\":[{\"code\":\"not_found\",\"message\":\"Couldn't find Company\"}]}")));
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        if (!async) {
          NotFoundError error = assertThrows(
              NotFoundError.class,
              () -> client.companies().findBy(TestSupport.map("external_id", "missing")));
          assertEquals("Couldn't find Company", error.getMessage());
        } else {
          Throwable failure = asyncFailure(client.companies()
              .findByAsync(TestSupport.map("external_id", "missing")));
          NotFoundError error = assertInstanceOf(NotFoundError.class, failure);
          assertEquals("Couldn't find Company", error.getMessage());
        }
      }
    }
    server.verify(2, getRequestedFor(urlEqualTo("/companies?external_id=missing")));
  }

  @Test
  @Tag("RES-051")
  void findByExternalIdUnwrapsCompany() throws Exception {
    server.stubFor(get(urlEqualTo("/companies?external_id=ext-1"))
        .willReturn(aResponse().withStatus(200)
            .withBody("{\"company\":{\"id\":7,\"external_id\":\"ext-1\"}}")));
    Map<String, Object> lookup = TestSupport.map("external_id", "ext-1");
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        JsonNode company = async
            ? await(client.companies().findByAsync(lookup))
            : client.companies().findBy(lookup);
        assertEquals(7, company.get("id").asInt());
        assertEquals("ext-1", company.get("external_id").asText());
      }
    }
    server.verify(2, getRequestedFor(urlEqualTo("/companies?external_id=ext-1")));
  }

  @Test
  @Tag("RES-052")
  void findByDomainPercentEncodesValue() throws Exception {
    String body = "{\"company\":{\"id\":7,\"domain\":\"acme+test.com\"}}";
    try (ScriptedHttpFixture fixture = new ScriptedHttpFixture(
        ScriptedHttpFixture.respond(200, body),
        ScriptedHttpFixture.respond(200, body))) {
      try (GistClient client = client(fixture.baseUrl())) {
        for (boolean async : new boolean[] {false, true}) {
          JsonNode company = async
              ? await(client.companies().findByAsync(TestSupport.map("domain", "acme+test.com")))
              : client.companies().findBy(TestSupport.map("domain", "acme+test.com"));
          assertEquals(7, company.get("id").asInt());
          assertEquals("acme+test.com", company.get("domain").asText());
        }
      }
      List<String> requests = fixture.requests();
      assertEquals(2, requests.size());
      for (String request : requests) {
        assertTrue(
            request.startsWith("GET /companies?domain=acme%2Btest.com HTTP/1.1"), request);
      }
    }
  }

  @Test
  @Tag("RES-053")
  void findByRequiresExactlyOneIdentifier() throws Exception {
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        for (Map<String, Object> lookup : List.of(
            new LinkedHashMap<String, Object>(),
            TestSupport.map("external_id", "ext-1", "domain", "acme.com"))) {
          if (!async) {
            IllegalArgumentException error = assertThrows(
                IllegalArgumentException.class, () -> client.companies().findBy(lookup));
            assertEquals(
                "pass exactly one of external_id or domain", error.getMessage());
          } else {
            assertAsyncIllegalArgument(
                client.companies().findByAsync(lookup),
                "pass exactly one of external_id or domain");
          }
        }
      }
    }
    server.verify(0, anyRequestedFor(anyUrl()));
  }

  @Test
  @Tag("RES-054")
  void findByRejectsPresentButBlankIdentifiers() throws Exception {
    Map<String, Object> blankExternal = TestSupport.map("external_id", "");
    Map<String, Object> blankExternalOverDomain =
        TestSupport.map("external_id", " ", "domain", "acme.com");
    Map<String, Object> blankDomain = TestSupport.map("domain", "  ");
    Map<String, Object> blankDomainOverExternal =
        TestSupport.map("external_id", "ext-1", "domain", "");
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        if (!async) {
          assertEquals("external_id must not be blank", assertThrows(
              IllegalArgumentException.class,
              () -> client.companies().findBy(blankExternal)).getMessage());
          assertEquals("external_id must not be blank", assertThrows(
              IllegalArgumentException.class,
              () -> client.companies().findBy(blankExternalOverDomain)).getMessage());
          assertEquals("domain must not be blank", assertThrows(
              IllegalArgumentException.class,
              () -> client.companies().findBy(blankDomain)).getMessage());
          assertEquals("domain must not be blank", assertThrows(
              IllegalArgumentException.class,
              () -> client.companies().findBy(blankDomainOverExternal)).getMessage());
        } else {
          assertAsyncIllegalArgument(
              client.companies().findByAsync(blankExternal), "external_id must not be blank");
          assertAsyncIllegalArgument(
              client.companies().findByAsync(blankExternalOverDomain),
              "external_id must not be blank");
          assertAsyncIllegalArgument(
              client.companies().findByAsync(blankDomain), "domain must not be blank");
          assertAsyncIllegalArgument(
              client.companies().findByAsync(blankDomainOverExternal),
              "domain must not be blank");
        }
      }
    }
    server.verify(0, anyRequestedFor(anyUrl()));
  }

  @Test
  @Tag("RES-055")
  void createPostsAttributesAndUnwrapsCompanyEnvelope() throws Exception {
    server.stubFor(post(urlEqualTo("/companies"))
        .willReturn(aResponse().withStatus(201)
            .withBody("{\"company\":{\"id\":9,\"name\":\"Acme\"}}")));
    Map<String, Object> attrs = TestSupport.map("name", "Acme");
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        JsonNode company = async
            ? await(client.companies().createAsync(attrs))
            : client.companies().create(attrs);
        assertEquals(9, company.get("id").asInt());
        assertEquals("Acme", company.get("name").asText());
      }
    }
    assertEquals(TestSupport.map("name", "Acme"), attrs);
    server.verify(2, postRequestedFor(urlEqualTo("/companies"))
        .withRequestBody(equalTo("{\"name\":\"Acme\"}"))
        .withHeader("Content-Type", equalTo("application/json")));
  }

  @Test
  @Tag("RES-056")
  void createSendsSameBodyForPositionalStringKeyedMap() throws Exception {
    server.stubFor(post(urlEqualTo("/companies"))
        .willReturn(aResponse().withStatus(201)
            .withBody("{\"company\":{\"id\":9,\"name\":\"Acme\"}}")));
    Map<String, Object> attrs = new LinkedHashMap<>();
    attrs.put("name", "Acme");
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        JsonNode company = async
            ? await(client.companies().createAsync(attrs))
            : client.companies().create(attrs);
        assertEquals(9, company.get("id").asInt());
        assertEquals("Acme", company.get("name").asText());
      }
    }
    server.verify(2, postRequestedFor(urlEqualTo("/companies"))
        .withRequestBody(equalTo("{\"name\":\"Acme\"}"))
        .withHeader("Content-Type", equalTo("application/json")));
  }

  @Test
  @Tag("RES-057")
  void createRaisesOnHttp200ErrorsBody() throws Exception {
    server.stubFor(post(urlEqualTo("/companies"))
        .willReturn(aResponse().withStatus(200).withBody("{\"errors\":[\"x\"]}")));
    TestSupport.RecordingPause pause = new TestSupport.RecordingPause();
    try (GistClient client = client(2, pause)) {
      for (boolean async : new boolean[] {false, true}) {
        if (!async) {
          UnprocessableEntityError error = assertThrows(
              UnprocessableEntityError.class,
              () -> client.companies().create(TestSupport.map("name", "Acme")));
          assertEquals(Integer.valueOf(200), error.getStatus());
          assertEquals("x", error.getMessage());
        } else {
          Throwable failure = asyncFailure(
              client.companies().createAsync(TestSupport.map("name", "Acme")));
          UnprocessableEntityError error =
              assertInstanceOf(UnprocessableEntityError.class, failure);
          assertEquals(Integer.valueOf(200), error.getStatus());
          assertEquals("x", error.getMessage());
        }
      }
    }
    assertTrue(pause.delays.isEmpty());
    server.verify(2, postRequestedFor(urlEqualTo("/companies")));
  }

  @Test
  @Tag("RES-058")
  void updatePatchesJsonAttributesAndUnwrapsCompanyEnvelope() throws Exception {
    server.stubFor(patch(urlEqualTo("/companies/5"))
        .willReturn(aResponse().withStatus(200)
            .withBody("{\"company\":{\"id\":5,\"name\":\"Renamed\"}}")));
    Map<String, Object> attrs = TestSupport.map("name", "Renamed");
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        JsonNode company = async
            ? await(client.companies().updateAsync(5, attrs))
            : client.companies().update(5, attrs);
        assertEquals(5, company.get("id").asInt());
        assertEquals("Renamed", company.get("name").asText());
      }
    }
    assertEquals(TestSupport.map("name", "Renamed"), attrs);
    server.verify(2, patchRequestedFor(urlEqualTo("/companies/5"))
        .withRequestBody(equalTo("{\"name\":\"Renamed\"}"))
        .withHeader("Content-Type", equalTo("application/json")));
  }

  @Test
  @Tag("RES-059")
  void updateRejectsNullBlankAndDotPathIds() throws Exception {
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        for (Object id : new Object[] {null, ""}) {
          if (!async) {
            assertEquals("id is required", assertThrows(
                IllegalArgumentException.class,
                () -> client.companies().update(id, TestSupport.map("name", "A"))).getMessage());
          } else {
            assertAsyncIllegalArgument(
                client.companies().updateAsync(id, TestSupport.map("name", "A")),
                "id is required");
          }
        }
        if (!async) {
          assertEquals("id is invalid", assertThrows(
              IllegalArgumentException.class,
              () -> client.companies().update(".", TestSupport.map("name", "A"))).getMessage());
        } else {
          assertAsyncIllegalArgument(
              client.companies().updateAsync(".", TestSupport.map("name", "A")),
              "id is invalid");
        }
      }
    }
    server.verify(0, anyRequestedFor(anyUrl()));
  }

  @Test
  @Tag("RES-060")
  void deleteDeletesCompanyByIdAndUnwrapsCompanyEnvelope() throws Exception {
    server.stubFor(delete(urlEqualTo("/companies/5"))
        .willReturn(aResponse().withStatus(200)
            .withBody("{\"company\":{\"id\":5,\"deleted\":true}}")));
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        JsonNode company = async
            ? await(client.companies().deleteAsync(5))
            : client.companies().delete(5);
        assertEquals(5, company.get("id").asInt());
        assertTrue(company.get("deleted").asBoolean());
      }
    }
    server.verify(2, deleteRequestedFor(urlEqualTo("/companies/5")));
    for (LoggedRequest request : server.findAll(deleteRequestedFor(urlEqualTo("/companies/5")))) {
      assertFalse(request.containsHeader("Content-Type"));
    }
  }

  @Test
  @Tag("RES-061")
  void deleteRejectsNullBlankAndDotPathIds() throws Exception {
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        for (Object id : new Object[] {null, ""}) {
          if (!async) {
            assertEquals("id is required", assertThrows(
                IllegalArgumentException.class,
                () -> client.companies().delete(id)).getMessage());
          } else {
            assertAsyncIllegalArgument(
                client.companies().deleteAsync(id), "id is required");
          }
        }
        if (!async) {
          assertEquals("id is invalid", assertThrows(
              IllegalArgumentException.class, () -> client.companies().delete(".")).getMessage());
        } else {
          assertAsyncIllegalArgument(client.companies().deleteAsync("."), "id is invalid");
        }
      }
    }
    server.verify(0, anyRequestedFor(anyUrl()));
  }

  @Test
  @Tag("RES-062")
  void contactsFetchCompanyContactsWithQueryParamsAsPage() throws Exception {
    server.stubFor(get(urlEqualTo("/companies/5/contacts?page=2"))
        .willReturn(aResponse().withStatus(200).withBody(
            "{\"contacts\":[{\"id\":11,\"email\":\"a@example.com\"}],\"pages\":{}}")));
    Map<String, Object> query = TestSupport.map("page", 2);
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        Page page = async
            ? await(client.companies().contactsAsync(5, query))
            : client.companies().contacts(5, query);
        assertEquals(1, page.size());
        assertEquals(11, page.get(0).get("id").asInt());
        assertEquals("a@example.com", page.get(0).get("email").asText());
        assertEquals(0, page.pages().size());
      }
    }
    server.verify(2, getRequestedFor(urlEqualTo("/companies/5/contacts?page=2")));
  }

  @Test
  @Tag("RES-063")
  void contactsRejectsNullBlankAndDotCompanyIds() throws Exception {
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        for (Object id : new Object[] {null, ""}) {
          if (!async) {
            assertEquals("id is required", assertThrows(
                IllegalArgumentException.class,
                () -> client.companies().contacts(id)).getMessage());
          } else {
            assertAsyncIllegalArgument(
                client.companies().contactsAsync(id), "id is required");
          }
        }
        if (!async) {
          assertEquals("id is invalid", assertThrows(
              IllegalArgumentException.class, () -> client.companies().contacts(".")).getMessage());
        } else {
          assertAsyncIllegalArgument(client.companies().contactsAsync("."), "id is invalid");
        }
      }
    }
    server.verify(0, anyRequestedFor(anyUrl()));
  }

  @Test
  void contactsWithoutQueryWorksInBothModes() throws Exception {
    server.stubFor(get(urlEqualTo("/companies/5/contacts"))
        .willReturn(aResponse().withStatus(200).withBody(
            "{\"contacts\":[{\"id\":11}],\"pages\":{}}")));
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        Page page = async
            ? await(client.companies().contactsAsync(5))
            : client.companies().contacts(5);
        assertEquals(1, page.size());
        assertEquals(11, page.get(0).get("id").asInt());
      }
    }
    server.verify(2, getRequestedFor(urlEqualTo("/companies/5/contacts")));
  }

  @Test
  void createAndUpdatePreserveCallerInputAndLiteralWireValues() throws Exception {
    server.stubFor(post(urlEqualTo("/companies"))
        .willReturn(aResponse().withStatus(201)
            .withBody("{\"company\":{\"id\":9,\"name\":\"Acme\"}}")));
    server.stubFor(patch(urlEqualTo("/companies/5"))
        .willReturn(aResponse().withStatus(200)
            .withBody("{\"company\":{\"id\":5,\"name\":\"Renamed\"}}")));
    Map<String, Object> custom = new LinkedHashMap<>();
    custom.put("tier", "gold");
    List<Object> tags = new ArrayList<>();
    tags.add("vip");
    Map<String, Object> createAttrs = new LinkedHashMap<>();
    createAttrs.put("name", "Acme");
    createAttrs.put("custom_properties", custom);
    createAttrs.put("tags", tags);
    createAttrs.put("about_us", null);
    Map<String, Object> updateAttrs = new LinkedHashMap<>();
    updateAttrs.put("name", "Renamed");
    updateAttrs.put("owner_id", null);
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        JsonNode created = async
            ? await(client.companies().createAsync(createAttrs))
            : client.companies().create(createAttrs);
        assertEquals(9, created.get("id").asInt());
        JsonNode updated = async
            ? await(client.companies().updateAsync(5, updateAttrs))
            : client.companies().update(5, updateAttrs);
        assertEquals(5, updated.get("id").asInt());
      }
    }
    assertEquals(4, createAttrs.size());
    assertEquals("gold", custom.get("tier"));
    assertEquals(List.of("vip"), tags);
    assertEquals(2, updateAttrs.size());
    assertTrue(updateAttrs.containsKey("owner_id"));
    assertEquals(null, updateAttrs.get("owner_id"));
    server.verify(2, postRequestedFor(urlEqualTo("/companies"))
        .withRequestBody(equalTo(
            "{\"name\":\"Acme\",\"custom_properties\":{\"tier\":\"gold\"},"
                + "\"tags\":[\"vip\"],\"about_us\":null}"))
        .withHeader("Content-Type", equalTo("application/json")));
    server.verify(2, patchRequestedFor(urlEqualTo("/companies/5"))
        .withRequestBody(equalTo("{\"name\":\"Renamed\",\"owner_id\":null}"))
        .withHeader("Content-Type", equalTo("application/json")));
  }

  private static GistClient client(String baseUrl) {
    return TestSupport.clientBuilder(baseUrl, 0, new TestSupport.RecordingPause()).build();
  }
}
