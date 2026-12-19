package com.getgist.api;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.delete;
import static com.github.tomakehurst.wiremock.client.WireMock.deleteRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.equalToJson;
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
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.verification.LoggedRequest;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

/** Request encoding, headers, path/query, JSON bodies, redirects and cookies through WireMock. */
@ExtendWith(ExecutedCaseTracker.class)
class TransportRequestTest {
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

  private static Transport transport(int maxRetries) {
    TestSupport.RecordingPause pause = new TestSupport.RecordingPause();
    return TestSupport.transport(TestSupport.config(server.baseUrl(), maxRetries), pause);
  }

  private static JsonNode await(CompletableFuture<JsonNode> future) throws Exception {
    return future.get(5, TimeUnit.SECONDS);
  }

  @Tag("CORE-093")
  @Test
  void rawHeadersHaveSingleAuthAcceptUserAgentAndNoContentTypeOnBodylessGet() throws Exception {
    TestSupport.RecordingPause pause = new TestSupport.RecordingPause();
    try (LocalHttpFixture fixture = LocalHttpFixture.respondAfterDelay(0, "{\"ok\":true}")) {
      ClientConfig config = TestSupport.config(fixture.baseUrl(), 0);
      try (Transport client = TestSupport.transport(config, pause)) {
        JsonNode result = client.request(Request.get("/teams").build());

        assertTrue(result.get("ok").asBoolean());
        assertEquals(1, fixture.connectionCount());
        String raw = fixture.requests().get(0);
        String headers = raw.substring(0, raw.indexOf("\r\n\r\n"));
        List<String> lines = Arrays.asList(headers.split("\r\n"));
        assertEquals(1, lines.stream().filter(l -> l.startsWith("Authorization:")).count());
        assertEquals(1, lines.stream().filter(l -> l.startsWith("Accept:")).count());
        assertEquals(1, lines.stream().filter(l -> l.startsWith("User-Agent:")).count());
        assertTrue(lines.contains("Authorization: Bearer tok"));
        assertTrue(lines.contains("Accept: application/json"));
        assertTrue(lines.contains("User-Agent: gist-api-java/1.0.0 java/"
            + System.getProperty("java.version")));
        assertTrue(lines.stream().noneMatch(l -> l.toLowerCase().startsWith("content-type:")));
        assertTrue(lines.stream().noneMatch(l -> l.toLowerCase().startsWith("cookie:")));
      }
    }
  }

  @Tag("CORE-096")
  @Tag("CORE-095")
  @Tag("CORE-094")
  @Test
  void pathPrefixAndQueryEncodingMatchContract() throws Exception {
    TestSupport.RecordingPause pause = new TestSupport.RecordingPause();
    try (LocalHttpFixture fixture = LocalHttpFixture.respondAfterDelay(0, "{}")) {
      String baseUrl = fixture.baseUrl() + "/api/";
      ClientConfig config = TestSupport.config(baseUrl, 0);
      assertEquals(fixture.baseUrl() + "/api", config.baseUrl());
      try (Transport client = TestSupport.transport(config, pause)) {
        java.util.Map<String, Object> query = TestSupport.map(
            "page", 2,
            "per_page", 10,
            "skip", null,
            "active", false,
            "count", 0,
            "email", "a+b@example.com",
            "tags", List.of("a b", "x/y"));
        JsonNode first = client.request(
            Request.get("/contacts?status=active").query(query).build());
        assertTrue(first.isObject());
        assertEquals(
            "GET /api/contacts?status=active&page=2&per_page=10&active=false&count=0&email=a%2Bb%40example.com&tags=a+b&tags=x%2Fy HTTP/1.1",
            fixture.requests().get(0).split("\r\n")[0]);

        JsonNode second = client.request(Request.get("/teams").query(TestSupport.map("q", null)).build());
        assertTrue(second.isObject());
        assertEquals(
            "GET /api/teams HTTP/1.1",
            fixture.requests().get(1).split("\r\n")[0]);
        assertTrue(pause.delays.isEmpty());
      }
    }
  }

