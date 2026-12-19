package com.getgist.api;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.any;
import static com.github.tomakehurst.wiremock.client.WireMock.anyUrl;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.client.ResponseDefinitionBuilder;
import com.github.tomakehurst.wiremock.core.WireMockConfiguration;
import com.github.tomakehurst.wiremock.extension.ResponseDefinitionTransformerV2;
import com.github.tomakehurst.wiremock.http.Request;
import com.github.tomakehurst.wiremock.http.ResponseDefinition;
import com.github.tomakehurst.wiremock.stubbing.ServeEvent;
import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

/** Offline full-lifecycle smoke rehearsal through a routed loopback HTTP fixture. */
class SmokeRunnerOfflineTest {
  private static final String FAKE_TOKEN = "test-token-not-live";
  private static final Pattern EMAIL =
      Pattern.compile("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}");
  private static final Pattern SAFE_FAILURE =
      Pattern.compile(
          "failed: [a-z0-9_. -]+: (?:bad request|authentication failed|permission denied"
              + "|not found|unprocessable entity|rate limited|server error|api error"
              + "|connection failed|invalid argument|unexpected response|prerequisite failed"
              + "|operation failed|sdk error)(?: \\(HTTP [0-9]{3}\\))?");
  private static final String SECRET_MARKER = "RAW-SECRET-STEP-PAYLOAD";

  @Test
  void fullRoutedSmokeRunSucceedsWithRunScopedEmailsAndDeletionTargets() throws Exception {
    RoutedApi api = new RoutedApi();
    try (RoutedServer fixture = new RoutedServer(api)) {
      Result result = runCli(fixture.baseUrl());
      assertTrue(
          result.code == 0,
          "smoke should succeed\nstdout:\n" + result.out + "\nstderr:\n" + result.err);
      assertEquals("", result.err);
      assertCounts(result.out, 120, 0, 1);
      assertTrue(result.out.contains(
          "skip: collections.update: the API returns 500 until convertfox-external-api#97 is fixed"));
      for (String line : result.out.split("\n")) {
        assertFalse(line.startsWith("failed: "), "unexpected failure: " + line);
        if (line.startsWith("skip: ")) {
          assertTrue(line.startsWith("skip: collections.update: "), "unexpected skip: " + line);
        }
      }
      assertNoLeak(result.out + result.err);

      List<RequestRecord> requests = api.requests();
      RequestRecord first = requests.get(0);
      assertEquals("GET", first.method);
      assertEquals("/token/info", first.path);
      assertEquals("Bearer " + FAKE_TOKEN, first.authorization);
      assertEquals(2, countRequests(requests, "GET", "/token/info"));
      assertTrue(
          requests.stream().allMatch(request -> request.url.startsWith("/")
              && !request.url.contains("://")),
          "all smoke requests must stay on the loopback base URL");

      List<RequestRecord> contactCreates = matching(requests, "POST", "/contacts");
      assertEquals(2, contactCreates.size());
      JsonNode firstContact = JSON.readTree(contactCreates.get(0).body);
      JsonNode secondContact = JSON.readTree(contactCreates.get(1).body);
      String contactEmail = firstContact.path("email").asText();
      Matcher emailMatch =
          Pattern.compile("^t3test-java-(.+)@example\\.com$").matcher(contactEmail);
      assertTrue(emailMatch.matches(), "unexpected contact email: " + contactEmail);
      String runId = emailMatch.group(1);
      assertEquals("t3test-java-" + runId + "-contact", firstContact.path("name").asText());
      assertEquals(contactEmail, secondContact.path("email").asText());
      assertEquals(
          "t3test-java-" + runId + "-contact-updated", secondContact.path("name").asText());

      String customerId = "t3test-java-" + runId + "-customer";
      String customerEmail = customerId + "@mailinator.com";
      List<RequestRecord> customerCreates =
          matching(requests, "POST", "/ecommerce/stores/" + api.storeId + "/customers");
      assertEquals(1, customerCreates.size());
      JsonNode customer = JSON.readTree(customerCreates.get(0).body);
      assertEquals(customerId, customer.path("customer_id").asText());
      assertEquals(customerEmail, customer.path("email_address").asText());

      Set<String> seenEmails = new HashSet<>();
      for (RequestRecord request : requests) {
        String text = request.method + " "
            + URLDecoder.decode(request.url, StandardCharsets.UTF_8) + " " + request.body;
        Matcher matcher = EMAIL.matcher(text);
        while (matcher.find()) {
          String email = matcher.group();
          seenEmails.add(email);
          if (customerEmail.equals(email)) {
            assertEquals("POST", request.method);
            assertEquals("/ecommerce/stores/" + api.storeId + "/customers", request.path);
          } else if ("support@example.com".equals(email)) {
            assertEquals("/teammates", request.path);
          } else {
            assertEquals(contactEmail, email, "unexpected email in " + request.url);
          }
        }
      }
      assertEquals(Set.of(contactEmail, customerEmail, "support@example.com"), seenEmails);

      Set<String> expectedDeletes = new HashSet<>();
      expectedDeletes.add("/contacts/" + api.contactId);
      expectedDeletes.add("/contacts/" + api.contactId + "/companies/" + api.companyId);
      expectedDeletes.add("/contacts/" + api.contactId + "/notes/" + api.contactNoteId);
      expectedDeletes.add("/companies/" + api.companyId + "/notes/" + api.companyNoteId);
      expectedDeletes.add("/pipelines/" + api.pipelineId + "/stages/" + api.stageId);
      expectedDeletes.add("/pipelines/" + api.pipelineId);
      expectedDeletes.add("/deals/" + api.dealId);
      expectedDeletes.add("/collections/" + api.collectionId);
      expectedDeletes.add("/articles/" + api.articleId);
      expectedDeletes.add(
          "/news_centers/" + api.newsCenterId + "/news_items/" + api.newsItemId);
      expectedDeletes.add("/tags/" + api.tagId);
      expectedDeletes.add("/conversations/" + api.conversationId + "/tags");
      expectedDeletes.add(
          "/ecommerce/stores/" + api.storeId + "/customers/" + customerId + "/cart");
      Set<String> actualDeletes = new HashSet<>();
      for (RequestRecord request : requests) {
        if ("DELETE".equals(request.method)) {
          assertTrue(
              actualDeletes.add(request.path),
              "duplicate delete target: " + request.path);
        }
      }
      assertEquals(expectedDeletes, actualDeletes);

      List<String> names = new ArrayList<>();
      for (RequestRecord request : contactCreates) {
        names.add(JSON.readTree(request.body).path("name").asText());
      }
      assertTrue(names.get(0).startsWith("t3test-java-" + runId + "-"));
      assertTrue(names.get(1).startsWith("t3test-java-" + runId + "-"));
    }
  }

