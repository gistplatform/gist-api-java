package com.getgist.api;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.delete;
import static com.github.tomakehurst.wiremock.client.WireMock.deleteRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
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

/** Contacts resource operations through GistClient in sync and async modes. */
@ExtendWith(ExecutedCaseTracker.class)
class ContactsTest {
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

  @Test
  void lookupCannotExpandToZeroOrMultipleIdentifiers() throws Exception {
    for (Object value : java.util.List.of(java.util.List.of(), new String[0],
        java.util.List.of("a", "b"), true, new StringBuilder(" "), "\uD800")) {
      Map<String, Object> lookup = TestSupport.map("email", value);
      assertInvalid(() -> defaultClient.contacts().deleteBy(lookup),
          () -> defaultClient.contacts().deleteByAsync(lookup), "email is invalid");
      assertInvalid(() -> defaultClient.contacts().findBy(lookup),
          () -> defaultClient.contacts().findByAsync(lookup), "email is invalid");
    }
    assertEquals(0, server.getAllServeEvents().size());
  }

  @Test
  @Tag("RES-068")
  void listRequestsQueryParamsAndReturnsPage() throws Exception {
    String body = "{\"contacts\":[{\"id\":1,\"email\":\"a@example.com\"}],\"pages\":{}}";
    server.stubFor(get(urlEqualTo("/contacts?page=2&per_page=10"))
        .willReturn(aResponse().withStatus(200).withBody(body)));
    Map<String, Object> query = TestSupport.map("page", 2, "per_page", 10);
    Map<String, Object> snapshot = new LinkedHashMap<>(query);
    for (boolean async : new boolean[] {false, true}) {
      Page page = async
          ? awaitPage(defaultClient.contacts().listAsync(query))
          : defaultClient.contacts().list(query);
      assertEquals(1, page.size());
      assertFalse(page.isEmpty());
      assertEquals(Json.parse("{\"id\":1,\"email\":\"a@example.com\"}"), page.get(0));
      assertEquals(0, page.pages().size());
      assertFalse(page.hasNextPage());
    }
    assertEquals(snapshot, query);
    server.verify(2, getRequestedFor(urlEqualTo("/contacts?page=2&per_page=10")));
  }

  @Test
  void listWithoutQueryUsesBarePath() throws Exception {
    server.stubFor(get(urlEqualTo("/contacts"))
        .willReturn(aResponse().withStatus(200).withBody("{\"contacts\":[],\"pages\":{}}")));
    for (boolean async : new boolean[] {false, true}) {
      Page page = async ? awaitPage(defaultClient.contacts().listAsync()) : defaultClient.contacts().list();
      assertTrue(page.isEmpty());
      assertEquals(0, page.pages().size());
    }
    server.verify(2, getRequestedFor(urlEqualTo("/contacts")));
  }

  @Test
  @Tag("RES-069")
  void findFetchesByIdAndUnwrapsContact() throws Exception {
    server.stubFor(get(urlEqualTo("/contacts/5"))
        .willReturn(aResponse().withStatus(200)
            .withBody("{\"contact\":{\"id\":5,\"email\":\"a@example.com\"}}")));
    for (boolean async : new boolean[] {false, true}) {
      JsonNode contact = async
          ? await(defaultClient.contacts().findAsync(5))
          : defaultClient.contacts().find(5);
      assertEquals(Json.parse("{\"id\":5,\"email\":\"a@example.com\"}"), contact);
    }
    server.verify(2, getRequestedFor(urlEqualTo("/contacts/5")));
  }

  @Test
  @Tag("RES-070")
  void findRejectsNullAndBlankIdsBeforeIo() throws Exception {
    try (GistClient client = client(0)) {
      for (Object id : new Object[] {null, "", "  "}) {
        assertInvalid(
            () -> client.contacts().find(id),
            () -> client.contacts().findAsync(id),
            "id is required");
      }
    }
    assertEquals(0, server.getAllServeEvents().size());
  }

  @Test
  @Tag("RES-071")
  void findRaisesNotFoundOn404() throws Exception {
    server.stubFor(get(urlEqualTo("/contacts/404"))
        .willReturn(aResponse().withStatus(404)
            .withBody("{\"errors\":[{\"code\":\"not_found\",\"message\":\"Contact not found\"}]}")));
    try (GistClient client = client(0)) {
      NotFoundError syncError =
          assertThrows(NotFoundError.class, () -> client.contacts().find(404));
      assertEquals("Contact not found", syncError.getMessage());
      assertEquals(Integer.valueOf(404), syncError.getStatus());
      assertEquals("not_found", syncError.getCode());
      Throwable asyncError = asyncFailure(client.contacts().findAsync(404));
      NotFoundError asyncNotFound = assertInstanceOf(NotFoundError.class, asyncError);
      assertEquals("Contact not found", asyncNotFound.getMessage());
    }
    server.verify(2, getRequestedFor(urlEqualTo("/contacts/404")));
  }