  @Tag("CORE-099")
  @Tag("CORE-098")
  @Tag("CORE-097")
  @Test
  void jsonBodiesAndContentTypeRulesForPostPatchDelete() throws Exception {
    server.stubFor(post(urlEqualTo("/contacts"))
        .willReturn(aResponse().withStatus(201).withBody("{\"contact\":{\"id\":7}}")));
    server.stubFor(patch(urlEqualTo("/contacts/7"))
        .willReturn(aResponse().withStatus(200).withBody("{\"contact\":{\"id\":7}}")));
    server.stubFor(delete(urlEqualTo("/contacts"))
        .willReturn(aResponse().withStatus(200).withBody("")));
    server.stubFor(delete(urlEqualTo("/contacts/1"))
        .willReturn(aResponse().withStatus(200).withBody("")));
    server.stubFor(post(urlEqualTo("/null-body"))
        .willReturn(aResponse().withStatus(200).withBody("{}")));

    try (Transport client = transport(0)) {
      JsonNode postResult = client.request(
          Request.post("/contacts", TestSupport.map("email", "a@example.com")).expect("contact").build());
      assertEquals(7, postResult.get("contact").get("id").asInt());
      server.verify(postRequestedFor(urlEqualTo("/contacts"))
          .withRequestBody(equalTo("{\"email\":\"a@example.com\"}"))
          .withHeader("Content-Type", equalTo("application/json")));

      JsonNode patchResult = client.request(
          Request.patch("/contacts/7", TestSupport.map("name", "Ada")).expect("contact").build());
      assertEquals(7, patchResult.get("contact").get("id").asInt());
      server.verify(patchRequestedFor(urlEqualTo("/contacts/7"))
          .withRequestBody(equalTo("{\"name\":\"Ada\"}"))
          .withHeader("Content-Type", equalTo("application/json")));

      java.util.Map<String, Object> deleteBody = TestSupport.map("ids", List.of(1, 2));
      JsonNode deleteResult = client.request(Request.delete("/contacts", deleteBody).build());
      assertNull(deleteResult);
      server.verify(deleteRequestedFor(urlEqualTo("/contacts"))
          .withRequestBody(equalTo("{\"ids\":[1,2]}"))
          .withHeader("Content-Type", equalTo("application/json")));

      JsonNode bodyless = client.request(Request.delete("/contacts/1").build());
      assertNull(bodyless);
      LoggedRequest bodylessRequest =
          server.findAll(deleteRequestedFor(urlEqualTo("/contacts/1"))).get(0);
      assertFalse(bodylessRequest.containsHeader("Content-Type"));

      JsonNode nullResult = await(client.requestAsync(
          Request.post("/null-body", TestSupport.map("assignee_id", null)).build()));
      assertNotNull(nullResult);
      server.verify(postRequestedFor(urlEqualTo("/null-body"))
          .withRequestBody(equalTo("{\"assignee_id\":null}"))
          .withHeader("Content-Type", equalTo("application/json"))
          .withHeader("Authorization", equalTo("Bearer tok")));
    }
  }