  @Test
  void emptyTeammatesSkipDependentStepsWithoutFailures() throws Exception {
    RoutedApi api = new RoutedApi();
    api.emptyTeammates = true;
    try (RoutedServer fixture = new RoutedServer(api)) {
      Result result = runCli(fixture.baseUrl());
      assertTrue(result.code == 0, result.out + result.err);
      assertEquals("", result.err);
      assertTrue(result.out.contains("failed=0 "), result.out);
      assertNoLeak(result.out + result.err);
      for (String line : result.out.split("\n")) {
        assertFalse(line.startsWith("failed: "), "unexpected failure: " + line);
      }
      for (String expected :
          List.of(
              "skip: teammates.find: the list is empty",
              "skip: conversations.reply: no teammate is available",
              "skip: conversations.note: no teammate is available",
              "skip: conversations.assign: no teammate is available",
              "skip: conversations.unassign: no teammate is available",
              "skip: conversations.update close: no teammate is available",
              "skip: contact_notes.create: no teammate is available",
              "skip: contact_notes.find: note was not created",
              "skip: articles.create: no teammate is available",
              "skip: news_items.create: no teammate is available",
              "skip: teammates.find_by: no teammate email",
              "skip: collections.update: the API returns 500 until convertfox-external-api#97 is fixed")) {
        assertTrue(result.out.contains(expected), "missing skip: " + expected + "\n" + result.out);
      }
      assertFalse(hasRequest(api.requests(), "GET", "/teammates/" + api.teammateId));
      assertFalse(api.requests().stream().anyMatch(r -> r.url.startsWith("/teammates?email=")));
    }
  }

  @Test
  void failedTeammateFindIsFailureNotSkipAndRedacts() throws Exception {
    RoutedApi api = new RoutedApi();
    api.failTeammateFind = true;
    try (RoutedServer fixture = new RoutedServer(api)) {
      Result result = runCli(fixture.baseUrl());
      assertEquals(1, result.code, result.out + result.err);
      assertEquals("", result.err);
      assertTrue(result.out.contains("failed: teammates.find: server error (HTTP 500)"), result.out);
      assertFalse(result.out.contains("skip: teammates.find"), result.out);
      assertSafeFailureLines(result.out);
      assertNoLeak(result.out + result.err);
    }
  }

  @Test
  void failedTeammatesListReportsSafeReasonAndNeverRawPayloads() throws Exception {
    RoutedApi api = new RoutedApi();
    api.failTeammatesList = true;
    try (RoutedServer fixture = new RoutedServer(api)) {
      Result result = runCli(fixture.baseUrl());
      assertEquals(1, result.code, result.out + result.err);
      assertEquals("", result.err);
      assertTrue(result.out.contains("failed: teammates.list: server error (HTTP 500)"), result.out);
      assertTrue(result.out.contains("failed: teammates.find: prerequisite failed"), result.out);
      assertFalse(result.out.contains("skip: conversations.reply"), result.out);
      assertSafeFailureLines(result.out);
      assertNoLeak(result.out + result.err);
    }
  }