  @Test
  @Tag("RES-072")
  void findPercentEncodesSpacesInId() throws Exception {
    server.stubFor(get(urlEqualTo("/contacts/a%20b"))
        .willReturn(aResponse().withStatus(200).withBody("{\"contact\":{\"id\":\"a b\"}}")));
    for (boolean async : new boolean[] {false, true}) {
      JsonNode result = async
          ? await(defaultClient.contacts().findAsync("a b"))
          : defaultClient.contacts().find("a b");
      assertEquals(Json.parse("{\"id\":\"a b\"}"), result);
    }
    server.verify(2, getRequestedFor(urlEqualTo("/contacts/a%20b")));
  }

  @Test
  @Tag("RES-073")
  void findPercentEncodesSlashesInId() throws Exception {
    server.stubFor(get(urlEqualTo("/contacts/a%2Fb"))
        .willReturn(aResponse().withStatus(200).withBody("{\"contact\":{\"id\":\"a/b\"}}")));
    for (boolean async : new boolean[] {false, true}) {
      JsonNode result = async
          ? await(defaultClient.contacts().findAsync("a/b"))
          : defaultClient.contacts().find("a/b");
      assertEquals(Json.parse("{\"id\":\"a/b\"}"), result);
    }
    server.verify(2, getRequestedFor(urlEqualTo("/contacts/a%2Fb")));
  }

  @Test
  @Tag("RES-074")
  void findByEmailEncodesQueryAndUnwrapsContact() throws Exception {
    server.stubFor(get(urlEqualTo("/contacts?email=a%2Bb%40example.com"))
        .willReturn(aResponse().withStatus(200)
            .withBody("{\"contact\":{\"id\":7,\"email\":\"a+b@example.com\"}}")));
    Map<String, Object> lookup = TestSupport.map("email", "a+b@example.com");
    Map<String, Object> snapshot = new LinkedHashMap<>(lookup);
    for (boolean async : new boolean[] {false, true}) {
      JsonNode result = async
          ? await(defaultClient.contacts().findByAsync(lookup))
          : defaultClient.contacts().findBy(lookup);
      assertEquals(Json.parse("{\"id\":7,\"email\":\"a+b@example.com\"}"), result);
    }
    assertEquals(snapshot, lookup);
    server.verify(2, getRequestedFor(
        urlEqualTo("/contacts?email=a%2Bb%40example.com")));
  }

  @Test
  @Tag("RES-075")
  void findByUserIdSendsQuery() throws Exception {
    server.stubFor(get(urlEqualTo("/contacts?user_id=42"))
        .willReturn(aResponse().withStatus(200)
            .withBody("{\"contact\":{\"id\":7,\"user_id\":\"42\"}}")));
    for (boolean async : new boolean[] {false, true}) {
      JsonNode result = async
          ? await(defaultClient.contacts().findByAsync(TestSupport.map("user_id", 42)))
          : defaultClient.contacts().findBy(TestSupport.map("user_id", 42));
      assertEquals(Json.parse("{\"id\":7,\"user_id\":\"42\"}"), result);
    }
    server.verify(2, getRequestedFor(urlEqualTo("/contacts?user_id=42")));
  }

  @Test
  @Tag("RES-076")
  void findByRequiresExactlyOneIdentifier() throws Exception {
    try (GistClient client = client(0)) {
      assertInvalid(
          () -> client.contacts().findBy(TestSupport.map()),
          () -> client.contacts().findByAsync(TestSupport.map()),
          "pass exactly one of email or user_id");
      assertInvalid(
          () -> client.contacts().findBy(TestSupport.map("email", "a@example.com", "user_id", 42)),
          () -> client.contacts().findByAsync(
              TestSupport.map("email", "a@example.com", "user_id", 42)),
          "pass exactly one of email or user_id");
      assertInvalid(
          () -> client.contacts().findBy(null),
          () -> client.contacts().findByAsync(null),
          "pass exactly one of email or user_id");
    }
    assertEquals(0, server.getAllServeEvents().size());
  }

