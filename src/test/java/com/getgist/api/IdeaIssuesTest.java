package com.getgist.api;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.anyRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.anyUrl;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.urlMatching;
import static com.github.tomakehurst.wiremock.stubbing.Scenario.STARTED;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.verification.LoggedRequest;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import java.util.regex.Pattern;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.function.Executable;

/** Idea issue discovery, search, linking and creation, cases RES-375 through RES-380. */
@ExtendWith(ExecutedCaseTracker.class)
class IdeaIssuesTest {
  private static final String LINEAR_ISSUE =
      "{\"id\":7,\"provider\":\"linear\",\"identifier\":\"ENG-7\",\"title\":\"Export reports\","
          + "\"url\":\"https://linear.app/acme/issue/ENG-7\",\"state\":\"In Progress\","
          + "\"state_type\":\"started\",\"sync\":false,"
          + "\"updated_at\":\"2026-12-01T09:00:00.000Z\"}";
  private static final String EXTERNAL_ISSUE =
      "{\"id\":8,\"provider\":\"app-27\",\"identifier\":\"ENG-7\",\"title\":\"Export reports\","
          + "\"url\":\"https://issues.example/E-7\",\"state\":\"In Progress\","
          + "\"state_type\":\"started\",\"sync\":false,"
          + "\"updated_at\":\"2026-12-01T09:00:00.000Z\",\"external_id\":\"ext-7\"}";
  private static final String SECOND_EXTERNAL_ISSUE =
      EXTERNAL_ISSUE.replace("\"id\":8", "\"id\":12")
          .replace("ext-7", "ext-12")
          .replace("ENG-7", "ENG-12");
  private static final String GITHUB_ISSUE =
      "{\"id\":9,\"provider\":\"github\",\"identifier\":\"acme/widgets#8\","
          + "\"title\":\"Export reports\",\"url\":\"https://github.com/acme/widgets/issues/8\","
          + "\"state\":\"In Progress\",\"state_type\":\"started\",\"sync\":false,"
          + "\"updated_at\":\"2026-12-01T09:00:00.000Z\"}";
  private static final String JIRA_ISSUE =
      "{\"id\":10,\"provider\":\"jira\",\"identifier\":\"ENG-7\",\"title\":\"Export reports\","
          + "\"url\":\"https://acme.atlassian.net/browse/ENG-7\",\"state\":\"In Progress\","
          + "\"state_type\":\"started\",\"sync\":false,"
          + "\"updated_at\":\"2026-12-01T09:00:00.000Z\"}";
  private static final String PROVIDER_SUMMARY =
      "{\"provider\":\"app-27\",\"name\":\"Acme Issues\",\"revision\":\"r1\","
          + "\"states\":[\"open\",\"started\"],\"enabled\":true,\"mapping\":{}}";
  private static final String GITHUB_DESTINATION =
      "{\"repository\":\"acme/widgets\",\"repository_id\":\"33\",\"visibility\":\"private\"}";
  private static final String JIRA_DESTINATION =
      "{\"site_id\":\"site-1\",\"project_id\":\"100\",\"project_name\":\"ENG\","
          + "\"issue_type_id\":\"10001\",\"issue_type_name\":\"Task\","
          + "\"create_enabled\":true,\"required_fields\":[],\"revision\":\"jira-r1\"}";
  private static final String UPDATED_LIST =
      "{\"issues\":[" + LINEAR_ISSUE + "," + EXTERNAL_ISSUE + "," + GITHUB_ISSUE + ","
          + JIRA_ISSUE + "],\"providers\":[" + PROVIDER_SUMMARY + "],"
          + "\"github_destination\":" + GITHUB_DESTINATION + ","
          + "\"jira_destination\":" + JIRA_DESTINATION + ",\"extra\":\"kept\"}";
  private static final String READ_ONLY = "sk-gist-read-only";
  private static final String INVALID_RECORD =
      "{\"errors\":[{\"code\":\"invalid_record\","
          + "\"message\":\"Invalid Feedback parameters\"}]}";
  private static final String CONFLICT =
      "{\"errors\":[{\"code\":\"not_valid\",\"field\":\"issue\",\"value\":null,"
          + "\"message\":\"Check the linked issues and request ID\"}]}";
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

  private static GistClient client(String token, int maxRetries, TestSupport.RecordingPause pause) {
    return GistClient.builder()
        .accessToken(token)
        .baseUrl(server.baseUrl())
        .openTimeout(Duration.ofSeconds(2))
        .readTimeout(Duration.ofSeconds(2))
        .maxRetries(maxRetries)
        .hooks(TestSupport.hooks(pause))
        .build();
  }

  private static GistClient client() {
    return client(TestSupport.TOKEN, 0, new TestSupport.RecordingPause());
  }