  @Test
  void safeFailureReasonsUseFixedCategoriesAndNumericStatusOnly() {
    String secret = SECRET_MARKER;
    String body =
        "{\"message\":\"" + secret + "\",\"errors\":[{\"code\":\"secret\",\"message\":\""
            + secret + "\"}]}";
    assertEquals("bad request (HTTP 400)", SmokeRunner.safeFailureReason(
        ApiError.fromResponse(400, Map.of(), body)));
    assertEquals("authentication failed (HTTP 401)", SmokeRunner.safeFailureReason(
        ApiError.fromResponse(401, Map.of(), body)));
    assertEquals("permission denied (HTTP 403)", SmokeRunner.safeFailureReason(
        ApiError.fromResponse(403, Map.of(), body)));
    assertEquals("not found (HTTP 404)", SmokeRunner.safeFailureReason(
        ApiError.fromResponse(404, Map.of(), body)));
    assertEquals("unprocessable entity (HTTP 422)", SmokeRunner.safeFailureReason(
        ApiError.fromResponse(422, Map.of(), body)));
    assertEquals("rate limited (HTTP 429)", SmokeRunner.safeFailureReason(
        ApiError.fromResponse(429, Map.of(), body)));
    assertEquals("server error (HTTP 500)", SmokeRunner.safeFailureReason(
        ApiError.fromResponse(500, Map.of(), body)));
    assertEquals("api error (HTTP 302)", SmokeRunner.safeFailureReason(
        ApiError.fromResponse(302, Map.of(), body)));
    assertEquals("api error", SmokeRunner.safeFailureReason(new ApiError(secret)));
    assertEquals("connection failed", SmokeRunner.safeFailureReason(
        new ConnectionError(secret, new RuntimeException(secret))));
    assertEquals("invalid argument", SmokeRunner.safeFailureReason(
        new IllegalArgumentException(secret)));
    assertEquals("sdk error", SmokeRunner.safeFailureReason(new Error(secret)));
    assertEquals("operation failed", SmokeRunner.safeFailureReason(
        new RuntimeException(secret)));
    assertEquals("operation failed", SmokeRunner.safeFailureReason(null));
    for (Throwable error :
        List.of(
            ApiError.fromResponse(500, Map.of(), body),
            new ConnectionError(secret, new RuntimeException(secret)),
            new IllegalArgumentException(secret),
            new Error(secret),
            new RuntimeException(secret))) {
      assertFalse(SmokeRunner.safeFailureReason(error).contains(secret));
    }
  }

  private static void assertCounts(String out, int passed, int failed, int skipped) {
    Matcher matcher = Pattern.compile(
        "(?m)^counts: passed=([0-9]+) failed=([0-9]+) skipped=([0-9]+)$").matcher(out);
    assertTrue(matcher.find(), "missing counts in:\n" + out);
    assertEquals(passed, Integer.parseInt(matcher.group(1)), out);
    assertEquals(failed, Integer.parseInt(matcher.group(2)), out);
    assertEquals(skipped, Integer.parseInt(matcher.group(3)), out);
  }

  private static void assertSafeFailureLines(String out) {
    for (String line : out.split("\n")) {
      if (line.startsWith("failed: ")) {
        assertTrue(SAFE_FAILURE.matcher(line).matches(), "unsafe failure line: " + line);
      }
    }
  }

  private static void assertNoLeak(String output) {
    for (String forbidden :
        List.of(
            FAKE_TOKEN,
            SECRET_MARKER,
            "RAW-ECOMMERCE-VALIDATION",
            "secret-payload",
            "Authorization",
            "Bearer",
            "ServerError",
            "@example.com",
            "@mailinator.com")) {
      assertFalse(output.contains(forbidden), "output leaked " + forbidden + ":\n" + output);
    }
  }

  private static boolean hasRequest(
      List<RequestRecord> requests, String method, String path) {
    return requests.stream().anyMatch(r -> r.method.equals(method) && r.path.equals(path));
  }

  private static int countRequests(List<RequestRecord> requests, String method, String path) {
    return (int) requests.stream()
        .filter(r -> r.method.equals(method) && r.path.equals(path))
        .count();
  }

  private static List<RequestRecord> matching(
      List<RequestRecord> requests, String method, String path) {
    List<RequestRecord> result = new ArrayList<>();
    for (RequestRecord request : requests) {
      if (request.method.equals(method) && request.path.equals(path)) {
        result.add(request);
      }
    }
    return result;
  }

  private static Result runCli(String fixtureBaseUrl) throws Exception {
    SmokeRunner.ClientFactory factory = (token, baseUrl) -> GistClient.builder()
        .accessToken(token)
        .baseUrl(fixtureBaseUrl)
        .openTimeout(Duration.ofSeconds(2))
        .readTimeout(Duration.ofSeconds(2))
        .maxRetries(0)
        .build();
    Map<String, String> env = new LinkedHashMap<>();
    env.put("GIST_API_KEY", FAKE_TOKEN);
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    ByteArrayOutputStream err = new ByteArrayOutputStream();
    int code;
    try (PrintStream outStream = new PrintStream(out, true, StandardCharsets.UTF_8.name());
        PrintStream errStream = new PrintStream(err, true, StandardCharsets.UTF_8.name())) {
      code = SmokeRunner.runCli(env, new String[0], outStream, errStream, factory);
    }
    return new Result(
        code,
        new String(out.toByteArray(), StandardCharsets.UTF_8),
        new String(err.toByteArray(), StandardCharsets.UTF_8));
  }

  private static final class Result {
    final int code;
    final String out;
    final String err;

    Result(int code, String out, String err) {
      this.code = code;
      this.out = out;
      this.err = err;
    }
  }

  private static final class RoutedServer implements AutoCloseable {
    private final WireMockServer server;

    RoutedServer(RoutedApi api) {
      server = new WireMockServer(
          WireMockConfiguration.options()
              .dynamicPort()
              .bindAddress("127.0.0.1")
              .extensions(api));
      server.start();
      server.stubFor(any(anyUrl())
          .willReturn(aResponse()
              .withStatus(200)
              .withHeader("Content-Type", "application/json")
              .withBody("{}")
              .withTransformers(api.getName())));
    }

    String baseUrl() {
      return server.baseUrl();
    }

    @Override
    public void close() {
      server.stop();
    }
  }

  private static final ObjectMapper JSON = new ObjectMapper();

  private static final class RequestRecord {
    final String method;
    final String url;
    final String path;
    final String authorization;
    final String body;