  @Test
  @Tag("RES-077")
  void findByRejectsPresentBlankIdentifiers() throws Exception {
    try (GistClient client = client(0)) {
      assertInvalid(
          () -> client.contacts().findBy(TestSupport.map("email", "")),
          () -> client.contacts().findByAsync(TestSupport.map("email", "")),
          "email must not be blank");
      assertInvalid(
          () -> client.contacts().findBy(TestSupport.map("email", "", "user_id", 7)),
          () -> client.contacts().findByAsync(TestSupport.map("email", "", "user_id", 7)),
          "email must not be blank");
      assertInvalid(
          () -> client.contacts().findBy(TestSupport.map("user_id", "  ")),
          () -> client.contacts().findByAsync(TestSupport.map("user_id", "  ")),
          "user_id must not be blank");
    }
    assertEquals(0, server.getAllServeEvents().size());
  }

  @Test
  @Tag("RES-078")
  void createPostsAttributesAndUnwrapsContact() throws Exception {
    server.stubFor(post(urlEqualTo("/contacts"))
        .withRequestBody(equalToJson("{\"email\":\"x@example.com\"}"))
        .withHeader("Content-Type", equalTo("application/json"))
        .willReturn(aResponse().withStatus(201)
            .withBody("{\"contact\":{\"id\":9,\"email\":\"x@example.com\"}}")));
    Map<String, Object> attrs = TestSupport.map("email", "x@example.com");
    Map<String, Object> snapshot = new LinkedHashMap<>(attrs);
    for (boolean async : new boolean[] {false, true}) {
      JsonNode contact = async
          ? await(defaultClient.contacts().createAsync(attrs))
          : defaultClient.contacts().create(attrs);
      assertEquals(Json.parse("{\"id\":9,\"email\":\"x@example.com\"}"), contact);
    }
    assertEquals(snapshot, attrs);
    server.verify(2, postRequestedFor(urlEqualTo("/contacts"))
        .withRequestBody(equalToJson("{\"email\":\"x@example.com\"}"))
        .withHeader("Content-Type", equalTo("application/json")));
  }

  @Test
  @Tag("RES-079")
  void createSendsSameBodyForStringKeyedMap() throws Exception {
    server.stubFor(post(urlEqualTo("/contacts"))
        .withRequestBody(equalTo("{\"email\":\"x@example.com\"}"))
        .willReturn(aResponse().withStatus(200)
            .withBody("{\"contact\":{\"id\":9,\"email\":\"x@example.com\"}}")));
    Map<String, Object> attrs = new LinkedHashMap<>();
    attrs.put("email", "x@example.com");
    Map<String, Object> snapshot = new LinkedHashMap<>(attrs);
    for (boolean async : new boolean[] {false, true}) {
      JsonNode contact = async
          ? await(defaultClient.contacts().createAsync(attrs))
          : defaultClient.contacts().create(attrs);
      assertEquals(Json.parse("{\"id\":9,\"email\":\"x@example.com\"}"), contact);
    }
    assertEquals(snapshot, attrs);
    server.verify(2, postRequestedFor(urlEqualTo("/contacts"))
        .withRequestBody(equalTo("{\"email\":\"x@example.com\"}")));
  }

  @Test
  @Tag("RES-080")
  void createLetsCallerBuiltOverridesWin() throws Exception {
    // Java adaptation: caller map construction replaces Ruby positional map plus keywords.
    server.stubFor(post(urlEqualTo("/contacts"))
        .withRequestBody(equalTo("{\"name\":\"B\"}"))
        .willReturn(aResponse().withStatus(201)
            .withBody("{\"contact\":{\"id\":9,\"name\":\"B\"}}")));
    Map<String, Object> attrs = new LinkedHashMap<>();
    attrs.put("name", "A");
    attrs.put("name", "B");
    for (boolean async : new boolean[] {false, true}) {
      JsonNode contact = async
          ? await(defaultClient.contacts().createAsync(attrs))
          : defaultClient.contacts().create(attrs);
      assertEquals(Json.parse("{\"id\":9,\"name\":\"B\"}"), contact);
    }
    assertEquals(TestSupport.map("name", "B"), attrs);
    server.verify(2, postRequestedFor(urlEqualTo("/contacts"))
        .withRequestBody(equalTo("{\"name\":\"B\"}")));
  }

