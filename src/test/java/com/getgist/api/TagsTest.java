package com.getgist.api;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.delete;
import static com.github.tomakehurst.wiremock.client.WireMock.deleteRequestedFor;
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
import com.github.tomakehurst.wiremock.verification.LoggedRequest;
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

/** Tags resource operations through GistClient in sync and async modes. */
@ExtendWith(ExecutedCaseTracker.class)
class TagsTest {
  private static final String FAILURE =
      "{\"errors\":[\"Something went wrong. Please try again later.\"]}";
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

  @org.junit.jupiter.api.AutoClose
  private GistClient defaultClient;

  @BeforeEach
  void reset() {
    defaultClient = client(0);
    server.resetAll();
  }

  private static GistClient client(int maxRetries) {
    return TestSupport.clientBuilder(
        server.baseUrl(), maxRetries, new TestSupport.RecordingPause()).build();
  }

  private static GistClient client(TestSupport.RecordingPause pause, int maxRetries) {
    return TestSupport.clientBuilder(server.baseUrl(), maxRetries, pause).build();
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

  private static Map<String, Object> tagAttrs(String name) {
    return TestSupport.map("name", name);
  }

  @Test
  @Tag("RES-280")
  void listRequestsQueryParamsAndReturnsPage() throws Exception {
    server.stubFor(get(urlEqualTo("/tags?page=2"))
        .willReturn(aResponse().withStatus(200)
            .withBody("{\"tags\":[{\"id\":1,\"name\":\"VIP\"}],\"page\":{}}")));
    Map<String, Object> query = TestSupport.map("page", 2);
    for (boolean async : new boolean[] {false, true}) {
      Page page = async
          ? awaitPage(defaultClient.tags().listAsync(query))
          : defaultClient.tags().list(query);
      assertEquals(1, page.size());
      assertEquals(Json.parse("{\"id\":1,\"name\":\"VIP\"}"), page.get(0));
      assertEquals(0, page.pages().size());
      assertFalse(page.hasNextPage());
    }
    server.verify(2, getRequestedFor(urlEqualTo("/tags?page=2")));
  }

  @Test
  void listWithoutQueryUsesBarePath() throws Exception {
    server.stubFor(get(urlEqualTo("/tags"))
        .willReturn(aResponse().withStatus(200).withBody("{\"tags\":[],\"page\":{}}")));
    for (boolean async : new boolean[] {false, true}) {
      Page page = async ? awaitPage(defaultClient.tags().listAsync()) : defaultClient.tags().list();
      assertTrue(page.isEmpty());
    }
    server.verify(2, getRequestedFor(urlEqualTo("/tags")));
  }

  @Test
  @Tag("RES-281")
  void createPostsNameAndUnwrapsTag() throws Exception {
    server.stubFor(post(urlEqualTo("/tags"))
        .withRequestBody(equalToJson("{\"name\":\"VIP\"}"))
        .willReturn(aResponse().withStatus(201)
            .withBody("{\"tag\":{\"id\":4,\"name\":\"VIP\"}}")));
    Map<String, Object> attrs = tagAttrs("VIP");
    Map<String, Object> snapshot = new LinkedHashMap<>(attrs);
    for (boolean async : new boolean[] {false, true}) {
      JsonNode tag = async
          ? await(defaultClient.tags().createAsync(attrs))
          : defaultClient.tags().create(attrs);
      assertEquals(Json.parse("{\"id\":4,\"name\":\"VIP\"}"), tag);
    }
    assertEquals(snapshot, attrs);
    server.verify(2, postRequestedFor(urlEqualTo("/tags"))
        .withRequestBody(equalToJson("{\"name\":\"VIP\"}")));
  }

  @Test
  @Tag("RES-282")
  void createRejectsBlankNameBeforeIo() throws Exception {
    try (GistClient client = client(0)) {
      for (String blank : new String[] {" ", "", "  "}) {
        Map<String, Object> attrs = tagAttrs(blank);
        assertInvalid(
            () -> client.tags().create(attrs),
            () -> client.tags().createAsync(attrs),
            "name is required");
      }
      Map<String, Object> missing = TestSupport.map();
      assertInvalid(
          () -> client.tags().create(missing),
          () -> client.tags().createAsync(missing),
          "name is required");
    }
    assertEquals(0, server.getAllServeEvents().size());
  }

  @Test
  @Tag("RES-283")
  void updatePostsIdAndNameAndUnwrapsTag() throws Exception {
    server.stubFor(post(urlEqualTo("/tags"))
        .withRequestBody(equalToJson("{\"id\":5,\"name\":\"VIP\"}"))
        .willReturn(aResponse().withStatus(200)
            .withBody("{\"tag\":{\"id\":5,\"name\":\"VIP\"}}")));
    Map<String, Object> attrs = tagAttrs("VIP");
    Map<String, Object> snapshot = new LinkedHashMap<>(attrs);
    for (boolean async : new boolean[] {false, true}) {
      JsonNode tag = async
          ? await(defaultClient.tags().updateAsync(5, attrs))
          : defaultClient.tags().update(5, attrs);
      assertEquals(Json.parse("{\"id\":5,\"name\":\"VIP\"}"), tag);
    }
    assertEquals(snapshot, attrs);
    server.verify(2, postRequestedFor(urlEqualTo("/tags"))
        .withRequestBody(equalToJson("{\"id\":5,\"name\":\"VIP\"}")));
  }

  @Test
  @Tag("RES-284")
  void updateRejectsNullIdBeforeIo() throws Exception {
    try (GistClient client = client(0)) {
      Map<String, Object> attrs = tagAttrs("VIP");
      assertInvalid(
          () -> client.tags().update(null, attrs),
          () -> client.tags().updateAsync(null, attrs),
          "id is required");
      assertInvalid(
          () -> client.tags().update("  ", attrs),
          () -> client.tags().updateAsync("  ", attrs),
          "id is required");
    }
    assertEquals(0, server.getAllServeEvents().size());
  }

  @Test
  @Tag("RES-285")
  void updateRejectsBlankNameBeforeIo() throws Exception {
    try (GistClient client = client(0)) {
      Map<String, Object> attrs = tagAttrs(" ");
      assertInvalid(
          () -> client.tags().update(5, attrs),
          () -> client.tags().updateAsync(5, attrs),
          "name is required");
    }
    assertEquals(0, server.getAllServeEvents().size());
  }

  @Test
  @Tag("RES-286")
  void tagContactsPostsNameContactsAndOptionalId() throws Exception {
    server.stubFor(post(urlEqualTo("/tags"))
        .withRequestBody(equalToJson(
            "{\"name\":\"VIP\",\"contacts\":[{\"email\":\"a@x.com\"}],\"id\":5}"))
        .willReturn(aResponse().withStatus(200)
            .withBody("{\"tag\":{\"id\":5,\"name\":\"VIP\"}}")));
    Map<String, Object> contact = new LinkedHashMap<>(TestSupport.map("email", "a@x.com"));
    List<Map<String, Object>> contacts = new ArrayList<>(List.of(contact));
    Map<String, Object> attrs = TestSupport.map(
        "name", "VIP", "contacts", contacts, "id", 5);
    Map<String, Object> contactSnapshot = new LinkedHashMap<>(contact);
    for (boolean async : new boolean[] {false, true}) {
      JsonNode tag = async
          ? await(defaultClient.tags().tagContactsAsync(attrs))
          : defaultClient.tags().tagContacts(attrs);
      assertEquals(Json.parse("{\"id\":5,\"name\":\"VIP\"}"), tag);
    }
    assertEquals(contactSnapshot, contact);
    assertEquals(List.of(contactSnapshot), contacts);
    server.verify(2, postRequestedFor(urlEqualTo("/tags"))
        .withRequestBody(equalToJson(
            "{\"name\":\"VIP\",\"contacts\":[{\"email\":\"a@x.com\"}],\"id\":5}")));
  }

  @Test
  @Tag("RES-287")
  void tagContactsOmitsIdWhenAbsent() throws Exception {
    server.stubFor(post(urlEqualTo("/tags"))
        .withRequestBody(equalToJson(
            "{\"name\":\"VIP\",\"contacts\":[{\"email\":\"a@x.com\"}]}"))
        .willReturn(aResponse().withStatus(200)
            .withBody("{\"tag\":{\"id\":5,\"name\":\"VIP\"}}")));
    Map<String, Object> attrs = TestSupport.map(
        "name", "VIP", "contacts", List.of(TestSupport.map("email", "a@x.com")));
    for (boolean async : new boolean[] {false, true}) {
      JsonNode tag = async
          ? await(defaultClient.tags().tagContactsAsync(attrs))
          : defaultClient.tags().tagContacts(attrs);
      assertEquals(Json.parse("{\"id\":5,\"name\":\"VIP\"}"), tag);
    }
    server.verify(2, postRequestedFor(urlEqualTo("/tags"))
        .withRequestBody(equalToJson(
            "{\"name\":\"VIP\",\"contacts\":[{\"email\":\"a@x.com\"}]}")));
  }

  @Test
  void tagContactsOmitsExplicitNullIdAndIgnoresUnknownKeys() throws Exception {
    server.stubFor(post(urlEqualTo("/tags"))
        .withRequestBody(equalToJson(
            "{\"name\":\"VIP\",\"contacts\":[{\"email\":\"a@x.com\"}]}"))
        .willReturn(aResponse().withStatus(200)
            .withBody("{\"tag\":{\"id\":5,\"name\":\"VIP\"}}")));
    Map<String, Object> attrs = new LinkedHashMap<>();
    attrs.put("name", "VIP");
    attrs.put("contacts", List.of(TestSupport.map("email", "a@x.com")));
    attrs.put("id", null);
    attrs.put("ignored", "x");
    Map<String, Object> snapshot = new LinkedHashMap<>(attrs);
    for (boolean async : new boolean[] {false, true}) {
      JsonNode tag = async
          ? await(defaultClient.tags().tagContactsAsync(attrs))
          : defaultClient.tags().tagContacts(attrs);
      assertEquals(Json.parse("{\"id\":5,\"name\":\"VIP\"}"), tag);
    }
    assertEquals(snapshot, attrs);
    server.verify(2, postRequestedFor(urlEqualTo("/tags"))
        .withRequestBody(equalToJson(
            "{\"name\":\"VIP\",\"contacts\":[{\"email\":\"a@x.com\"}]}")));
  }

  @Test
  @Tag("RES-288")
  void tagContactsRejectsEmptyContactsArrayBeforeIo() throws Exception {
    try (GistClient client = client(0)) {
      Map<String, Object> attrs = TestSupport.map(
          "name", "a", "contacts", List.of());
      assertInvalid(
          () -> client.tags().tagContacts(attrs),
          () -> client.tags().tagContactsAsync(attrs),
          "contacts must be a non-empty array");
    }
    assertEquals(0, server.getAllServeEvents().size());
  }

  @Test
  @Tag("RES-289")
  void tagContactsRejectsNonMapContactBeforeIo() throws Exception {
    try (GistClient client = client(0)) {
      Map<String, Object> attrs = TestSupport.map(
          "name", "VIP", "contacts", List.of("a@x.com"));
      assertInvalid(
          () -> client.tags().tagContacts(attrs),
          () -> client.tags().tagContactsAsync(attrs),
          "each contact must be a map");
    }
    assertEquals(0, server.getAllServeEvents().size());
  }

  @Test
  @Tag("RES-290")
  void tagContactsRejectsBlankNameBeforeIo() throws Exception {
    try (GistClient client = client(0)) {
      Map<String, Object> attrs = TestSupport.map(
          "name", " ", "contacts", List.of(TestSupport.map("email", "a@x.com")));
      assertInvalid(
          () -> client.tags().tagContacts(attrs),
          () -> client.tags().tagContactsAsync(attrs),
          "name is required");
    }
    assertEquals(0, server.getAllServeEvents().size());
  }

  @Test
  @Tag("RES-291")
  void untagContactsPostsStringKeysWithUntagTrue() throws Exception {
    server.stubFor(post(urlEqualTo("/tags"))
        .withRequestBody(equalToJson(
            "{\"name\":\"VIP\",\"contacts\":[{\"email\":\"a@x.com\",\"untag\":true}],\"id\":5}"))
        .willReturn(aResponse().withStatus(200)
            .withBody("{\"tag\":{\"id\":5,\"name\":\"VIP\"}}")));
    Map<String, Object> contact = new LinkedHashMap<>(TestSupport.map("email", "a@x.com"));
    List<Map<String, Object>> contacts = new ArrayList<>(List.of(contact));
    Map<String, Object> attrs = TestSupport.map(
        "name", "VIP", "contacts", contacts, "id", 5);
    Map<String, Object> attrsSnapshot = new LinkedHashMap<>(attrs);
    for (boolean async : new boolean[] {false, true}) {
      JsonNode tag = async
          ? await(defaultClient.tags().untagContactsAsync(attrs))
          : defaultClient.tags().untagContacts(attrs);
      assertEquals(Json.parse("{\"id\":5,\"name\":\"VIP\"}"), tag);
    }
    assertEquals(TestSupport.map("email", "a@x.com"), contact);
    assertFalse(contact.containsKey("untag"));
    assertEquals(attrsSnapshot, attrs);
    assertEquals(List.of(contact), contacts);
    server.verify(2, postRequestedFor(urlEqualTo("/tags"))
        .withRequestBody(equalToJson(
            "{\"name\":\"VIP\",\"contacts\":[{\"email\":\"a@x.com\",\"untag\":true}],\"id\":5}")));
  }

  @Test
  @Tag("RES-292")
  void untagContactsAddsUntagTrueToEveryContact() throws Exception {
    server.stubFor(post(urlEqualTo("/tags"))
        .withRequestBody(equalToJson(
            "{\"name\":\"VIP\",\"contacts\":[{\"email\":\"a@x.com\",\"untag\":true},"
                + "{\"email\":\"b@x.com\",\"untag\":true}]}"))
        .willReturn(aResponse().withStatus(200)
            .withBody("{\"tag\":{\"id\":5,\"name\":\"VIP\"}}")));
    Map<String, Object> first = TestSupport.map("email", "a@x.com");
    Map<String, Object> second = new LinkedHashMap<>(TestSupport.map("email", "b@x.com"));
    List<Map<String, Object>> contacts = new ArrayList<>();
    contacts.add(first);
    contacts.add(second);
    Map<String, Object> attrs = TestSupport.map("name", "VIP", "contacts", contacts);
    for (boolean async : new boolean[] {false, true}) {
      JsonNode tag = async
          ? await(defaultClient.tags().untagContactsAsync(attrs))
          : defaultClient.tags().untagContacts(attrs);
      assertEquals(Json.parse("{\"id\":5,\"name\":\"VIP\"}"), tag);
    }
    assertEquals(TestSupport.map("email", "a@x.com"), first);
    assertEquals(TestSupport.map("email", "b@x.com"), second);
    assertFalse(first.containsKey("untag"));
    assertFalse(second.containsKey("untag"));
    server.verify(2, postRequestedFor(urlEqualTo("/tags"))
        .withRequestBody(equalToJson(
            "{\"name\":\"VIP\",\"contacts\":[{\"email\":\"a@x.com\",\"untag\":true},"
                + "{\"email\":\"b@x.com\",\"untag\":true}]}")));
  }

  @Test
  @Tag("RES-293")
  void untagContactsRejectsNonArrayContactsBeforeIo() throws Exception {
    try (GistClient client = client(0)) {
      Map<String, Object> attrs = TestSupport.map("name", "a", "contacts", "x");
      assertInvalid(
          () -> client.tags().untagContacts(attrs),
          () -> client.tags().untagContactsAsync(attrs),
          "contacts must be a non-empty array");
    }
    assertEquals(0, server.getAllServeEvents().size());
  }

  @Test
  @Tag("RES-294")
  void untagContactsRejectsNonMapContactBeforeIo() throws Exception {
    try (GistClient client = client(0)) {
      Map<String, Object> attrs = TestSupport.map(
          "name", "VIP", "contacts", List.of("a@x.com"));
      assertInvalid(
          () -> client.tags().untagContacts(attrs),
          () -> client.tags().untagContactsAsync(attrs),
          "each contact must be a map");
    }
    assertEquals(0, server.getAllServeEvents().size());
  }

  @Test
  @Tag("RES-295")
  void deleteDeletesByIdAndUnwrapsTag() throws Exception {
    server.stubFor(delete(urlEqualTo("/tags/5"))
        .willReturn(aResponse().withStatus(200)
            .withBody("{\"tag\":{\"id\":5,\"deleted\":true}}")));
    for (boolean async : new boolean[] {false, true}) {
      JsonNode result = async
          ? await(defaultClient.tags().deleteAsync(5))
          : defaultClient.tags().delete(5);
      assertEquals(Json.parse("{\"id\":5,\"deleted\":true}"), result);
    }
    List<LoggedRequest> requests = server.findAll(deleteRequestedFor(urlEqualTo("/tags/5")));
    assertEquals(2, requests.size());
    for (LoggedRequest request : requests) {
      assertEquals("", request.getBodyAsString());
      assertFalse(request.containsHeader("Content-Type"));
    }
  }

  @Test
  @Tag("RES-296")
  void deleteRejectsBlankIdBeforeIo() throws Exception {
    try (GistClient client = client(0)) {
      for (String id : new String[] {"", "  "}) {
        assertInvalid(
            () -> client.tags().delete(id),
            () -> client.tags().deleteAsync(id),
            "id is required");
      }
    }
    assertEquals(0, server.getAllServeEvents().size());
  }

  @Test
  @Tag("CORE-034")
  void deleteRaisesOnHttp200ErrorsBody() throws Exception {
    server.stubFor(delete(urlEqualTo("/tags/3"))
        .willReturn(aResponse().withStatus(200).withBody(FAILURE)));
    TestSupport.RecordingPause pause = new TestSupport.RecordingPause();
    try (GistClient client = client(pause, 2)) {
      UnprocessableEntityError syncError =
          assertThrows(UnprocessableEntityError.class, () -> client.tags().delete(3));
      assertEquals("Something went wrong. Please try again later.", syncError.getMessage());
      assertEquals(Integer.valueOf(200), syncError.getStatus());
      assertEquals(FAILURE, syncError.getBody());
      assertTrue(syncError.getErrors().isEmpty());

      Throwable asyncError = asyncFailure(client.tags().deleteAsync(3));
      UnprocessableEntityError asyncHttp200 =
          assertInstanceOf(UnprocessableEntityError.class, asyncError);
      assertEquals("Something went wrong. Please try again later.", asyncHttp200.getMessage());
      assertEquals(Integer.valueOf(200), asyncHttp200.getStatus());
      assertEquals(FAILURE, asyncHttp200.getBody());
      assertTrue(asyncHttp200.getErrors().isEmpty());
    }
    assertTrue(pause.delays.isEmpty());
    server.verify(2, deleteRequestedFor(urlEqualTo("/tags/3")));
  }

  @Test
  void createSendsOnlyNameAndIgnoresUnknownKeys() throws Exception {
    server.stubFor(post(urlEqualTo("/tags"))
        .withRequestBody(equalToJson("{\"name\":\"VIP\"}"))
        .willReturn(aResponse().withStatus(201)
            .withBody("{\"tag\":{\"id\":4,\"name\":\"VIP\"}}")));
    Map<String, Object> attrs = TestSupport.map("name", "VIP", "id", 99, "extra", "x");
    for (boolean async : new boolean[] {false, true}) {
      JsonNode tag = async
          ? await(defaultClient.tags().createAsync(attrs))
          : defaultClient.tags().create(attrs);
      assertEquals(Json.parse("{\"id\":4,\"name\":\"VIP\"}"), tag);
    }
    server.verify(2, postRequestedFor(urlEqualTo("/tags"))
        .withRequestBody(equalToJson("{\"name\":\"VIP\"}")));
  }

  @Test
  void updateForcesPositionalIdAndSendsOnlyIdAndName() throws Exception {
    server.stubFor(post(urlEqualTo("/tags"))
        .withRequestBody(equalToJson("{\"id\":5,\"name\":\"VIP\"}"))
        .willReturn(aResponse().withStatus(200)
            .withBody("{\"tag\":{\"id\":5,\"name\":\"VIP\"}}")));
    Map<String, Object> attrs =
        TestSupport.map("name", "VIP", "id", 999, "extra", "x");
    for (boolean async : new boolean[] {false, true}) {
      JsonNode tag = async
          ? await(defaultClient.tags().updateAsync(5, attrs))
          : defaultClient.tags().update(5, attrs);
      assertEquals(Json.parse("{\"id\":5,\"name\":\"VIP\"}"), tag);
    }
    server.verify(2, postRequestedFor(urlEqualTo("/tags"))
        .withRequestBody(equalToJson("{\"id\":5,\"name\":\"VIP\"}")));
  }

  @Test
  void tagContactsRejectsBlankOptionalIdBeforeIo() throws Exception {
    try (GistClient client = client(0)) {
      Map<String, Object> attrs = TestSupport.map(
          "name", "VIP",
          "contacts", List.of(TestSupport.map("email", "a@x.com")),
          "id", " ");
      assertInvalid(
          () -> client.tags().tagContacts(attrs),
          () -> client.tags().tagContactsAsync(attrs),
          "id is required");
    }
    assertEquals(0, server.getAllServeEvents().size());
  }
}