    RequestRecord(
        String method, String url, String path, String authorization, String body) {
      this.method = method;
      this.url = url;
      this.path = path;
      this.authorization = authorization;
      this.body = body;
    }
  }

  private static final class Response {
    final int status;
    final String body;

    Response(int status, String body) {
      this.status = status;
      this.body = body;
    }

    static Response ok(String body) {
      return new Response(200, body);
    }

    static Response created(String body) {
      return new Response(201, body);
    }

    static Response error(int status, String body) {
      return new Response(status, body);
    }
  }

  private static final class RoutedApi implements ResponseDefinitionTransformerV2 {
    private static final AtomicLong NEXT_ID = new AtomicLong(10000);
    private static final String TEAMMATE_SECRET_BODY =
        "{\"errors\":[{\"code\":\"internal\",\"message\":\""
            + SECRET_MARKER
            + "\"}],\"secret\":\""
            + SECRET_MARKER
            + "\"}";

    final long base = NEXT_ID.getAndAdd(1000);
    final long contactId = base + 1;
    final long contactPageFirstId = base + 2;
    final long contactPageSecondId = base + 3;
    final long teammateId = base + 4;
    final long teamId = base + 5;
    final long segmentId = base + 6;
    final long formId = base + 7;
    final long campaignId = base + 8;
    final long subscriptionTypeId = base + 9;
    final long eventId = base + 10;
    final long conversationId = base + 11;
    final long conversationSearchFirstId = base + 12;
    final long conversationSearchSecondId = base + 13;
    final long messageId = base + 14;
    final long conversationTagId = base + 15;
    final long tagId = base + 16;
    final long companyId = base + 17;
    final long contactNoteId = base + 18;
    final long companyNoteId = base + 19;
    final long pipelineId = base + 20;
    final long stageId = base + 21;
    final long dealId = base + 22;
    final long collectionId = base + 23;
    final long articleId = base + 24;
    final long newsCenterId = base + 25;
    final long newsItemId = base + 26;
    final String storeId = "store-" + base;

    final List<RequestRecord> requests =
        Collections.synchronizedList(new ArrayList<>());

    boolean emptyTeammates;
    boolean failTeammatesList;
    boolean failTeammateFind;

    private final ObjectNode contactState = JSON.createObjectNode();
    private final ObjectNode companyState = JSON.createObjectNode();
    private final ObjectNode dealState = JSON.createObjectNode();
    private boolean contactDeleted;
    private String customerId;
    private final ObjectNode customerState = JSON.createObjectNode();
    private String categoryId;
    private String productId;
    private String variantId;
    private String orderId;

    RoutedApi() {
      contactState.put("id", contactId);
      contactState.put("name", "not-created");
      contactState.put("email", "");
      companyState.put("id", companyId);
      dealState.put("id", dealId);
    }

    List<RequestRecord> requests() {
      synchronized (requests) {
        return new ArrayList<>(requests);
      }
    }

    @Override
    public String getName() {
      return "smoke-router";
    }

    @Override
    public boolean applyGlobally() {
      return false;
    }

    @Override
    public ResponseDefinition transform(ServeEvent event) {
      Request request = event.getRequest();
      String method = request.getMethod().value();
      String url = request.getUrl();
      int scheme = url.indexOf("://");
      if (scheme >= 0) {
        int slash = url.indexOf('/', scheme + 3);
        url = slash >= 0 ? url.substring(slash) : "/";
      }
      String path = url;
      String rawQuery = "";
      int question = url.indexOf('?');
      if (question >= 0) {
        path = url.substring(0, question);
        rawQuery = url.substring(question + 1);
      }
      String body = request.getBodyAsString();
      String authorization = request.getHeader("Authorization");
      requests.add(new RequestRecord(method, url, path, authorization, body));
      Map<String, String> query = parseQuery(rawQuery);
      Response response;
      synchronized (this) {
        if (!("Bearer " + FAKE_TOKEN).equals(authorization)) {
          response = Response.error(
              401, "{\"errors\":[{\"code\":\"unauthorized\",\"message\":\"Invalid token\"}]}");
        } else {
          try {
            JsonNode parsed = null;
            if (body != null && !body.isEmpty()) {
              try {
                parsed = JSON.readTree(body);
              } catch (Exception notJson) {
                parsed = null;
              }
            }
            response = route(method, path, query, parsed);
          } catch (Exception error) {
            response = Response.error(500, "{\"errors\":[{\"message\":\"fixture error\"}]}");
          }
        }
      }
      return ResponseDefinitionBuilder.responseDefinition()
          .withStatus(response.status)
          .withHeader("Content-Type", "application/json")
          .withBody(response.body)
          .build();
    }