  @Test
  @Tag("RES-081")
  void deleteDeletesByIdAndUnwrapsContact() throws Exception {
    server.stubFor(delete(urlEqualTo("/contacts/5"))
        .willReturn(aResponse().withStatus(200)
            .withBody("{\"contact\":{\"id\":5,\"deleted\":true}}")));
    for (boolean async : new boolean[] {false, true}) {
      JsonNode result = async
          ? await(defaultClient.contacts().deleteAsync(5))
          : defaultClient.contacts().delete(5);
      assertEquals(Json.parse("{\"id\":5,\"deleted\":true}"), result);
    }
    List<LoggedRequest> requests =
        server.findAll(deleteRequestedFor(urlEqualTo("/contacts/5")));
    assertEquals(2, requests.size());
    for (LoggedRequest request : requests) {
      assertEquals("", request.getBodyAsString());
      assertFalse(request.containsHeader("Content-Type"));
    }
  }

  @Test
  @Tag("RES-082")
  void deleteRejectsNullIdBeforeIo() throws Exception {
    try (GistClient client = client(0)) {
      assertInvalid(
          () -> client.contacts().delete(null),
          () -> client.contacts().deleteAsync(null),
          "id is required");
    }
    assertEquals(0, server.getAllServeEvents().size());
  }

  @Test
  @Tag("RES-083")
  void deleteRejectsDotPathIdsBeforeIo() throws Exception {
    try (GistClient client = client(0)) {
      for (String id : new String[] {"..", "."}) {
        assertInvalid(
            () -> client.contacts().delete(id),
            () -> client.contacts().deleteAsync(id),
            "id is invalid");
      }
    }
    assertEquals(0, server.getAllServeEvents().size());
  }

  @Test
  @Tag("RES-084")
  void deleteByEmailSendsNoBodyAndUnwrapsContact() throws Exception {
    server.stubFor(delete(urlEqualTo("/contacts?email=a%2Bb%40example.com"))
        .willReturn(aResponse().withStatus(200)
            .withBody("{\"contact\":{\"id\":7,\"email\":\"a+b@example.com\"}}")));
    for (boolean async : new boolean[] {false, true}) {
      JsonNode result = async
          ? await(defaultClient.contacts().deleteByAsync(
              TestSupport.map("email", "a+b@example.com")))
          : defaultClient.contacts().deleteBy(TestSupport.map("email", "a+b@example.com"));
      assertEquals(Json.parse("{\"id\":7,\"email\":\"a+b@example.com\"}"), result);
    }
    List<LoggedRequest> requests = server.findAll(
        deleteRequestedFor(urlEqualTo("/contacts?email=a%2Bb%40example.com")));
    assertEquals(2, requests.size());
    for (LoggedRequest request : requests) {
      assertEquals("", request.getBodyAsString());
      assertFalse(request.containsHeader("Content-Type"));
    }
  }

  @Test
  @Tag("RES-085")
  void deleteByUserIdUnwrapsContact() throws Exception {
    server.stubFor(delete(urlEqualTo("/contacts?user_id=42"))
        .willReturn(aResponse().withStatus(200)
            .withBody("{\"contact\":{\"id\":7,\"user_id\":\"42\"}}")));
    for (boolean async : new boolean[] {false, true}) {
      JsonNode result = async
          ? await(defaultClient.contacts().deleteByAsync(TestSupport.map("user_id", 42)))
          : defaultClient.contacts().deleteBy(TestSupport.map("user_id", 42));
      assertEquals(Json.parse("{\"id\":7,\"user_id\":\"42\"}"), result);
    }
    server.verify(2, deleteRequestedFor(urlEqualTo("/contacts?user_id=42")));
  }

  @Test
  @Tag("RES-086")
  void deleteByRequiresExactlyOneIdentifier() throws Exception {
    try (GistClient client = client(0)) {
      assertInvalid(
          () -> client.contacts().deleteBy(TestSupport.map()),
          () -> client.contacts().deleteByAsync(TestSupport.map()),
          "pass exactly one of email or user_id");
      assertInvalid(
          () -> client.contacts().deleteBy(
              TestSupport.map("email", "a@example.com", "user_id", 42)),
          () -> client.contacts().deleteByAsync(
              TestSupport.map("email", "a@example.com", "user_id", 42)),
          "pass exactly one of email or user_id");
    }
    assertEquals(0, server.getAllServeEvents().size());
  }