  private static JsonNode await(CompletableFuture<JsonNode> future) throws Exception {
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

  private static Throwable callFailure(
      boolean async, Executable syncCall, Supplier<? extends CompletableFuture<?>> asyncCall)
      throws Exception {
    if (!async) {
      return assertThrows(Error.class, syncCall);
    }
    return asyncFailure(asyncCall.get());
  }

  private static void assertLocalFailure(
      boolean async,
      Executable syncCall,
      Supplier<? extends CompletableFuture<?>> asyncCall,
      String message) throws Exception {
    if (!async) {
      IllegalArgumentException error = assertThrows(IllegalArgumentException.class, syncCall);
      assertEquals(message, error.getMessage());
    } else {
      Throwable failure = asyncFailure(asyncCall.get());
      IllegalArgumentException error =
          assertInstanceOf(IllegalArgumentException.class, failure);
      assertEquals(message, error.getMessage());
    }
  }

  private static void assertJson(String expected, JsonNode actual) throws Exception {
    assertEquals(Json.parse(expected), actual);
  }

  private static void assertNoQuery(String path) {
    server.verify(0, anyRequestedFor(urlMatching(Pattern.quote(path) + "\\?.*")));
  }

  private static void assertGetRequests(String path, String token, int expectedCount) {
    List<LoggedRequest> requests = server.findAll(getRequestedFor(urlEqualTo(path)));
    assertEquals(expectedCount, requests.size());
    for (LoggedRequest request : requests) {
      assertEquals("Bearer " + token, request.getHeader("Authorization"));
      assertEquals("application/json", request.getHeader("Accept"));
      assertFalse(request.containsHeader("Content-Type"));
    }
  }

  private static void assertApiError(
      Throwable failure,
      Class<? extends ApiError> expectedClass,
      int status,
      String code,
      String message,
      String body) throws Exception {
    ApiError error = assertInstanceOf(expectedClass, failure);
    assertEquals(expectedClass, error.getClass());
    assertEquals(Integer.valueOf(status), error.getStatus());
    assertEquals(code, error.getCode());
    assertEquals(message, error.getMessage());
    assertEquals(body, error.getBody());
  }

  private static void assertIssueConflict(Throwable failure) throws Exception {
    assertApiError(
        failure,
        ApiError.class,
        409,
        "not_valid",
        "Check the linked issues and request ID",
        CONFLICT);
    ApiError error = (ApiError) failure;
    assertEquals(1, error.getErrors().size());
    assertEquals("issue", error.getErrors().get(0).get("field").asText());
    assertTrue(error.getErrors().get(0).get("value").isNull());
  }

  @Test
  @Tag("RES-375")
  void listFetchesWholeIssuesBodyWithoutPagingOrUnwrapping() throws Exception {
    String path = "/ideas/42/issues";
    String body = "{\"issues\":[" + LINEAR_ISSUE + "]}";
    server.stubFor(get(urlEqualTo(path))
        .willReturn(aResponse().withStatus(200).withBody(body)));
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        JsonNode result = async
            ? await(client.ideaIssues().listAsync(42))
            : client.ideaIssues().list(42);
        assertJson(body, result);
        assertTrue(result.isObject());
        assertEquals(1, result.size());
        assertTrue(result.get("issues").isArray());
        assertEquals(1, result.get("issues").size());
        assertJson(LINEAR_ISSUE, result.get("issues").get(0));
        assertNull(result.get("next_page"));
      }
    }
    assertGetRequests(path, TestSupport.TOKEN, 2);
    assertNoQuery(path);
    server.verify(2, anyRequestedFor(anyUrl()));
  }

  @Test
  @Tag("RES-376")
  void listPreservesProvidersAndDestinationsMetadataAlongsideIssues() throws Exception {
    String path = "/ideas/42/issues";
    server.stubFor(get(urlEqualTo(path))
        .willReturn(aResponse().withStatus(200).withBody(UPDATED_LIST)));
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        JsonNode result = async
            ? await(client.ideaIssues().listAsync(42))
            : client.ideaIssues().list(42);
        assertJson(UPDATED_LIST, result);
        assertEquals(5, result.size());
        assertEquals(4, result.get("issues").size());
        assertJson(PROVIDER_SUMMARY, result.get("providers").get(0));
        assertJson(GITHUB_DESTINATION, result.get("github_destination"));
        assertJson(JIRA_DESTINATION, result.get("jira_destination"));
        assertEquals("kept", result.get("extra").asText());
      }
    }
    assertGetRequests(path, TestSupport.TOKEN, 2);
    assertNoQuery(path);
    server.verify(2, anyRequestedFor(anyUrl()));
  }

  @Test
  @Tag("RES-377")
  void searchPostsProviderAndQueryAndReturnsWholeIssuesBody() throws Exception {
    String path = "/ideas/42/issues/search";
    String payload = "{\"provider\":\"app-27\",\"query\":\"Export report\"}";
    String issue =
        "{\"external_id\":\"ext-7\",\"identifier\":\"ENG-7\",\"title\":\"Export report\","
            + "\"url\":\"https://issues.example/E-7\",\"state\":\"Open\","
            + "\"state_type\":\"open\"}";
    String body = "{\"issues\":[" + issue + "]}";
    server.stubFor(post(urlEqualTo(path))
        .withRequestBody(equalTo(payload))
        .willReturn(aResponse().withStatus(200).withBody(body)));
    Map<String, Object> attrs = TestSupport.map("provider", "app-27", "query", "Export report");
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        JsonNode result = async
            ? await(client.ideaIssues().searchAsync(42, attrs))
            : client.ideaIssues().search(42, attrs);
        assertJson(body, result);
        assertTrue(result.isObject());
        assertEquals(1, result.size());
        assertJson(issue, result.get("issues").get(0));
      }
    }
    server.verify(2, postRequestedFor(urlEqualTo(path))
        .withRequestBody(equalTo(payload))
        .withHeader("Content-Type", equalTo("application/json"))
        .withHeader("Authorization", equalTo("Bearer tok")));
    server.verify(2, anyRequestedFor(anyUrl()));
    server.verify(0, getRequestedFor(anyUrl()));
    assertNoQuery(path);
  }

  @Test
  @Tag("RES-378")
  void searchWorksWithReadOnlyKeyAsSinglePostAndNeverPaginates() throws Exception {
    String path = "/ideas/42/issues/search";
    String payload = "{\"provider\":\"app-27\",\"query\":\"Export\"}";
    String body = "{\"issues\":[" + EXTERNAL_ISSUE + "," + SECOND_EXTERNAL_ISSUE + "],"
        + "\"providers\":[" + PROVIDER_SUMMARY + "],\"extra\":\"kept\"}";
    server.stubFor(post(urlEqualTo(path))
        .withRequestBody(equalTo(payload))
        .withHeader("Authorization", equalTo("Bearer " + READ_ONLY))
        .willReturn(aResponse().withStatus(200).withBody(body)));
    Map<String, Object> attrs = TestSupport.map("provider", "app-27", "query", "Export");
    Map<String, Object> snapshot = new LinkedHashMap<>(attrs);
    try (GistClient client = client(READ_ONLY, 0, new TestSupport.RecordingPause())) {
      for (boolean async : new boolean[] {false, true}) {
        JsonNode result = async
            ? await(client.ideaIssues().searchAsync(42, attrs))
            : client.ideaIssues().search(42, attrs);
        assertJson(body, result);
        assertTrue(result.isObject());
        assertEquals(2, result.get("issues").size());
        assertEquals("ext-7", result.get("issues").get(0).get("external_id").asText());
        assertEquals("ext-12", result.get("issues").get(1).get("external_id").asText());
        assertJson(PROVIDER_SUMMARY, result.get("providers").get(0));
        assertEquals("kept", result.get("extra").asText());
        assertEquals(snapshot, attrs);
        assertEquals(2, attrs.size());
        assertFalse(attrs.containsKey("confirm"));
        assertFalse(attrs.containsKey("request_id"));
      }
    }
    server.verify(2, postRequestedFor(urlEqualTo(path))
        .withRequestBody(equalTo(payload))
        .withHeader("Content-Type", equalTo("application/json"))
        .withHeader("Authorization", equalTo("Bearer " + READ_ONLY)));
    server.verify(2, anyRequestedFor(anyUrl()));
    server.verify(0, getRequestedFor(anyUrl()));
    assertNoQuery(path);
  }

  @Test
  @Tag("RES-379")
  void createLinksLinearIssueWithOnePostAndReturnsWholeUpdatedListResult() throws Exception {
    String path = "/ideas/42/issues";
    String payload = "{\"identifier\":\"ENG-7\"}";
    String body = "{\"issues\":[" + LINEAR_ISSUE + "],"
        + "\"jira_destination\":{\"revision\":\"jira-r1\",\"required_fields\":[]}}";
    server.stubFor(post(urlEqualTo(path))
        .withRequestBody(equalTo(payload))
        .willReturn(aResponse().withStatus(200).withBody(body)));
    Map<String, Object> attrs = TestSupport.map("identifier", "ENG-7");
    Map<String, Object> snapshot = new LinkedHashMap<>(attrs);
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        JsonNode result = async
            ? await(client.ideaIssues().createAsync(42, attrs))
            : client.ideaIssues().create(42, attrs);
        assertJson(body, result);
        assertEquals(2, result.size());
        assertJson(LINEAR_ISSUE, result.get("issues").get(0));
        assertEquals("jira-r1", result.get("jira_destination").get("revision").asText());
        assertEquals(snapshot, attrs);
        assertEquals(1, attrs.size());
      }
    }
    server.verify(2, postRequestedFor(urlEqualTo(path))
        .withRequestBody(equalTo(payload))
        .withHeader("Content-Type", equalTo("application/json"))
        .withHeader("Authorization", equalTo("Bearer tok")));
    server.verify(2, anyRequestedFor(anyUrl()));
    server.verify(0, getRequestedFor(anyUrl()));
    assertNoQuery(path);
  }

  @Test
  @Tag("RES-380")
  void createLinksAndCreatesAcrossProvidersAndSurfacesStaleAndReusedKeyConflicts()
      throws Exception {
    String linearPayload =
        "{\"title\":\"Export reports\",\"request_id\":\"create-1\",\"confirm\":true,"
            + "\"destination\":\"linear-destination-v1\","
            + "\"projects_developer_app_id\":9}";
    String githubLinkPayload =
        "{\"provider\":\"github\",\"identifier\":\"#8\",\"github_revision\":\"gh-r1\"}";
    String githubCreatePayload =
        "{\"provider\":\"github\",\"title\":\"Export reports\",\"request_id\":\"gh-1\","
            + "\"confirm\":true,\"repository\":\"acme/widgets\","
            + "\"repository_id\":\"33\",\"visibility\":\"private\"}";
    String jiraLinkPayload =
        "{\"provider\":\"jira\",\"identifier\":\"ENG-7\","
            + "\"jira_revision\":\"jira-r1\",\"confirm\":true}";
    String jiraCreatePayload =
        "{\"provider\":\"jira\",\"title\":\"Export reports\",\"request_id\":\"jira-1\","
            + "\"confirm\":true,\"jira_revision\":\"jira-r1\","
            + "\"fields\":{\"priority\":\"3\",\"customfield_1\":2.5}}";
    String externalLinkPayload =
        "{\"provider\":\"app-27\",\"provider_revision\":\"r1\","
            + "\"identifier\":\"stable-id\",\"confirm\":true}";
    String externalCreatePayload =
        "{\"provider\":\"app-27\",\"provider_revision\":\"r1\","
            + "\"title\":\"Export reports\",\"request_id\":\"app-1\",\"confirm\":true}";
    String stalePayload =
        "{\"provider\":\"jira\",\"title\":\"Export reports\",\"request_id\":\"jira-2\","
            + "\"confirm\":true,\"jira_revision\":\"jira-stale\",\"fields\":{}}";
    String reusedPayload =
        "{\"provider\":\"app-27\",\"provider_revision\":\"r1\","
            + "\"title\":\"Different title\",\"request_id\":\"app-1\",\"confirm\":true}";
    for (String payload : new String[] {
        linearPayload, githubLinkPayload, githubCreatePayload, jiraLinkPayload,
        jiraCreatePayload, externalLinkPayload, externalCreatePayload}) {
      server.stubFor(post(urlEqualTo("/ideas/42/issues"))
          .withRequestBody(equalTo(payload))
          .willReturn(aResponse().withStatus(200).withBody(UPDATED_LIST)));
    }
    server.stubFor(post(urlEqualTo("/ideas/42/issues"))
        .withRequestBody(equalTo(stalePayload))
        .willReturn(aResponse().withStatus(409).withBody(CONFLICT)));
    server.stubFor(post(urlEqualTo("/ideas/42/issues"))
        .withRequestBody(equalTo(reusedPayload))
        .willReturn(aResponse().withStatus(409).withBody(CONFLICT)));

    TestSupport.RecordingPause pause = new TestSupport.RecordingPause();
    try (GistClient client = client(TestSupport.TOKEN, 2, pause)) {
      for (boolean async : new boolean[] {false, true}) {
        Map<String, Object> linearAttrs = TestSupport.map(
            "title", "Export reports",
            "request_id", "create-1",
            "confirm", true,
            "destination", "linear-destination-v1",
            "projects_developer_app_id", 9);
        Map<String, Object> linearSnapshot = new LinkedHashMap<>(linearAttrs);
        JsonNode linear = async
            ? await(client.ideaIssues().createAsync(42, linearAttrs))
            : client.ideaIssues().create(42, linearAttrs);
        assertJson(UPDATED_LIST, linear);
        assertJson(GITHUB_DESTINATION, linear.get("github_destination"));
        assertJson(JIRA_DESTINATION, linear.get("jira_destination"));
        assertJson(PROVIDER_SUMMARY, linear.get("providers").get(0));
        assertEquals(linearSnapshot, linearAttrs);
        assertEquals(5, linearAttrs.size());

        Map<String, Object> githubLinkAttrs = TestSupport.map(
            "provider", "github", "identifier", "#8", "github_revision", "gh-r1");
        Map<String, Object> githubLinkSnapshot = new LinkedHashMap<>(githubLinkAttrs);
        JsonNode githubLink = async
            ? await(client.ideaIssues().createAsync(42, githubLinkAttrs))
            : client.ideaIssues().create(42, githubLinkAttrs);
        assertJson(UPDATED_LIST, githubLink);
        assertEquals(githubLinkSnapshot, githubLinkAttrs);
        JsonNode destination = githubLink.get("github_destination");

        Map<String, Object> githubCreateAttrs = TestSupport.map(
            "provider", "github",
            "title", "Export reports",
            "request_id", "gh-1",
            "confirm", true,
            "repository", destination.get("repository").asText(),
            "repository_id", destination.get("repository_id").asText(),
            "visibility", destination.get("visibility").asText());
        Map<String, Object> githubCreateSnapshot = new LinkedHashMap<>(githubCreateAttrs);
        JsonNode github = async
            ? await(client.ideaIssues().createAsync(42, githubCreateAttrs))
            : client.ideaIssues().create(42, githubCreateAttrs);
        assertJson(UPDATED_LIST, github);
        assertEquals(githubCreateSnapshot, githubCreateAttrs);

        Map<String, Object> jiraLinkAttrs = TestSupport.map(
            "provider", "jira",
            "identifier", "ENG-7",
            "jira_revision", "jira-r1",
            "confirm", true);
        Map<String, Object> jiraLinkSnapshot = new LinkedHashMap<>(jiraLinkAttrs);
        JsonNode jiraLink = async
            ? await(client.ideaIssues().createAsync(42, jiraLinkAttrs))
            : client.ideaIssues().create(42, jiraLinkAttrs);
        assertJson(UPDATED_LIST, jiraLink);
        assertEquals(jiraLinkSnapshot, jiraLinkAttrs);

        Map<String, Object> jiraFields = TestSupport.map(
            "priority", "3", "customfield_1", 2.5);
        Map<String, Object> jiraFieldsSnapshot = new LinkedHashMap<>(jiraFields);
        Map<String, Object> jiraCreateAttrs = TestSupport.map(
            "provider", "jira",
            "title", "Export reports",
            "request_id", "jira-1",
            "confirm", true,
            "jira_revision", "jira-r1",
            "fields", jiraFields);
        Map<String, Object> jiraCreateSnapshot = new LinkedHashMap<>(jiraCreateAttrs);
        JsonNode jira = async
            ? await(client.ideaIssues().createAsync(42, jiraCreateAttrs))
            : client.ideaIssues().create(42, jiraCreateAttrs);
        assertJson(UPDATED_LIST, jira);
        assertEquals(jiraCreateSnapshot, jiraCreateAttrs);
        assertEquals(jiraFieldsSnapshot, jiraFields);
        assertTrue(jiraFields.get("priority") instanceof String);
        assertEquals("3", jiraFields.get("priority"));
        assertEquals(2.5, ((Number) jiraFields.get("customfield_1")).doubleValue());

        Map<String, Object> externalLinkAttrs = TestSupport.map(
            "provider", "app-27",
            "provider_revision", "r1",
            "identifier", "stable-id",
            "confirm", true);
        Map<String, Object> externalLinkSnapshot = new LinkedHashMap<>(externalLinkAttrs);
        JsonNode externalLink = async
            ? await(client.ideaIssues().createAsync(42, externalLinkAttrs))
            : client.ideaIssues().create(42, externalLinkAttrs);
        assertJson(UPDATED_LIST, externalLink);
        assertEquals(externalLinkSnapshot, externalLinkAttrs);

        Map<String, Object> externalCreateAttrs = TestSupport.map(
            "provider", "app-27",
            "provider_revision", "r1",
            "title", "Export reports",
            "request_id", "app-1",
            "confirm", true);
        Map<String, Object> externalCreateSnapshot = new LinkedHashMap<>(externalCreateAttrs);
        JsonNode external = async
            ? await(client.ideaIssues().createAsync(42, externalCreateAttrs))
            : client.ideaIssues().create(42, externalCreateAttrs);
        assertJson(UPDATED_LIST, external);
        assertEquals(externalCreateSnapshot, externalCreateAttrs);

        Map<String, Object> staleAttrs = TestSupport.map(
            "provider", "jira",
            "title", "Export reports",
            "request_id", "jira-2",
            "confirm", true,
            "jira_revision", "jira-stale",
            "fields", new LinkedHashMap<>());
        Map<String, Object> staleSnapshot = new LinkedHashMap<>(staleAttrs);
        Throwable staleFailure = callFailure(
            async,
            () -> client.ideaIssues().create(42, staleAttrs),
            () -> client.ideaIssues().createAsync(42, staleAttrs));
        assertIssueConflict(staleFailure);
        assertEquals(staleSnapshot, staleAttrs);
        assertTrue(pause.delays.isEmpty());

        Map<String, Object> reusedAttrs = TestSupport.map(
            "provider", "app-27",
            "provider_revision", "r1",
            "title", "Different title",
            "request_id", "app-1",
            "confirm", true);
        Map<String, Object> reusedSnapshot = new LinkedHashMap<>(reusedAttrs);
        Throwable reusedFailure = callFailure(
            async,
            () -> client.ideaIssues().create(42, reusedAttrs),
            () -> client.ideaIssues().createAsync(42, reusedAttrs));
        assertIssueConflict(reusedFailure);
        assertEquals(reusedSnapshot, reusedAttrs);
        assertTrue(pause.delays.isEmpty());
      }
    }
    for (String payload : new String[] {
        linearPayload, githubLinkPayload, githubCreatePayload, jiraLinkPayload,
        jiraCreatePayload, externalLinkPayload, externalCreatePayload, stalePayload,
        reusedPayload}) {
      server.verify(2, postRequestedFor(urlEqualTo("/ideas/42/issues"))
          .withRequestBody(equalTo(payload))
          .withHeader("Content-Type", equalTo("application/json"))
          .withHeader("Authorization", equalTo("Bearer tok")));
    }
    server.verify(18, anyRequestedFor(anyUrl()));
    server.verify(0, getRequestedFor(anyUrl()));
    assertNoQuery("/ideas/42/issues");
  }

  @Test
  void exposesStableIdeaIssuesResourceWithoutLeakingCredentials() {
    try (GistClient client = GistClient.builder()
        .accessToken("secret-token-value")
        .build()) {
      IdeaIssues ideaIssues = client.ideaIssues();
      assertInstanceOf(IdeaIssues.class, ideaIssues);
      assertSame(ideaIssues, client.ideaIssues());
      assertFalse(client.toString().contains("secret-token-value"));
      assertFalse(ideaIssues.toString().contains("secret-token-value"));
    }
    server.verify(0, anyRequestedFor(anyUrl()));
  }

  @Test
  void rejectsInvalidIdeaIdsBeforeIoForBothModes() throws Exception {
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        for (Object invalid : new Object[] {null, "", " "}) {
          String message = "idea_id is required";
          assertLocalFailure(
              async,
              () -> client.ideaIssues().list(invalid),
              () -> client.ideaIssues().listAsync(invalid),
              message);
          assertLocalFailure(
              async,
              () -> client.ideaIssues().search(
                  invalid, TestSupport.map("provider", "app-27", "query", "Export")),
              () -> client.ideaIssues().searchAsync(
                  invalid, TestSupport.map("provider", "app-27", "query", "Export")),
              message);
          assertLocalFailure(
              async,
              () -> client.ideaIssues().create(
                  invalid, TestSupport.map("identifier", "ENG-7")),
              () -> client.ideaIssues().createAsync(
                  invalid, TestSupport.map("identifier", "ENG-7")),
              message);
        }
        for (String invalid : new String[] {".", ".."}) {
          String message = "idea_id is invalid";
          assertLocalFailure(
              async,
              () -> client.ideaIssues().list(invalid),
              () -> client.ideaIssues().listAsync(invalid),
              message);
          assertLocalFailure(
              async,
              () -> client.ideaIssues().search(
                  invalid, TestSupport.map("provider", "app-27", "query", "Export")),
              () -> client.ideaIssues().searchAsync(
                  invalid, TestSupport.map("provider", "app-27", "query", "Export")),
              message);
          assertLocalFailure(
              async,
              () -> client.ideaIssues().create(
                  invalid, TestSupport.map("identifier", "ENG-7")),
              () -> client.ideaIssues().createAsync(
                  invalid, TestSupport.map("identifier", "ENG-7")),
              message);
        }
      }
    }
    server.verify(0, anyRequestedFor(anyUrl()));
  }

  @Test
  void percentEncodesIdeaIdPathSegmentOnce() throws Exception {
    String listPath = "/ideas/a%2Fb/issues";
    String searchPath = "/ideas/a%2Fb/issues/search";
    server.stubFor(get(urlEqualTo(listPath))
        .willReturn(aResponse().withStatus(200).withBody("{\"issues\":[]}")));
    server.stubFor(post(urlEqualTo(searchPath))
        .withRequestBody(equalTo("{\"provider\":\"app-27\",\"query\":\"Export\"}"))
        .willReturn(aResponse().withStatus(200).withBody("{\"issues\":[]}")));
    server.stubFor(post(urlEqualTo(listPath))
        .withRequestBody(equalTo("{\"identifier\":\"ENG-7\"}"))
        .willReturn(aResponse().withStatus(200).withBody("{\"issues\":[]}")));
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        JsonNode listed = async
            ? await(client.ideaIssues().listAsync("a/b"))
            : client.ideaIssues().list("a/b");
        assertJson("{\"issues\":[]}", listed);
        JsonNode searched = async
            ? await(client.ideaIssues().searchAsync(
                "a/b", TestSupport.map("provider", "app-27", "query", "Export")))
            : client.ideaIssues().search(
                "a/b", TestSupport.map("provider", "app-27", "query", "Export"));
        assertJson("{\"issues\":[]}", searched);
        JsonNode created = async
            ? await(client.ideaIssues().createAsync(
                "a/b", TestSupport.map("identifier", "ENG-7")))
            : client.ideaIssues().create(
                "a/b", TestSupport.map("identifier", "ENG-7"));
        assertJson("{\"issues\":[]}", created);
      }
    }
    assertGetRequests(listPath, TestSupport.TOKEN, 2);
    server.verify(2, postRequestedFor(urlEqualTo(searchPath))
        .withRequestBody(equalTo("{\"provider\":\"app-27\",\"query\":\"Export\"}"))
        .withHeader("Content-Type", equalTo("application/json")));
    server.verify(2, postRequestedFor(urlEqualTo(listPath))
        .withRequestBody(equalTo("{\"identifier\":\"ENG-7\"}"))
        .withHeader("Content-Type", equalTo("application/json")));
    server.verify(6, anyRequestedFor(anyUrl()));
    assertNoQuery(listPath);
    assertNoQuery(searchPath);
  }

  @Test
  void mapsScopeReadOnlyHiddenWorkspaceValidationProviderErrorsAndIssuesMarker()
      throws Exception {
    String forbidden =
        "{\"errors\":[{\"code\":\"action_forbidden\","
            + "\"message\":\"Feedback access denied\"}]}";
    String readOnlyError =
        "{\"errors\":[{\"code\":\"action_forbidden\","
            + "\"message\":\"This API key is read only\"}]}";
    String notFound =
        "{\"errors\":[{\"code\":\"not_found\",\"field\":null,\"value\":null,"
            + "\"message\":\"Couldn't find IdeaIssue\"}]}";
    String unavailable =
        "{\"errors\":[{\"code\":\"service_unavailable\","
            + "\"message\":\"The issue provider is temporarily unavailable\"}]}";
    String authError =
        "{\"errors\":[{\"code\":\"authentication_failed\","
            + "\"message\":\"Access token is missing in the request\"}]}";
    String confirmFalsePayload =
        "{\"provider\":\"jira\",\"identifier\":\"ENG-7\","
            + "\"jira_revision\":\"jira-r1\",\"confirm\":false}";
    String nestedPayload =
        "{\"provider\":\"jira\",\"title\":\"Export\",\"request_id\":\"jira-1\","
            + "\"confirm\":true,\"jira_revision\":\"jira-r1\","
            + "\"fields\":{\"team\":[1]}}";
    String preserved = "{\"issues\":[],\"errors\":[\"partial note\"],\"extra\":\"kept\"}";
    server.stubFor(post(urlEqualTo("/ideas/42/issues"))
        .withRequestBody(equalTo("{\"identifier\":\"ENG-7\"}"))
        .willReturn(aResponse().withStatus(403).withBody(readOnlyError)));
    server.stubFor(post(urlEqualTo("/ideas/43/issues"))
        .withRequestBody(equalTo("{\"identifier\":\"ENG-7\"}"))
        .willReturn(aResponse().withStatus(403).withBody(forbidden)));
    server.stubFor(post(urlEqualTo("/ideas/44/issues/search"))
        .withRequestBody(equalTo("{\"provider\":\"app-27\",\"query\":\"Export\"}"))
        .willReturn(aResponse().withStatus(403).withBody(forbidden)));
    server.stubFor(get(urlEqualTo("/ideas/45/issues"))
        .willReturn(aResponse().withStatus(404).withBody(notFound)));
    server.stubFor(post(urlEqualTo("/ideas/46/issues/search"))
        .withRequestBody(equalTo("{\"provider\":\"linear\",\"query\":\"Export\"}"))
        .willReturn(aResponse().withStatus(422).withBody(INVALID_RECORD)));
    server.stubFor(post(urlEqualTo("/ideas/47/issues"))
        .withRequestBody(equalTo(confirmFalsePayload))
        .willReturn(aResponse().withStatus(422).withBody(INVALID_RECORD)));
    server.stubFor(post(urlEqualTo("/ideas/48/issues"))
        .withRequestBody(equalTo(nestedPayload))
        .willReturn(aResponse().withStatus(422).withBody(INVALID_RECORD)));
    server.stubFor(get(urlEqualTo("/ideas/49/issues"))
        .willReturn(aResponse().withStatus(401).withBody(authError)));
    server.stubFor(post(urlEqualTo("/ideas/50/issues"))
        .withRequestBody(equalTo("{\"identifier\":\"ENG-7\"}"))
        .willReturn(aResponse().withStatus(503).withBody(unavailable)));
    server.stubFor(get(urlEqualTo("/ideas/51/issues"))
        .willReturn(aResponse().withStatus(200).withBody(
            "{\"errors\":[\"Something went wrong. Please try again later.\"]}")));
    server.stubFor(get(urlEqualTo("/ideas/52/issues"))
        .willReturn(aResponse().withStatus(200).withBody(preserved)));
    server.stubFor(get(urlEqualTo("/ideas/53/issues"))
        .willReturn(aResponse().withStatus(200).withBody("{\"issues\":[]}")));

    Map<String, Object> identifier = TestSupport.map("identifier", "ENG-7");
    Map<String, Object> searchExport = TestSupport.map("provider", "app-27", "query", "Export");
    Map<String, Object> searchLinear = TestSupport.map("provider", "linear", "query", "Export");
    Map<String, Object> confirmFalseAttrs = TestSupport.map(
        "provider", "jira",
        "identifier", "ENG-7",
        "jira_revision", "jira-r1",
        "confirm", false);
    Map<String, Object> confirmFalseSnapshot = new LinkedHashMap<>(confirmFalseAttrs);
    Map<String, Object> nestedFields = TestSupport.map("team", List.of(1));
    Map<String, Object> nestedAttrs = TestSupport.map(
        "provider", "jira",
        "title", "Export",
        "request_id", "jira-1",
        "confirm", true,
        "jira_revision", "jira-r1",
        "fields", nestedFields);
    Map<String, Object> nestedSnapshot = new LinkedHashMap<>(nestedAttrs);
    try (GistClient client = client();
        GistClient readOnly = client(READ_ONLY, 0, new TestSupport.RecordingPause())) {
      for (boolean async : new boolean[] {false, true}) {
        Throwable readOnlyFailure = callFailure(
            async,
            () -> readOnly.ideaIssues().create(42, identifier),
            () -> readOnly.ideaIssues().createAsync(42, identifier));
        assertApiError(
            readOnlyFailure, PermissionError.class, 403, "action_forbidden",
            "This API key is read only", readOnlyError);

        Throwable createScopeFailure = callFailure(
            async,
            () -> client.ideaIssues().create(43, identifier),
            () -> client.ideaIssues().createAsync(43, identifier));
        assertApiError(
            createScopeFailure, PermissionError.class, 403, "action_forbidden",
            "Feedback access denied", forbidden);

        Throwable searchScopeFailure = callFailure(
            async,
            () -> client.ideaIssues().search(44, searchExport),
            () -> client.ideaIssues().searchAsync(44, searchExport));
        assertApiError(
            searchScopeFailure, PermissionError.class, 403, "action_forbidden",
            "Feedback access denied", forbidden);

        Throwable hiddenFailure = callFailure(
            async,
            () -> client.ideaIssues().list(45),
            () -> client.ideaIssues().listAsync(45));
        assertApiError(
            hiddenFailure, NotFoundError.class, 404, "not_found",
            "Couldn't find IdeaIssue", notFound);
        NotFoundError hiddenError = (NotFoundError) hiddenFailure;
        assertTrue(hiddenError.getErrors().get(0).get("field").isNull());
        assertTrue(hiddenError.getErrors().get(0).get("value").isNull());

        Throwable invalidSearchFailure = callFailure(
            async,
            () -> client.ideaIssues().search(46, searchLinear),
            () -> client.ideaIssues().searchAsync(46, searchLinear));
        assertApiError(
            invalidSearchFailure, UnprocessableEntityError.class, 422, "invalid_record",
            "Invalid Feedback parameters", INVALID_RECORD);

        Throwable confirmFailure = callFailure(
            async,
            () -> client.ideaIssues().create(47, confirmFalseAttrs),
            () -> client.ideaIssues().createAsync(47, confirmFalseAttrs));
        assertApiError(
            confirmFailure, UnprocessableEntityError.class, 422, "invalid_record",
            "Invalid Feedback parameters", INVALID_RECORD);
        assertEquals(confirmFalseSnapshot, confirmFalseAttrs);
        assertEquals(Boolean.FALSE, confirmFalseAttrs.get("confirm"));
        assertEquals(4, confirmFalseAttrs.size());

        Throwable nestedFailure = callFailure(
            async,
            () -> client.ideaIssues().create(48, nestedAttrs),
            () -> client.ideaIssues().createAsync(48, nestedAttrs));
        assertApiError(
            nestedFailure, UnprocessableEntityError.class, 422, "invalid_record",
            "Invalid Feedback parameters", INVALID_RECORD);
        assertEquals(nestedSnapshot, nestedAttrs);
        assertEquals(Map.of("team", List.of(1)), nestedFields);

        Throwable authFailure = callFailure(
            async,
            () -> client.ideaIssues().list(49),
            () -> client.ideaIssues().listAsync(49));
        assertApiError(
            authFailure, AuthenticationError.class, 401, "authentication_failed",
            "Access token is missing in the request", authError);

        Throwable providerFailure = callFailure(
            async,
            () -> client.ideaIssues().create(50, identifier),
            () -> client.ideaIssues().createAsync(50, identifier));
        assertApiError(
            providerFailure, ServerError.class, 503, "service_unavailable",
            "The issue provider is temporarily unavailable", unavailable);

        Throwable error200Failure = callFailure(
            async,
            () -> client.ideaIssues().list(51),
            () -> client.ideaIssues().listAsync(51));
        assertApiError(
            error200Failure, UnprocessableEntityError.class, 200, null,
            "Something went wrong. Please try again later.",
            "{\"errors\":[\"Something went wrong. Please try again later.\"]}");

        JsonNode kept = async
            ? await(client.ideaIssues().listAsync(52))
            : client.ideaIssues().list(52);
        assertJson(preserved, kept);

        JsonNode readOnlyListed = async
            ? await(readOnly.ideaIssues().listAsync(53))
            : readOnly.ideaIssues().list(53);
        assertJson("{\"issues\":[]}", readOnlyListed);
      }
    }
    server.verify(2, postRequestedFor(urlEqualTo("/ideas/42/issues"))
        .withRequestBody(equalTo("{\"identifier\":\"ENG-7\"}"))
        .withHeader("Authorization", equalTo("Bearer " + READ_ONLY)));
    server.verify(2, postRequestedFor(urlEqualTo("/ideas/43/issues"))
        .withRequestBody(equalTo("{\"identifier\":\"ENG-7\"}")));
    server.verify(2, postRequestedFor(urlEqualTo("/ideas/44/issues/search"))
        .withRequestBody(equalTo("{\"provider\":\"app-27\",\"query\":\"Export\"}")));
    server.verify(2, getRequestedFor(urlEqualTo("/ideas/45/issues")));
    server.verify(2, postRequestedFor(urlEqualTo("/ideas/46/issues/search"))
        .withRequestBody(equalTo("{\"provider\":\"linear\",\"query\":\"Export\"}")));
    server.verify(2, postRequestedFor(urlEqualTo("/ideas/47/issues"))
        .withRequestBody(equalTo(confirmFalsePayload)));
    server.verify(2, postRequestedFor(urlEqualTo("/ideas/48/issues"))
        .withRequestBody(equalTo(nestedPayload)));
    server.verify(2, getRequestedFor(urlEqualTo("/ideas/49/issues")));
    server.verify(2, postRequestedFor(urlEqualTo("/ideas/50/issues"))
        .withRequestBody(equalTo("{\"identifier\":\"ENG-7\"}")));
    server.verify(2, getRequestedFor(urlEqualTo("/ideas/51/issues")));
    server.verify(2, getRequestedFor(urlEqualTo("/ideas/52/issues")));
    server.verify(2, getRequestedFor(urlEqualTo("/ideas/53/issues"))
        .withHeader("Authorization", equalTo("Bearer " + READ_ONLY)));
    server.verify(24, anyRequestedFor(anyUrl()));
  }

  @Test
  void retriesGetListAnd429WritesWithoutReplayingSearchOrLostResponses() throws Exception {
    String unavailable = "{\"status\":\"error\",\"errors\":\"Unavailable\"}";
    String listPath = "/ideas/42/issues";
    String searchPath = "/ideas/42/issues/search";
    String searchLostPayload = "{\"provider\":\"app-27\",\"query\":\"lost\"}";
    String createFailedPayload = "{\"identifier\":\"ENG-7\"}";
    String createRetryPayload = "{\"identifier\":\"ENG-9\"}";
    for (boolean async : new boolean[] {false, true}) {
      server.resetAll();
      String listScenario = "idea-issues-list-503-" + async;
      server.stubFor(get(urlEqualTo(listPath))
          .inScenario(listScenario)
          .whenScenarioStateIs(STARTED)
          .willSetStateTo("done")
          .willReturn(aResponse().withStatus(503).withBody(unavailable)));
      server.stubFor(get(urlEqualTo(listPath))
          .inScenario(listScenario)
          .whenScenarioStateIs("done")
          .willReturn(aResponse().withStatus(200).withBody("{\"issues\":[]}")));
      server.stubFor(post(urlEqualTo(searchPath))
          .withRequestBody(equalTo(searchLostPayload))
          .willReturn(aResponse().withStatus(503).withBody(unavailable)));
      server.stubFor(post(urlEqualTo(listPath))
          .withRequestBody(equalTo(createFailedPayload))
          .willReturn(aResponse().withStatus(503).withBody(unavailable)));
      String retryScenario = "idea-issues-429-" + async;
      server.stubFor(post(urlEqualTo(listPath))
          .withRequestBody(equalTo(createRetryPayload))
          .inScenario(retryScenario)
          .whenScenarioStateIs(STARTED)
          .willSetStateTo("done")
          .willReturn(aResponse().withStatus(429).withBody(
              "{\"message\":\"Too many requests\"}")));
      server.stubFor(post(urlEqualTo(listPath))
          .withRequestBody(equalTo(createRetryPayload))
          .inScenario(retryScenario)
          .whenScenarioStateIs("done")
          .willReturn(aResponse().withStatus(200).withBody(
              "{\"issues\":[" + LINEAR_ISSUE + "]}")));
      TestSupport.RecordingPause pause = new TestSupport.RecordingPause();
      try (GistClient client = client(TestSupport.TOKEN, 2, pause)) {
        JsonNode listed = async
            ? await(client.ideaIssues().listAsync(42))
            : client.ideaIssues().list(42);
        assertJson("{\"issues\":[]}", listed);
        assertEquals(1, pause.delays.size());
        assertEquals(Duration.ofMillis(500), pause.delays.get(0));
        pause.clear();

        Map<String, Object> searchAttrs = TestSupport.map(
            "provider", "app-27", "query", "lost");
        Throwable searchFailure = callFailure(
            async,
            () -> client.ideaIssues().search(42, searchAttrs),
            () -> client.ideaIssues().searchAsync(42, searchAttrs));
        ServerError searchError = assertInstanceOf(ServerError.class, searchFailure);
        assertEquals(Integer.valueOf(503), searchError.getStatus());
        assertEquals("Unavailable", searchError.getMessage());
        assertTrue(pause.delays.isEmpty());

        Map<String, Object> failedAttrs = TestSupport.map("identifier", "ENG-7");
        Throwable createFailure = callFailure(
            async,
            () -> client.ideaIssues().create(42, failedAttrs),
            () -> client.ideaIssues().createAsync(42, failedAttrs));
        ServerError createError = assertInstanceOf(ServerError.class, createFailure);
        assertEquals(Integer.valueOf(503), createError.getStatus());
        assertEquals("Unavailable", createError.getMessage());
        assertTrue(pause.delays.isEmpty());

        Map<String, Object> retryAttrs = TestSupport.map("identifier", "ENG-9");
        JsonNode retried = async
            ? await(client.ideaIssues().createAsync(42, retryAttrs))
            : client.ideaIssues().create(42, retryAttrs);
        assertJson("{\"issues\":[" + LINEAR_ISSUE + "]}", retried);
        assertEquals(1, pause.delays.size());
        assertEquals(Duration.ofSeconds(1), pause.delays.get(0));
      }
      server.verify(2, getRequestedFor(urlEqualTo(listPath)));
      server.verify(1, postRequestedFor(urlEqualTo(searchPath))
          .withRequestBody(equalTo(searchLostPayload)));
      server.verify(1, postRequestedFor(urlEqualTo(listPath))
          .withRequestBody(equalTo(createFailedPayload)));
      server.verify(2, postRequestedFor(urlEqualTo(listPath))
          .withRequestBody(equalTo(createRetryPayload)));

      for (String method : new String[] {"search", "create"}) {
        TestSupport.RecordingPause lostPause = new TestSupport.RecordingPause();
        try (LocalHttpFixture fixture = LocalHttpFixture.closeWithoutResponse()) {
          try (GistClient lostClient =
              TestSupport.clientBuilder(fixture.baseUrl(), 2, lostPause).build()) {
            Throwable failure;
            String expectedPrefix;
            if ("search".equals(method)) {
              Map<String, Object> attrs = TestSupport.map(
                  "provider", "app-27", "query", "lost-timeout");
              failure = callFailure(
                  async,
                  () -> lostClient.ideaIssues().search(42, attrs),
                  () -> lostClient.ideaIssues().searchAsync(42, attrs));
              expectedPrefix = "POST /ideas/42/issues/search ";
            } else {
              Map<String, Object> attrs = TestSupport.map("identifier", "ENG-8");
              failure = callFailure(
                  async,
                  () -> lostClient.ideaIssues().create(42, attrs),
                  () -> lostClient.ideaIssues().createAsync(42, attrs));
              expectedPrefix = "POST /ideas/42/issues ";
            }
            ConnectionError error = assertInstanceOf(ConnectionError.class, failure);
            assertNotNull(error.getCause());
            assertEquals(1, fixture.connectionCount(),
                method + " replayed after a lost response");
            assertEquals(1, fixture.requests().size(), method + " request count");
            assertTrue(fixture.requests().get(0).startsWith(expectedPrefix));
            assertTrue(lostPause.delays.isEmpty());
          }
        }
      }
    }
  }
}