    private Response route(
        String method, String path, Map<String, String> query, JsonNode body) throws Exception {
      if ("GET".equals(method) && "/token/info".equals(path)) {
        return Response.ok(
            "{\"workspace_id\":\"4uowcpnl\",\"token_type\":\"Bearer\",\"expires_in\":0}");
      }
      if ("GET".equals(method) && "/teammates".equals(path)) {
        if (query.containsKey("email")) {
          String email = query.get("email");
          return Response.ok(
              "{\"teammate\":{\"id\":" + teammateId + ",\"email\":" + q(email) + "}}");
        }
        if (failTeammatesList) {
          return Response.error(500, TEAMMATE_SECRET_BODY);
        }
        if (emptyTeammates) {
          return Response.ok("{\"teammates\":[],\"pages\":{}}");
        }
        return Response.ok(
            "{\"teammates\":[{\"id\":" + teammateId
                + ",\"email\":\"support@example.com\"}],\"pages\":{}}");
      }
      if ("GET".equals(method) && path.equals("/teammates/" + teammateId)) {
        if (failTeammateFind) {
          return Response.error(500, TEAMMATE_SECRET_BODY);
        }
        return Response.ok(
            "{\"teammate\":{\"id\":" + teammateId
                + ",\"email\":\"support@example.com\"}}");
      }
      if ("GET".equals(method) && "/teams".equals(path)) {
        return Response.ok(
            "{\"teams\":[{\"id\":" + teamId + ",\"name\":\"Support\"}],\"page\":{}}");
      }
      if ("GET".equals(method) && path.equals("/teams/" + teamId)) {
        return Response.ok("{\"team\":{\"id\":" + teamId + "}}");
      }
      if ("GET".equals(method) && "/segments".equals(path)) {
        return Response.ok(
            "{\"segments\":[{\"id\":" + segmentId + "}],\"pages\":{}}");
      }
      if ("GET".equals(method) && path.equals("/segments/" + segmentId)) {
        return Response.ok("{\"segment\":{\"id\":" + segmentId + "}}");
      }
      if ("GET".equals(method) && "/forms".equals(path)) {
        if (query.containsKey("form_id")) {
          if (!String.valueOf(formId).equals(query.get("form_id"))) {
            return notFound();
          }
          return Response.ok("{\"form\":{\"id\":" + formId + "}}");
        }
        return Response.ok("{\"forms\":[{\"id\":" + formId + "}],\"page\":{}}");
      }
      if ("GET".equals(method) && "/campaigns".equals(path)) {
        return Response.ok(
            "{\"campaigns\":[{\"id\":" + campaignId
                + ",\"name\":\"Existing campaign\"}],\"page\":{}}");
      }
      if ("GET".equals(method) && path.equals("/campaigns/" + campaignId)) {
        return Response.ok(
            "{\"campaign\":{\"id\":" + campaignId + ",\"name\":\"Existing campaign\"}}");
      }
      if ("POST".equals(method) && "/campaigns".equals(path)) {
        long id = body != null && body.has("id") ? body.path("id").asLong(campaignId) : campaignId;
        return Response.ok("{\"campaign\":{\"id\":" + id + "}}");
      }
      if ("GET".equals(method) && "/subscription_types".equals(path)) {
        return Response.ok(
            "{\"subscription_types\":[{\"id\":" + subscriptionTypeId + "}],\"page\":{}}");
      }
      if ("GET".equals(method) && path.equals("/subscription_types/" + subscriptionTypeId)) {
        return Response.ok(
            "{\"subscription_type\":{\"id\":" + subscriptionTypeId + "}}");
      }
      if ("GET".equals(method) && "/events".equals(path)) {
        return Response.ok(
            "{\"events\":[{\"id\":" + eventId + "}],\"pages\":{}}");
      }
      if ("POST".equals(method) && "/events".equals(path)) {
        return Response.created(responseObject("event", body, eventId));
      }
      if ("GET".equals(method) && "/company_properties".equals(path)) {
        return Response.ok("{\"company_properties\":[]}");
      }
      if ("GET".equals(method) && "/contacts".equals(path)) {
        if (query.containsKey("email")) {
          String email = query.get("email");
          if (!email.equals(contactState.path("email").asText())) {
            return notFound();
          }
          return Response.ok("{\"contact\":" + contactState + "}");
        }
        if ("2".equals(query.get("per_page"))) {
          return Response.ok(
              "{\"contacts\":[{\"id\":" + contactPageFirstId
                  + "}],\"pages\":{\"next\":\"https://api.getgist.com/contacts?page=2\"}}");
        }
        if ("2".equals(query.get("page"))) {
          return Response.ok(
              "{\"contacts\":[{\"id\":" + contactPageSecondId + "}],\"pages\":{}}");
        }
        return notFound();
      }
      if ("POST".equals(method) && "/contacts".equals(path)) {
        copyFields(contactState, body);
        contactState.put("id", contactId);
        contactDeleted = false;
        return Response.created("{\"contact\":" + contactState + "}");
      }
      if ("GET".equals(method) && path.equals("/contacts/" + contactId)) {
        if (contactDeleted) {
          return notFound("Contact not found");
        }
        return Response.ok("{\"contact\":" + contactState + "}");
      }
      if ("DELETE".equals(method) && path.equals("/contacts/" + contactId)) {
        contactDeleted = true;
        return Response.ok("{\"contact\":" + contactState + "}");
      }
      if ("POST".equals(method) && path.equals("/contacts/" + contactId + "/companies")) {
        return Response.ok("{\"company\":{\"id\":" + companyId + "}}");
      }
      if ("GET".equals(method) && path.equals("/contacts/" + contactId + "/companies")) {
        return Response.ok(
            "{\"companies\":[{\"id\":" + companyId + "}],\"pages\":{}}");
      }
      if ("DELETE".equals(method)
          && path.equals("/contacts/" + contactId + "/companies/" + companyId)) {
        return Response.ok("{\"company\":{\"id\":" + companyId + "}}");
      }
      if ("POST".equals(method) && "/companies".equals(path)) {
        copyFields(companyState, body);
        companyState.put("id", companyId);
        return Response.created("{\"company\":" + companyState + "}");
      }
      if ("GET".equals(method) && "/companies".equals(path)) {
        if (query.containsKey("external_id")) {
          if (!query.get("external_id").equals(companyState.path("external_id").asText())) {
            return notFound();
          }
          return Response.ok("{\"company\":" + companyState + "}");
        }
        return Response.ok(
            "{\"companies\":[" + companyState + "],\"pages\":{}}");
      }
      if (path.equals("/companies/" + companyId)) {
        if ("GET".equals(method)) {
          return Response.ok("{\"company\":" + companyState + "}");
        }
        if ("PATCH".equals(method)) {
          copyFields(companyState, body);
          companyState.put("id", companyId);
          return Response.ok("{\"company\":" + companyState + "}");
        }
      }
      if ("GET".equals(method) && path.equals("/companies/" + companyId + "/contacts")) {
        return Response.ok(
            "{\"contacts\":[{\"id\":" + contactId + "}],\"pages\":{}}");
      }
      String contactNotes = "/contacts/" + contactId + "/notes";
      String companyNotes = "/companies/" + companyId + "/notes";
      Response notes = notesRoute(method, path, body, contactNotes, contactNoteId);
      if (notes != null) {
        return notes;
      }
      notes = notesRoute(method, path, body, companyNotes, companyNoteId);
      if (notes != null) {
        return notes;
      }
      if ("POST".equals(method) && "/conversations".equals(path)) {
        return Response.created(responseObject("conversation", body, conversationId));
      }
      if ("POST".equals(method) && "/conversations/search".equals(path)) {
        if ("2".equals(query.get("page"))) {
          return Response.ok(
              "{\"conversations\":[{\"id\":" + conversationSearchSecondId
                  + "}],\"pages\":{}}");
        }
        return Response.ok(
            "{\"conversations\":[{\"id\":" + conversationSearchFirstId
                + "}],\"pages\":{\"next\":\"https://api.getgist.com/conversations/search"
                + "?page=2&per_page=1\"}}");
      }
      if ("GET".equals(method)
          && path.equals("/conversations/" + conversationId + "/messages")) {
        return Response.ok(
            "{\"messages\":[{\"id\":" + messageId + "},{\"id\":" + (messageId + 1)
                + "},{\"id\":" + (messageId + 2) + "}],\"pages\":{}}");
      }
      if ("POST".equals(method)
          && path.equals("/conversations/" + conversationId + "/messages")) {
        return Response.created(responseObject("message", body, messageId));
      }
      if ("PATCH".equals(method)
          && path.equals("/conversations/" + conversationId + "/assign")) {
        return Response.ok(responseObject("conversation", body, conversationId));
      }
      if ("PATCH".equals(method) && path.equals("/conversations/" + conversationId)) {
        return Response.ok(responseObject("conversation", body, conversationId));
      }
      if ("POST".equals(method)
          && path.equals("/conversations/" + conversationId + "/tags")) {
        String name = body == null ? "" : body.path("tags").asText("");
        return Response.ok(
            "{\"conversation\":{\"id\":" + conversationId
                + ",\"tags\":[{\"id\":" + conversationTagId + ",\"name\":" + q(name) + "}]}}");
      }
      if ("DELETE".equals(method)
          && path.equals("/conversations/" + conversationId + "/tags")) {
        return Response.ok(
            "{\"conversation\":{\"id\":" + conversationId + ",\"tags\":[]}}");
      }
      if ("POST".equals(method) && "/tags".equals(path)) {
        ObjectNode node = copyObject(body);
        node.put("id", tagId);
        return Response.created("{\"tag\":" + node + "}");
      }
      if ("DELETE".equals(method) && path.equals("/tags/" + tagId)) {
        return Response.ok("{\"tag\":{\"id\":" + tagId + "}}");
      }
      if ("POST".equals(method) && "/pipelines".equals(path)) {
        return Response.created(responseObject("pipeline", body, pipelineId));
      }
      if ("GET".equals(method) && "/pipelines".equals(path)) {
        return Response.ok(
            "{\"pipelines\":[{\"id\":" + pipelineId + "}],\"total_count\":1}");
      }
      if (path.equals("/pipelines/" + pipelineId)) {
        if ("GET".equals(method) || "PATCH".equals(method)) {
          return Response.ok(responseObject("pipeline", body, pipelineId));
        }
        if ("DELETE".equals(method)) {
          return Response.ok("{\"pipeline\":{\"id\":" + pipelineId + "}}");
        }
      }
      if ("POST".equals(method) && path.equals("/pipelines/" + pipelineId + "/stages")) {
        return Response.created(responseObject("stage", body, stageId));
      }
      if ("GET".equals(method) && path.equals("/pipelines/" + pipelineId + "/stages")) {
        return Response.ok(
            "{\"stages\":[{\"id\":" + stageId + "}],\"total_count\":1}");
      }
      if (path.equals("/pipelines/" + pipelineId + "/stages/" + stageId)) {
        if ("GET".equals(method) || "PATCH".equals(method)) {
          return Response.ok(responseObject("stage", body, stageId));
        }
        if ("DELETE".equals(method)) {
          return Response.ok("{\"stage\":{\"id\":" + stageId + "}}");
        }
      }
      if ("POST".equals(method) && "/deals".equals(path)) {
        copyFields(dealState, body);
        dealState.put("id", dealId);
        return Response.created("{\"deal\":" + dealState + "}");
      }
      if ("GET".equals(method) && "/deals".equals(path)) {
        if (query.containsKey("external_id")) {
          if (!query.get("external_id").equals(dealState.path("external_id").asText())) {
            return notFound();
          }
          return Response.ok("{\"deal\":" + dealState + "}");
        }
        return Response.ok("{\"deals\":[" + dealState + "],\"pages\":{}}");
      }
      if (path.equals("/deals/" + dealId)) {
        if ("GET".equals(method)) {
          return Response.ok("{\"deal\":" + dealState + "}");
        }
        if ("PATCH".equals(method)) {
          copyFields(dealState, body);
          dealState.put("id", dealId);
          return Response.ok("{\"deal\":" + dealState + "}");
        }
        if ("DELETE".equals(method)) {
          return Response.ok("{\"deal\":" + dealState + "}");
        }
      }
      if ("POST".equals(method) && "/assets".equals(path)) {
        return Response.created(
            "{\"asset\":{\"url\":\"https://cdn.example.com/asset.png\","
                + "\"content_type\":\"image/png\",\"size\":3}}");
      }
      if ("POST".equals(method) && "/collections".equals(path)) {
        return Response.created(responseObject("collection", body, collectionId));
      }
      if ("GET".equals(method) && "/collections".equals(path)) {
        return Response.ok(
            "{\"collections\":[{\"id\":" + collectionId + "}],\"page\":{}}");
      }
      if (path.equals("/collections/" + collectionId)) {
        if ("GET".equals(method)) {
          return Response.ok("{\"collection\":{\"id\":" + collectionId + "}}");
        }
        if ("DELETE".equals(method)) {
          return Response.ok("{\"message\":\"Category deleted successfully.\"}");
        }
      }
      if ("POST".equals(method) && "/articles".equals(path)) {
        return Response.created(responseObject("article", body, articleId));
      }
      if ("GET".equals(method) && "/articles/search".equals(path)) {
        return Response.ok(
            "{\"articles\":[{\"id\":" + articleId + "}],\"page\":{}}");
      }
      if ("GET".equals(method) && "/articles/settings".equals(path)) {
        return Response.ok("{\"knowledgebase_setting\":{\"enabled\":true}}");
      }
      if ("GET".equals(method) && "/articles".equals(path)) {
        return Response.ok(
            "{\"articles\":[{\"id\":" + articleId + "}],\"page\":{}}");
      }
      if (path.equals("/articles/" + articleId)) {
        if ("GET".equals(method) || "PATCH".equals(method)) {
          return Response.ok(responseObject("article", body, articleId));
        }
        if ("DELETE".equals(method)) {
          return Response.ok("{\"message\":\"Article deleted successfully.\"}");
        }
      }
      if ("GET".equals(method) && "/news_centers".equals(path)) {
        return Response.ok(
            "{\"news_centers\":[{\"id\":" + newsCenterId + "}]}");
      }
      if ("GET".equals(method) && path.equals("/news_centers/" + newsCenterId)) {
        return Response.ok("{\"news_center\":{\"id\":" + newsCenterId + "}}");
      }
      if ("POST".equals(method)
          && path.equals("/news_centers/" + newsCenterId + "/news_items")) {
        return Response.created(responseObject("news_item", body, newsItemId));
      }
      if ("GET".equals(method)
          && path.equals("/news_centers/" + newsCenterId + "/news_items")) {
        return Response.ok(
            "{\"news_items\":[{\"id\":" + newsItemId + "}],\"page\":{}}");
      }
      if (path.equals("/news_centers/" + newsCenterId + "/news_items/" + newsItemId)) {
        if ("GET".equals(method) || "PATCH".equals(method)) {
          return Response.ok(responseObject("news_item", body, newsItemId));
        }
        if ("DELETE".equals(method)) {
          return Response.ok("{\"message\":\"News item deleted successfully.\"}");
        }
      }
      Response ecommerce = ecommerceRoute(method, path, body);
      if (ecommerce != null) {
        return ecommerce;
      }
      return new Response(
          404, "{\"errors\":[{\"code\":\"not_found\",\"message\":\"Unmatched fixture route\"}]}");
    }