  @Tag("CORE-100")
  @Test
  void emptyWhitespaceNonObjectAndMissingEnvelopeBodiesArePreserved() throws Exception {
    server.stubFor(get(urlEqualTo("/empty"))
        .willReturn(aResponse().withStatus(200).withBody("")));
    server.stubFor(get(urlEqualTo("/blank"))
        .willReturn(aResponse().withStatus(204).withBody(" \n ")));
    server.stubFor(get(urlEqualTo("/array"))
        .willReturn(aResponse().withStatus(200).withBody("[1,2]")));
    server.stubFor(get(urlEqualTo("/string"))
        .willReturn(aResponse().withStatus(200).withBody("\"hello\"")));
    server.stubFor(get(urlEqualTo("/null-literal"))
        .willReturn(aResponse().withStatus(200).withBody("null")));
    server.stubFor(get(urlEqualTo("/missing-envelope"))
        .willReturn(aResponse().withStatus(200).withBody("{\"errors\":[]}")));

    try (Transport client = transport(0)) {
      for (boolean async : new boolean[] {false, true}) {
        assertNull(async
            ? await(client.requestAsync(Request.get("/empty").build()))
            : client.request(Request.get("/empty").build()));
        assertNull(async
            ? await(client.requestAsync(Request.get("/blank").build()))
            : client.request(Request.get("/blank").build()));
        JsonNode array = async
            ? await(client.requestAsync(Request.get("/array").build()))
            : client.request(Request.get("/array").build());
        assertEquals(2, array.size());
        assertEquals(2, array.get(1).asInt());
        JsonNode string = async
            ? await(client.requestAsync(Request.get("/string").build()))
            : client.request(Request.get("/string").build());
        assertEquals("hello", string.asText());
        JsonNode nullLiteral = async
            ? await(client.requestAsync(Request.get("/null-literal").build()))
            : client.request(Request.get("/null-literal").build());
        assertTrue(nullLiteral.isNull());
        JsonNode missing = async
            ? await(client.requestAsync(
                Request.get("/missing-envelope").expect("contact").build()))
            : client.request(Request.get("/missing-envelope").expect("contact").build());
        assertTrue(missing.isObject());
        assertTrue(missing.get("errors").isArray());
        assertEquals(0, missing.get("errors").size());
      }
      server.verify(2, getRequestedFor(urlEqualTo("/empty")));
      server.verify(2, getRequestedFor(urlEqualTo("/blank")));
    }
  }

  @Tag("CORE-101")
  @Test
  void invalidJsonRaisesPlainApiErrorWithoutRetry() throws Exception {
    server.stubFor(get(urlEqualTo("/html"))
        .willReturn(aResponse().withStatus(200)
            .withHeader("X-Trace", "abc")
            .withBody("<html>")));
    server.stubFor(get(urlEqualTo("/trailing"))
        .willReturn(aResponse().withStatus(200).withBody("{} trailing")));

    for (boolean async : new boolean[] {false, true}) {
      TestSupport.RecordingPause pause = new TestSupport.RecordingPause();
      ClientConfig config = TestSupport.config(server.baseUrl(), 2);
      try (Transport client = TestSupport.transport(config, pause)) {
        Throwable thrown;
        if (async) {
          ExecutionException failure = assertThrows(
              ExecutionException.class,
              () -> client.requestAsync(Request.get("/html").expect("contact").build()).get());
          thrown = failure.getCause();
        } else {
          thrown = assertThrows(
              Error.class,
              () -> client.request(Request.get("/html").expect("contact").build()));
        }
        assertEquals(ApiError.class, thrown.getClass());
        ApiError error = (ApiError) thrown;
        assertEquals("Invalid JSON in response (HTTP 200)", error.getMessage());
        assertEquals(Integer.valueOf(200), error.getStatus());
        assertEquals(List.of("abc"), error.getHeaders().get("x-trace"));
        assertEquals("<html>", error.getBody());
        assertTrue(error.getErrors().isEmpty());
        assertNull(error.getCode());
        assertTrue(pause.delays.isEmpty());

        Throwable trailing = assertThrows(
            Error.class,
            () -> client.request(Request.get("/trailing").build()));
        assertEquals(ApiError.class, trailing.getClass());
        assertEquals("Invalid JSON in response (HTTP 200)", trailing.getMessage());
      }
    }
    server.verify(2, getRequestedFor(urlEqualTo("/html")));
    server.verify(2, getRequestedFor(urlEqualTo("/trailing")));
  }