  @Test
  @Tag("RES-087")
  void deleteByRejectsPresentBlankIdentifiers() throws Exception {
    try (GistClient client = client(0)) {
      assertInvalid(
          () -> client.contacts().deleteBy(TestSupport.map("email", "")),
          () -> client.contacts().deleteByAsync(TestSupport.map("email", "")),
          "email must not be blank");
      assertInvalid(
          () -> client.contacts().deleteBy(TestSupport.map("user_id", 7, "email", " ")),
          () -> client.contacts().deleteByAsync(TestSupport.map("user_id", 7, "email", " ")),
          "email must not be blank");
      assertInvalid(
          () -> client.contacts().deleteBy(TestSupport.map("user_id", " ")),
          () -> client.contacts().deleteByAsync(TestSupport.map("user_id", " ")),
          "user_id must not be blank");
    }
    assertEquals(0, server.getAllServeEvents().size());
  }

  @Test
  @Tag("RES-088")
  void batchCreatePostsContactsArrayAndReturnsWholeBody() throws Exception {
    server.stubFor(post(urlEqualTo("/contacts/batch"))
        .withRequestBody(equalToJson(
            "{\"contacts\":[{\"email\":\"a@example.com\"},{\"email\":\"b@example.com\"}]}"))
        .withHeader("Content-Type", equalTo("application/json"))
        .willReturn(aResponse().withStatus(200)
            .withBody("{\"batch_id\":\"batch-1\",\"status\":\"queued\"}")));
    List<Map<String, Object>> contacts = new ArrayList<>();
    contacts.add(TestSupport.map("email", "a@example.com"));
    contacts.add(TestSupport.map("email", "b@example.com"));
    Map<String, Object> payload = TestSupport.map("contacts", contacts);
    Map<String, Object> snapshot = new LinkedHashMap<>(payload);
    List<Map<String, Object>> contactsSnapshot = new ArrayList<>(contacts);
    for (boolean async : new boolean[] {false, true}) {
      JsonNode result = async
          ? await(defaultClient.contacts().batchCreateAsync(payload))
          : defaultClient.contacts().batchCreate(payload);
      assertEquals(Json.parse("{\"batch_id\":\"batch-1\",\"status\":\"queued\"}"), result);
    }
    assertEquals(snapshot, payload);
    assertEquals(contactsSnapshot, contacts);
    assertEquals(2, contacts.size());
    server.verify(2, postRequestedFor(urlEqualTo("/contacts/batch"))
        .withRequestBody(equalToJson(
            "{\"contacts\":[{\"email\":\"a@example.com\"},{\"email\":\"b@example.com\"}]}")));
  }

  @Test
  @Tag("RES-089")
  void batchCreateRejectsNonArrayContactsBeforeIo() throws Exception {
    try (GistClient client = client(0)) {
      Map<String, Object> nonArray = TestSupport.map("contacts", "x");
      assertInvalid(
          () -> client.contacts().batchCreate(nonArray),
          () -> client.contacts().batchCreateAsync(nonArray),
          "contacts must be an array");
      Map<String, Object> missing = TestSupport.map();
      assertInvalid(
          () -> client.contacts().batchCreate(missing),
          () -> client.contacts().batchCreateAsync(missing),
          "contacts must be an array");
    }
    assertEquals(0, server.getAllServeEvents().size());
  }

  @Test
  @Tag("CORE-024")
  void batchCreateRaisesOnHttp200ErrorsBody() throws Exception {
    server.stubFor(post(urlEqualTo("/contacts/batch"))
        .willReturn(aResponse().withStatus(200).withBody(FAILURE)));
    TestSupport.RecordingPause pause = new TestSupport.RecordingPause();
    Map<String, Object> payload =
        TestSupport.map("contacts", List.of(TestSupport.map("email", "a@example.com")));
    try (GistClient client = client(pause, 2)) {
      UnprocessableEntityError syncError = assertThrows(
          UnprocessableEntityError.class, () -> client.contacts().batchCreate(payload));
      assertEquals("Something went wrong. Please try again later.", syncError.getMessage());
      assertEquals(Integer.valueOf(200), syncError.getStatus());
      assertEquals(FAILURE, syncError.getBody());
      assertTrue(syncError.getErrors().isEmpty());

      Throwable asyncError = asyncFailure(client.contacts().batchCreateAsync(payload));
      UnprocessableEntityError asyncHttp200 =
          assertInstanceOf(UnprocessableEntityError.class, asyncError);
      assertEquals("Something went wrong. Please try again later.", asyncHttp200.getMessage());
      assertEquals(Integer.valueOf(200), asyncHttp200.getStatus());
      assertEquals(FAILURE, asyncHttp200.getBody());
      assertTrue(asyncHttp200.getErrors().isEmpty());
    }
    assertTrue(pause.delays.isEmpty());
    server.verify(2, postRequestedFor(urlEqualTo("/contacts/batch")));
  }