    private Response notesRoute(
        String method, String path, JsonNode body, String basePath, long noteId) {
      if (basePath.equals(path)) {
        if ("GET".equals(method)) {
          return Response.ok(
              "{\"notes\":[{\"id\":" + noteId + "}],\"pages\":{}}");
        }
        if ("POST".equals(method)) {
          return Response.created(responseObject("note", body, noteId));
        }
      }
      if (path.equals(basePath + "/" + noteId)) {
        if ("GET".equals(method)) {
          return Response.ok("{\"note\":{\"id\":" + noteId + "}}");
        }
        if ("PATCH".equals(method)) {
          return Response.ok(responseObject("note", body, noteId));
        }
        if ("DELETE".equals(method)) {
          return Response.ok("{\"note\":{\"id\":" + noteId + "}}");
        }
      }
      return null;
    }

    private Response ecommerceRoute(String method, String path, JsonNode body) {
      String storePath = "/ecommerce/stores/" + storeId;
      if ("GET".equals(method) && "/ecommerce/stores".equals(path)) {
        return Response.ok("{\"ecommerce_stores\":[]}");
      }
      if ("POST".equals(method) && "/ecommerce/stores".equals(path)) {
        ObjectNode node = copyObject(body);
        node.put("store_id", storeId);
        return Response.created("{\"ecommerce_store\":" + node + "}");
      }
      if (storePath.equals(path)) {
        if ("GET".equals(method)) {
          return Response.ok(
              "{\"ecommerce_store\":{\"store_id\":" + q(storeId) + "}}");
        }
        if ("PATCH".equals(method)) {
          ObjectNode node = copyObject(body);
          node.put("store_id", storeId);
          return Response.ok("{\"ecommerce_store\":" + node + "}");
        }
      }
      if ("POST".equals(method) && path.equals(storePath + "/customers")) {
        String submittedId = text(body, "customer_id");
        String email = text(body, "email_address");
        if (submittedId == null
            || submittedId.isEmpty()
            || email == null
            || !email.equals(submittedId + "@mailinator.com")) {
          return Response.error(
              422,
              "{\"errors\":[{\"code\":\"validation_failed\",\"message\":"
                  + "\"email_address is invalid\"}],\"secret\":\"RAW-ECOMMERCE-VALIDATION\"}");
        }
        customerId = submittedId;
        copyFields(customerState, body);
        customerState.put("id", customerId);
        return Response.created(
            "{\"ecommerce_customer\":" + customerState + "}");
      }
      if (customerId != null && path.startsWith(storePath + "/customers/" + customerId)) {
        String suffix = path.substring((storePath + "/customers/" + customerId).length());
        if (suffix.isEmpty()) {
          if ("GET".equals(method)) {
            return Response.ok(
                "{\"ecommerce_customer\":" + customerState + "}");
          }
          if ("PATCH".equals(method)) {
            copyFields(customerState, body);
            customerState.put("id", customerId);
            return Response.ok(
                "{\"ecommerce_customer\":" + customerState + "}");
          }
        }
        if ("/cart".equals(suffix) && ("POST".equals(method) || "DELETE".equals(method))) {
          ObjectNode node = copyObject(body);
          node.put("id", customerId);
          return Response.ok("{\"ecommerce_cart\":" + node + "}");
        }
      }
      if ("POST".equals(method) && path.equals(storePath + "/categories")) {
        categoryId = text(body, "category_id");
        return Response.created(responseObject("ecommerce_category", body, categoryId));
      }
      if (categoryId != null
          && path.equals(storePath + "/categories/" + categoryId)
          && ("GET".equals(method) || "PATCH".equals(method))) {
        return Response.ok(responseObject("ecommerce_category", body, categoryId));
      }
      if ("POST".equals(method) && path.equals(storePath + "/products")) {
        productId = text(body, "product_id");
        return Response.created(responseObject("ecommerce_product", body, productId));
      }
      if (productId != null && path.equals(storePath + "/products/" + productId)) {
        if ("GET".equals(method) || "PATCH".equals(method)) {
          return Response.ok(responseObject("ecommerce_product", body, productId));
        }
      }
      if (productId != null
          && "POST".equals(method)
          && path.equals(storePath + "/products/" + productId + "/variants")) {
        variantId = text(body, "product_variant_id");
        return Response.created(
            responseObject("ecommerce_product_variant", body, variantId));
      }
      if (productId != null
          && variantId != null
          && path.equals(storePath + "/products/" + productId + "/variants/" + variantId)
          && ("GET".equals(method) || "PATCH".equals(method))) {
        return Response.ok(
            responseObject("ecommerce_product_variant", body, variantId));
      }
      if ("POST".equals(method) && path.equals(storePath + "/orders")) {
        orderId = text(body, "order_id");
        return Response.created(responseObject("ecommerce_order", body, orderId));
      }
      if (orderId != null
          && path.equals(storePath + "/orders/" + orderId)
          && "PATCH".equals(method)) {
        return Response.ok(responseObject("ecommerce_order", body, orderId));
      }
      return null;
    }