  @Test
  void redirectsAreNotFollowed() throws Exception {
    server.stubFor(get(urlEqualTo("/redirect"))
        .willReturn(aResponse().withStatus(302).withHeader("Location", "/target")));
    server.stubFor(get(urlEqualTo("/target"))
        .willReturn(aResponse().withStatus(200).withBody("{}")));

    for (boolean async : new boolean[] {false, true}) {
      TestSupport.RecordingPause pause = new TestSupport.RecordingPause();
      ClientConfig config = TestSupport.config(server.baseUrl(), 2);
      try (Transport client = TestSupport.transport(config, pause)) {
        Throwable thrown;
        if (async) {
          try {
            client.requestAsync(Request.get("/redirect").build()).get(5, TimeUnit.SECONDS);
            throw new AssertionError("Expected 302 failure");
          } catch (ExecutionException e) {
            thrown = e.getCause();
          }
        } else {
          thrown = assertThrows(Error.class, () -> client.request(Request.get("/redirect").build()));
        }
        assertEquals(ApiError.class, thrown.getClass());
        ApiError error = (ApiError) thrown;
        assertEquals(Integer.valueOf(302), error.getStatus());
        assertEquals("HTTP 302", error.getMessage());
        assertTrue(pause.delays.isEmpty());
      }
    }
    server.verify(2, getRequestedFor(urlEqualTo("/redirect")));
    server.verify(0, getRequestedFor(urlEqualTo("/target")));
  }

  @Test
  void cookiesAreNotStoredOrSentBetweenRequests() throws Exception {
    server.stubFor(get(urlEqualTo("/set-cookie"))
        .willReturn(aResponse().withStatus(200)
            .withHeader("Set-Cookie", "session=abc; Path=/")
            .withBody("{}")));
    server.stubFor(get(urlEqualTo("/check-cookie"))
        .willReturn(aResponse().withStatus(200).withBody("{}")));

    try (Transport client = transport(0)) {
      client.request(Request.get("/set-cookie").build());
      await(client.requestAsync(Request.get("/check-cookie").build()));
      client.request(Request.get("/check-cookie").build());
    }
    List<LoggedRequest> checks =
        server.findAll(getRequestedFor(urlEqualTo("/check-cookie")));
    assertEquals(2, checks.size());
    for (LoggedRequest check : checks) {
      assertFalse(check.containsHeader("Cookie"), "Cookie header leaked: " + check.getHeaders());
    }
  }

  @Tag("CORE-123")
  @Test
  void invalidUtf8InBinarySuccessBodyIsScrubbed() throws Exception {
    byte[] prefix = "{\"teams\":[{\"name\":\"a".getBytes(StandardCharsets.US_ASCII);
    byte[] suffix = "b\"}]}".getBytes(StandardCharsets.US_ASCII);
    byte[] raw = new byte[prefix.length + 1 + suffix.length];
    System.arraycopy(prefix, 0, raw, 0, prefix.length);
    raw[prefix.length] = (byte) 0xFF;
    System.arraycopy(suffix, 0, raw, prefix.length + 1, suffix.length);
    server.stubFor(get(urlEqualTo("/binary"))
        .willReturn(aResponse().withStatus(200)
            .withHeader("Content-Type", "application/json")
            .withBody(raw)));

    try (Transport client = transport(0)) {
      JsonNode result = client.request(Request.get("/binary").build());
      String name = result.get("teams").get(0).get("name").asText();
      assertTrue(name.indexOf('\uFFFD') >= 0, "Expected replacement character in " + name);
      assertNotNull(name);
    }
  }

  @Test
  void readTimeoutOnReusedConnectionDoesNotReplayPost() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      server.resetAll();
      server.stubFor(get(urlEqualTo("/teams")).willReturn(aResponse().withBody("{}")));
      server.stubFor(post(urlEqualTo("/contacts"))
          .willReturn(aResponse().withFixedDelay(1500).withBody("{}")));
      TestSupport.RecordingPause pause = new TestSupport.RecordingPause();
      ClientConfig config = TestSupport.config(
          "t", server.baseUrl(), Duration.ofSeconds(2), Duration.ofMillis(500), 2);
      try (Transport transport = TestSupport.transport(config, pause)) {
        transport.request(Request.get("/teams").build());
        Request write = Request.post("/contacts", TestSupport.map("name", "Ada")).build();
        if (async) {
          ExecutionException error = assertThrows(ExecutionException.class,
              () -> transport.requestAsync(write).get(5, TimeUnit.SECONDS));
          assertInstanceOf(ConnectionError.class, error.getCause());
        } else {
          assertThrows(ConnectionError.class, () -> transport.request(write));
        }
        server.verify(1, postRequestedFor(urlEqualTo("/contacts")));
        assertTrue(pause.delays.isEmpty());
      }
    }
  }
}