  @Test
  @Tag("RES-090")
  void batchStatusFetchesWholeBody() throws Exception {
    server.stubFor(get(urlEqualTo("/contacts/batch/batch-1"))
        .willReturn(aResponse().withStatus(200)
            .withBody("{\"batch_id\":\"batch-1\",\"status\":\"complete\"}")));
    for (boolean async : new boolean[] {false, true}) {
      JsonNode result = async
          ? await(defaultClient.contacts().batchStatusAsync("batch-1"))
          : defaultClient.contacts().batchStatus("batch-1");
      assertEquals(Json.parse("{\"batch_id\":\"batch-1\",\"status\":\"complete\"}"), result);
    }
    server.verify(2, getRequestedFor(urlEqualTo("/contacts/batch/batch-1")));
  }

  @Test
  @Tag("RES-091")
  void batchStatusRejectsMissingBatchId() throws Exception {
    try (GistClient client = client(0)) {
      assertInvalid(
          () -> client.contacts().batchStatus(null),
          () -> client.contacts().batchStatusAsync(null),
          "batch_id is required");
      assertInvalid(
          () -> client.contacts().batchStatus("  "),
          () -> client.contacts().batchStatusAsync("  "),
          "batch_id is required");
    }
    assertEquals(0, server.getAllServeEvents().size());
  }

  @Test
  @Tag("RES-092")
  void companiesReturnsPageOfRecords() throws Exception {
    server.stubFor(get(urlEqualTo("/contacts/5/companies"))
        .willReturn(aResponse().withStatus(200)
            .withBody("{\"companies\":[{\"id\":21,\"name\":\"Acme\"}],\"pages\":{}}")));
    for (boolean async : new boolean[] {false, true}) {
      Page page = async
          ? awaitPage(defaultClient.contacts().companiesAsync(5))
          : defaultClient.contacts().companies(5);
      assertEquals(1, page.size());
      assertEquals(Json.parse("{\"id\":21,\"name\":\"Acme\"}"), page.get(0));
      assertEquals(0, page.pages().size());
    }
    server.verify(2, getRequestedFor(urlEqualTo("/contacts/5/companies")));
  }

  @Test
  @Tag("RES-093")
  void companiesRejectsInvalidContactId() throws Exception {
    try (GistClient client = client(0)) {
      assertInvalid(
          () -> client.contacts().companies(null),
          () -> client.contacts().companiesAsync(null),
          "contact_id is required");
      assertInvalid(
          () -> client.contacts().companies(""),
          () -> client.contacts().companiesAsync(""),
          "contact_id is required");
      assertInvalid(
          () -> client.contacts().companies("."),
          () -> client.contacts().companiesAsync("."),
          "contact_id is invalid");
    }
    assertEquals(0, server.getAllServeEvents().size());
  }

  @Test
  @Tag("RES-094")
  void addCompanyPostsCompanyIdAndUnwrapsCompany() throws Exception {
    server.stubFor(post(urlEqualTo("/contacts/5/companies"))
        .withRequestBody(equalToJson("{\"id\":21}"))
        .willReturn(aResponse().withStatus(201)
            .withBody("{\"company\":{\"id\":21,\"name\":\"Acme\"}}")));
    Map<String, Object> attrs = TestSupport.map("id", 21);
    Map<String, Object> snapshot = new LinkedHashMap<>(attrs);
    for (boolean async : new boolean[] {false, true}) {
      JsonNode result = async
          ? await(defaultClient.contacts().addCompanyAsync(5, attrs))
          : defaultClient.contacts().addCompany(5, attrs);
      assertEquals(Json.parse("{\"id\":21,\"name\":\"Acme\"}"), result);
    }
    assertEquals(snapshot, attrs);
    server.verify(2, postRequestedFor(urlEqualTo("/contacts/5/companies"))
        .withRequestBody(equalToJson("{\"id\":21}")));
  }

  @Test
  @Tag("RES-095")
  void addCompanyPostsExternalIdAttribute() throws Exception {
    server.stubFor(post(urlEqualTo("/contacts/5/companies"))
        .withRequestBody(equalToJson("{\"external_id\":\"ext-1\"}"))
        .willReturn(aResponse().withStatus(201)
            .withBody("{\"company\":{\"id\":21,\"external_id\":\"ext-1\"}}")));
    for (boolean async : new boolean[] {false, true}) {
      JsonNode result = async
          ? await(defaultClient.contacts().addCompanyAsync(5, TestSupport.map("external_id", "ext-1")))
          : defaultClient.contacts().addCompany(5, TestSupport.map("external_id", "ext-1"));
      assertEquals(Json.parse("{\"id\":21,\"external_id\":\"ext-1\"}"), result);
    }
    server.verify(2, postRequestedFor(urlEqualTo("/contacts/5/companies"))
        .withRequestBody(equalToJson("{\"external_id\":\"ext-1\"}")));
  }