    private static String responseObject(String envelope, JsonNode body, Object id) {
      ObjectNode node = copyObject(body);
      if (id instanceof Number) {
        node.put("id", ((Number) id).longValue());
      } else if (id != null) {
        node.put("id", String.valueOf(id));
      }
      return "{\"" + envelope + "\":" + node + "}";
    }

    private static ObjectNode copyObject(JsonNode body) {
      ObjectNode node = JSON.createObjectNode();
      copyFields(node, body);
      return node;
    }

    private static void copyFields(ObjectNode target, JsonNode source) {
      if (source instanceof ObjectNode) {
        target.setAll((ObjectNode) source);
      }
    }

    private static String text(JsonNode body, String field) {
      if (body == null || !body.isObject()) {
        return null;
      }
      JsonNode value = body.get(field);
      return value != null && value.isValueNode() && !value.isNull()
          ? value.asText()
          : null;
    }

    private static String q(String value) {
      try {
        return JSON.writeValueAsString(value);
      } catch (Exception error) {
        return "\"\"";
      }
    }

    private static Response notFound() {
      return notFound("Not found");
    }

    private static Response notFound(String message) {
      return new Response(
          404, "{\"errors\":[{\"code\":\"not_found\",\"message\":" + q(message) + "}]}");
    }

    private static Map<String, String> parseQuery(String rawQuery) {
      Map<String, String> result = new LinkedHashMap<>();
      if (rawQuery == null || rawQuery.isEmpty()) {
        return result;
      }
      for (String part : rawQuery.split("&")) {
        if (part.isEmpty()) {
          continue;
        }
        int equals = part.indexOf('=');
        String key = equals >= 0 ? part.substring(0, equals) : part;
        String value = equals >= 0 ? part.substring(equals + 1) : "";
        result.put(
            URLDecoder.decode(key, StandardCharsets.UTF_8),
            URLDecoder.decode(value, StandardCharsets.UTF_8));
      }
      return result;
    }
  }
}