  @Test
  @Tag("RES-096")
  void addCompanyRejectsInvalidContactId() throws Exception {
    try (GistClient client = client(0)) {
      assertInvalid(
          () -> client.contacts().addCompany(null, TestSupport.map("id", 21)),
          () -> client.contacts().addCompanyAsync(null, TestSupport.map("id", 21)),
          "contact_id is required");
      assertInvalid(
          () -> client.contacts().addCompany("", TestSupport.map("id", 21)),
          () -> client.contacts().addCompanyAsync("", TestSupport.map("id", 21)),
          "contact_id is required");
      assertInvalid(
          () -> client.contacts().addCompany(".", TestSupport.map("id", 21)),
          () -> client.contacts().addCompanyAsync(".", TestSupport.map("id", 21)),
          "contact_id is invalid");
    }
    assertEquals(0, server.getAllServeEvents().size());
  }

  @Test
  @Tag("RES-097")
  void addCompanyRaisesOnHttp200ErrorsBody() throws Exception {
    server.stubFor(post(urlEqualTo("/contacts/5/companies"))
        .willReturn(aResponse().withStatus(200).withBody("{\"errors\":[\"x\"]}")));
    try (GistClient client = client(0)) {
      UnprocessableEntityError syncError = assertThrows(
          UnprocessableEntityError.class,
          () -> client.contacts().addCompany(5, TestSupport.map("id", 21)));
      assertEquals("x", syncError.getMessage());
      Throwable asyncError = asyncFailure(
          client.contacts().addCompanyAsync(5, TestSupport.map("id", 21)));
      UnprocessableEntityError asyncHttp200 =
          assertInstanceOf(UnprocessableEntityError.class, asyncError);
      assertEquals("x", asyncHttp200.getMessage());
    }
    server.verify(2, postRequestedFor(urlEqualTo("/contacts/5/companies")));
  }

  @Test
  @Tag("RES-098")
  void removeCompanyDeletesLinkAndUnwrapsCompany() throws Exception {
    server.stubFor(delete(urlEqualTo("/contacts/5/companies/21"))
        .willReturn(aResponse().withStatus(200)
            .withBody("{\"company\":{\"id\":21,\"deleted\":true}}")));
    for (boolean async : new boolean[] {false, true}) {
      JsonNode result = async
          ? await(defaultClient.contacts().removeCompanyAsync(5, 21))
          : defaultClient.contacts().removeCompany(5, 21);
      assertEquals(Json.parse("{\"id\":21,\"deleted\":true}"), result);
    }
    List<LoggedRequest> requests =
        server.findAll(deleteRequestedFor(urlEqualTo("/contacts/5/companies/21")));
    assertEquals(2, requests.size());
    for (LoggedRequest request : requests) {
      assertEquals("", request.getBodyAsString());
      assertFalse(request.containsHeader("Content-Type"));
    }
  }

  @Test
  @Tag("RES-099")
  void removeCompanyRejectsInvalidContactId() throws Exception {
    try (GistClient client = client(0)) {
      for (Object contactId : new Object[] {null, ""}) {
        assertInvalid(
            () -> client.contacts().removeCompany(contactId, 21),
            () -> client.contacts().removeCompanyAsync(contactId, 21),
            "contact_id is required");
      }
      assertInvalid(
          () -> client.contacts().removeCompany(".", 21),
          () -> client.contacts().removeCompanyAsync(".", 21),
          "contact_id is invalid");
    }
    assertEquals(0, server.getAllServeEvents().size());
  }

  @Test
  @Tag("RES-100")
  void removeCompanyRejectsInvalidCompanyId() throws Exception {
    try (GistClient client = client(0)) {
      for (Object companyId : new Object[] {null, ""}) {
        assertInvalid(
            () -> client.contacts().removeCompany(5, companyId),
            () -> client.contacts().removeCompanyAsync(5, companyId),
            "company_id is required");
      }
      assertInvalid(
          () -> client.contacts().removeCompany(5, "."),
          () -> client.contacts().removeCompanyAsync(5, "."),
          "company_id is invalid");
    }
    assertEquals(0, server.getAllServeEvents().size());
  }

  @Test
  @Tag("CORE-023")
  void createRaisesOnHttp200ErrorsBodyWithFirstMessage() throws Exception {
    server.stubFor(post(urlEqualTo("/contacts"))
        .willReturn(aResponse().withStatus(200).withBody(FAILURE)));
    TestSupport.RecordingPause pause = new TestSupport.RecordingPause();
    try (GistClient client = client(pause, 2)) {
      Map<String, Object> attrs = TestSupport.map("email", "a@example.com");
      UnprocessableEntityError syncError = assertThrows(
          UnprocessableEntityError.class, () -> client.contacts().create(attrs));
      assertEquals(Integer.valueOf(200), syncError.getStatus());
      assertEquals("Something went wrong. Please try again later.", syncError.getMessage());
      assertTrue(syncError.getErrors().isEmpty());
      assertEquals(FAILURE, syncError.getBody());

      Throwable asyncError = asyncFailure(client.contacts().createAsync(attrs));
      UnprocessableEntityError asyncHttp200 =
          assertInstanceOf(UnprocessableEntityError.class, asyncError);
      assertEquals(Integer.valueOf(200), asyncHttp200.getStatus());
      assertEquals("Something went wrong. Please try again later.", asyncHttp200.getMessage());
      assertTrue(asyncHttp200.getErrors().isEmpty());
      assertEquals(FAILURE, asyncHttp200.getBody());
    }
    assertTrue(pause.delays.isEmpty());
    server.verify(2, postRequestedFor(urlEqualTo("/contacts")));
  }

  @Test
  @Tag("CORE-027")
  void findReturnsEnvelopeWhenPresentAlongsideErrors() throws Exception {
    server.stubFor(get(urlEqualTo("/contacts/5"))
        .willReturn(aResponse().withStatus(200)
            .withBody("{\"contact\":{\"id\":5},\"errors\":[\"ignored\"]}")));
    for (boolean async : new boolean[] {false, true}) {
      JsonNode result = async
          ? await(defaultClient.contacts().findAsync(5))
          : defaultClient.contacts().find(5);
      assertEquals(Json.parse("{\"id\":5}"), result);
    }
    server.verify(2, getRequestedFor(urlEqualTo("/contacts/5")));
  }

  @Test
  @Tag("CORE-029")
  void batchStatusLeavesErrorsAlone() throws Exception {
    String body = "{\"status\":\"completed\",\"errors\":[{\"email\":\"bad\",\"message\":\"Invalid email\"}]}";
    server.stubFor(get(urlEqualTo("/contacts/batch/b1"))
        .willReturn(aResponse().withStatus(200).withBody(body)));
    for (boolean async : new boolean[] {false, true}) {
      JsonNode result = async
          ? await(defaultClient.contacts().batchStatusAsync("b1"))
          : defaultClient.contacts().batchStatus("b1");
      assertEquals(Json.parse(body), result);
    }
    server.verify(2, getRequestedFor(urlEqualTo("/contacts/batch/b1")));
  }

  @Test
  void createSendsLiteralAttributesWithoutAliasTranslationOrMutation() throws Exception {
    String expected =
        "{\"name\":\"Ada\",\"custom_properties\":{\"tier\":\"gold\",\"active\":true},"
            + "\"tags\":[\"vip\"],\"unknown_key\":{\"nested\":[1,2]}}";
    server.stubFor(post(urlEqualTo("/contacts"))
        .withRequestBody(equalToJson(expected))
        .willReturn(aResponse().withStatus(201).withBody("{\"contact\":{\"id\":9}}")));
    Map<String, Object> custom = TestSupport.map("tier", "gold", "active", true);
    Map<String, Object> originalCustom = new LinkedHashMap<>(custom);
    List<String> tags = new ArrayList<>(List.of("vip"));
    Map<String, Object> attrs = TestSupport.map(
        "name", "Ada",
        "custom_properties", custom,
        "tags", tags,
        "unknown_key", TestSupport.map("nested", List.of(1, 2)));
    for (boolean async : new boolean[] {false, true}) {
      JsonNode result = async
          ? await(defaultClient.contacts().createAsync(attrs))
          : defaultClient.contacts().create(attrs);
      assertEquals(Json.parse("{\"id\":9}"), result);
    }
    assertEquals(originalCustom, custom);
    assertEquals(List.of("vip"), tags);
    assertFalse(attrs.containsKey("full_name"));
    server.verify(2, postRequestedFor(urlEqualTo("/contacts"))
        .withRequestBody(equalToJson(expected)));
  }
}
