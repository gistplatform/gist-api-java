package com.getgist.api;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.IntNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.github.tomakehurst.wiremock.WireMockServer;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

/** Error hierarchy, message precedence, status mapping, headers and HTTP-200 error bodies. */
@ExtendWith(ExecutedCaseTracker.class)
class TransportErrorTest {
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

  private static Throwable callFailure(Transport transport, Request request, boolean async)
      throws Exception {
    if (!async) {
      return assertThrows(Error.class, () -> transport.request(request));
    }
    try {
      transport.requestAsync(request).get(5, TimeUnit.SECONDS);
      throw new AssertionError("Expected async failure");
    } catch (ExecutionException e) {
      return e.getCause();
    }
  }

  @Tag("CORE-043")
  @Tag("CORE-042")
  @Test
  void statusMappingCoversDocumentedAndOtherStatuses() throws Exception {
    Map<Integer, Class<? extends ApiError>> mappings = new LinkedHashMap<>();
    mappings.put(400, BadRequestError.class);
    mappings.put(401, AuthenticationError.class);
    mappings.put(403, PermissionError.class);
    mappings.put(404, NotFoundError.class);
    mappings.put(409, ApiError.class);
    mappings.put(413, ApiError.class);
    mappings.put(422, UnprocessableEntityError.class);
    mappings.put(429, RateLimitError.class);
    mappings.put(500, ServerError.class);
    mappings.put(502, ServerError.class);
    mappings.put(503, ServerError.class);
    mappings.put(504, ServerError.class);
    mappings.put(599, ServerError.class);

    for (Map.Entry<Integer, Class<? extends ApiError>> entry : mappings.entrySet()) {
      int status = entry.getKey();
      server.stubFor(get(urlEqualTo("/status-" + status))
          .willReturn(aResponse().withStatus(status).withBody("")));
      for (boolean async : new boolean[] {false, true}) {
        TestSupport.RecordingPause pause = new TestSupport.RecordingPause();
        try (Transport transport = TestSupport.transport(
            TestSupport.config(server.baseUrl(), 0), pause)) {
          Throwable failure = callFailure(
              transport, Request.get("/status-" + status).build(), async);
          assertEquals(entry.getValue(), failure.getClass(), "status " + status);
          ApiError error = assertInstanceOf(ApiError.class, failure);
          assertEquals(Integer.valueOf(status), error.getStatus());
          assertEquals("HTTP " + status, error.getMessage());
          for (String key : error.getHeaders().keySet()) {
            assertEquals(key.toLowerCase(), key);
          }
          assertEquals("", error.getBody());
          assertTrue(error.getErrors().isEmpty());
          assertNull(error.getCode());
          assertTrue(pause.delays.isEmpty());
        }
      }
      server.verify(2, getRequestedFor(urlEqualTo("/status-" + status)));
    }
  }

  private static final class Case {
    final String path;
    final int status;
    final String body;
    final String message;
    final String code;
    final int errors;

    Case(String path, int status, String body, String message, String code, int errors) {
      this.path = path;
      this.status = status;
      this.body = body;
      this.message = message;
      this.code = code;
      this.errors = errors;
    }
  }

  @Tag("CORE-058")
  @Tag("CORE-054")
  @Tag("CORE-050")
  @Tag("CORE-047")
  @Tag("CORE-046")
  @Tag("CORE-045")
  @Test
  void messagePrecedenceMatchesAllDocumentedExamples() throws Exception {
    List<Case> cases = List.of(
        new Case("/errors-object", 400,
            "{\"errors\":[{\"code\":\"x\",\"message\":\"Bad\"}]}", "Bad", "x", 1),
        new Case("/message", 429, "{\"message\":\"Too many requests\"}", "Too many requests", null, 0),
        new Case("/error", 500, "{\"error\":\"Something went wrong\"}", "Something went wrong", null, 0),
        new Case("/errors-string", 503, "{\"status\":\"error\",\"errors\":\"Unavailable\"}",
            "Unavailable", null, 0),
        new Case("/errors-strings", 422, "{\"errors\":[\"\",\"Invalid email\"]}",
            "Invalid email", null, 0),
        new Case("/errors-numbers", 422, "{\"errors\":[422]}", "HTTP 422", null, 0),
        new Case("/errors-map", 422, "{\"errors\":{\"email\":[\"is invalid\"]}}",
            "HTTP 422", null, 0),
        new Case("/errors-empty-msg", 422,
            "{\"errors\":[{\"code\":\"bad\",\"message\":\"\"}]}", "HTTP 422", "bad", 1),
        new Case("/errors-mixed", 400,
            "{\"errors\":[null,5,{\"code\":\"x\",\"message\":\"Bad input\"}]}",
            "Bad input", "x", 1),
        new Case("/errors-invalid-utf", 503, "{\"errors\":\"Unavailable\"}", "Unavailable", null, 0),
        new Case("/errors-top-message", 400,
            "{\"errors\":[\"\"],\"message\":\"Top message\"}", "Top message", null, 0),
        new Case("/errors-top-error", 400,
            "{\"errors\":{\"email\":[\"is invalid\"]},\"error\":\"Top error\"}",
            "Top error", null, 0),
        new Case("/errors-blank-top", 400,
            "{\"errors\":[{\"code\":\"x\",\"message\":\" \"}],\"message\":\" \",\"error\":\"Err\"}",
            "Err", "x", 1));
    for (Case item : cases) {
      server.stubFor(get(urlEqualTo(item.path))
          .willReturn(aResponse().withStatus(item.status).withBody(item.body)));
      try (Transport transport = TestSupport.transport(
          TestSupport.config(server.baseUrl(), 0), new TestSupport.RecordingPause())) {
        Throwable failure = assertThrows(
            Error.class, () -> transport.request(Request.get(item.path).build()));
        ApiError error = assertInstanceOf(ApiError.class, failure);
        assertEquals(item.message, error.getMessage(), item.path);
        assertEquals(item.code, error.getCode(), item.path);
        assertEquals(item.errors, error.getErrors().size(), item.path);
        assertEquals(item.body, error.getBody(), item.path);
      }
    }
  }

  @Tag("CORE-048")
  @Test
  void nonJsonAndEmptyErrorBodiesKeepRawBodyAndFallbackMessage() throws Exception {
    server.stubFor(get(urlEqualTo("/empty-401"))
        .willReturn(aResponse().withStatus(401).withBody("")));
    server.stubFor(get(urlEqualTo("/html-500"))
        .willReturn(aResponse().withStatus(500).withBody("<html><body>Bad gateway</body></html>")));
    server.stubFor(get(urlEqualTo("/array-400"))
        .willReturn(aResponse().withStatus(400).withBody("[1,2]")));

    try (Transport transport = TestSupport.transport(
        TestSupport.config(server.baseUrl(), 0), new TestSupport.RecordingPause())) {
      ApiError empty = assertThrows(
          AuthenticationError.class, () -> transport.request(Request.get("/empty-401").build()));
      assertEquals("HTTP 401", empty.getMessage());
      assertEquals("", empty.getBody());
      assertTrue(empty.getErrors().isEmpty());

      ApiError html = assertThrows(
          ServerError.class, () -> transport.request(Request.get("/html-500").build()));
      assertEquals("HTTP 500", html.getMessage());
      assertEquals("<html><body>Bad gateway</body></html>", html.getBody());
      assertTrue(html.getErrors().isEmpty());

      ApiError array = assertThrows(
          BadRequestError.class, () -> transport.request(Request.get("/array-400").build()));
      assertEquals("HTTP 400", array.getMessage());
      assertTrue(array.getErrors().isEmpty());
      assertNull(array.getCode());
    }
  }

  @Test
  void duplicateHeadersAreLowercaseAndPreserved() throws Exception {
    server.stubFor(get(urlEqualTo("/multi"))
        .willReturn(aResponse().withStatus(400)
            .withHeader("X-Multi", "a", "b")
            .withHeader("X-Trace", "abc")
            .withBody("{}")));
    try (Transport transport = TestSupport.transport(
        TestSupport.config(server.baseUrl(), 0), new TestSupport.RecordingPause())) {
      ApiError error = assertThrows(
          BadRequestError.class, () -> transport.request(Request.get("/multi").build()));
      assertEquals(List.of("abc"), error.getHeaders().get("x-trace"));
      assertEquals(List.of("a", "b"), error.getHeaders().get("x-multi"));
      for (String key : error.getHeaders().keySet()) {
        assertEquals(key.toLowerCase(), key);
      }
    }
  }

  @Test
  void http200ErrorBodiesFollowResponseRulesForBothModes() throws Exception {
    server.stubFor(get(urlEqualTo("/err-string"))
        .willReturn(aResponse().withStatus(200)
            .withBody("{\"errors\":[\"Something went wrong\"]}")));
    server.stubFor(get(urlEqualTo("/err-objects"))
        .willReturn(aResponse().withStatus(200)
            .withBody("{\"errors\":[{\"code\":\"invalid\",\"message\":\"Name is invalid\",\"field\":null}]}")));
    server.stubFor(get(urlEqualTo("/err-number"))
        .willReturn(aResponse().withStatus(200).withBody("{\"errors\":[422]}")));
    server.stubFor(get(urlEqualTo("/err-map"))
        .willReturn(aResponse().withStatus(200)
            .withBody("{\"errors\":{\"email\":[\"is invalid\"]}}")));
    server.stubFor(get(urlEqualTo("/err-marker"))
        .willReturn(aResponse().withStatus(200)
            .withBody("{\"contact\":{\"id\":5},\"errors\":[\"ignored\"]}")));
    server.stubFor(get(urlEqualTo("/err-empty-array"))
        .willReturn(aResponse().withStatus(200).withBody("{\"errors\":[]}")));
    server.stubFor(get(urlEqualTo("/err-empty-map"))
        .willReturn(aResponse().withStatus(200).withBody("{\"errors\":{}}")));
    server.stubFor(get(urlEqualTo("/err-blank"))
        .willReturn(aResponse().withStatus(200).withBody("{\"errors\":\"   \"}")));
    server.stubFor(get(urlEqualTo("/err-number-value"))
        .willReturn(aResponse().withStatus(200).withBody("{\"errors\":0}")));
    server.stubFor(get(urlEqualTo("/err-no-marker"))
        .willReturn(aResponse().withStatus(200).withBody("{\"errors\":[\"x\"]}")));
    server.stubFor(get(urlEqualTo("/err-non-object"))
        .willReturn(aResponse().withStatus(200).withBody("[1]")));

    for (boolean async : new boolean[] {false, true}) {
      TestSupport.RecordingPause pause = new TestSupport.RecordingPause();
      try (Transport transport = TestSupport.transport(
          TestSupport.config(server.baseUrl(), 2), pause)) {
        Throwable stringFailure = callFailure(
            transport, Request.get("/err-string").expect("contact").build(), async);
        UnprocessableEntityError stringError =
            assertInstanceOf(UnprocessableEntityError.class, stringFailure);
        assertEquals(Integer.valueOf(200), stringError.getStatus());
        assertEquals("Something went wrong", stringError.getMessage());
        assertEquals("{\"errors\":[\"Something went wrong\"]}", stringError.getBody());
        assertTrue(stringError.getErrors().isEmpty());
        assertNull(stringError.getCode());

        Throwable objectsFailure = callFailure(
            transport, Request.get("/err-objects").expect("contact").build(), async);
        UnprocessableEntityError objectsError =
            assertInstanceOf(UnprocessableEntityError.class, objectsFailure);
        assertEquals("Name is invalid", objectsError.getMessage());
        assertEquals("invalid", objectsError.getCode());
        assertEquals(1, objectsError.getErrors().size());
        assertTrue(objectsError.getErrors().get(0).has("field"));
        assertTrue(objectsError.getErrors().get(0).get("field").isNull());

        Throwable numberFailure = callFailure(
            transport, Request.get("/err-number").expect("contacts").build(), async);
        assertEquals(
            "The API returned errors with HTTP 200",
            assertInstanceOf(UnprocessableEntityError.class, numberFailure).getMessage());

        Throwable mapFailure = callFailure(
            transport, Request.get("/err-map").expect("contact").build(), async);
        UnprocessableEntityError mapError =
            assertInstanceOf(UnprocessableEntityError.class, mapFailure);
        assertEquals("The API returned errors with HTTP 200", mapError.getMessage());
        assertTrue(mapError.getErrors().isEmpty());

        JsonNode markerResult = async
            ? transport.requestAsync(Request.get("/err-marker").expect("contact").build())
                .get(5, TimeUnit.SECONDS)
            : transport.request(Request.get("/err-marker").expect("contact").build());
        assertEquals(5, markerResult.get("contact").get("id").asInt());
        assertEquals("ignored", markerResult.get("errors").get(0).asText());

        for (String path : List.of(
            "/err-empty-array", "/err-empty-map", "/err-blank", "/err-number-value")) {
          JsonNode returned = async
              ? transport.requestAsync(Request.get(path).expect("contact").build())
                  .get(5, TimeUnit.SECONDS)
              : transport.request(Request.get(path).expect("contact").build());
          assertTrue(returned.isObject(), path);
          assertTrue(returned.has("errors"), path);
        }

        JsonNode noMarker = async
            ? transport.requestAsync(Request.get("/err-no-marker").build())
                .get(5, TimeUnit.SECONDS)
            : transport.request(Request.get("/err-no-marker").build());
        assertEquals("x", noMarker.get("errors").get(0).asText());

        JsonNode nonObject = async
            ? transport.requestAsync(Request.get("/err-non-object").expect("contact").build())
                .get(5, TimeUnit.SECONDS)
            : transport.request(Request.get("/err-non-object").expect("contact").build());
        assertTrue(nonObject.isArray());
        assertEquals(1, nonObject.get(0).asInt());

        assertTrue(pause.delays.isEmpty());
      }
    }
    server.verify(2, getRequestedFor(urlEqualTo("/err-string")));
    server.verify(2, getRequestedFor(urlEqualTo("/err-no-marker")));
  }

  @Tag("CORE-055")
  @Tag("CORE-052")
  @Test
  void invalidUtf8InErrorBodiesAndDirectApiErrorConstruction() throws Exception {
    byte[] prefix = "{\"errors\":[{\"code\":\"x\",\"message\":\"bad ".getBytes(StandardCharsets.UTF_8);
    byte[] suffix = "\"}]}".getBytes(StandardCharsets.UTF_8);
    byte[] raw = new byte[prefix.length + 1 + suffix.length];
    System.arraycopy(prefix, 0, raw, 0, prefix.length);
    raw[prefix.length] = (byte) 0xFF;
    System.arraycopy(suffix, 0, raw, prefix.length + 1, suffix.length);
    server.stubFor(get(urlEqualTo("/bad-utf8"))
        .willReturn(aResponse().withStatus(422).withBody(raw)));

    try (Transport transport = TestSupport.transport(
        TestSupport.config(server.baseUrl(), 0), new TestSupport.RecordingPause())) {
      ApiError error = assertThrows(
          UnprocessableEntityError.class,
          () -> transport.request(Request.get("/bad-utf8").build()));
      assertTrue(error.getMessage().contains("bad "));
      assertTrue(error.getMessage().indexOf('\uFFFD') >= 0);
      assertEquals("x", error.getCode());
    }

    ObjectNode object = JsonNodeFactory.instance.objectNode();
    object.put("code", "x");
    List<JsonNode> rawErrors = new ArrayList<>();
    rawErrors.add(null);
    rawErrors.add(IntNode.valueOf(5));
    rawErrors.add(object);
    Map<String, List<String>> headers = new LinkedHashMap<>();
    headers.put("X-Multi", List.of("a", "b"));
    headers.put("x-multi", List.of("c"));
    ApiError direct = new ApiError("failed", 400, headers, "body", rawErrors, "x");
    assertEquals(List.of("a", "b", "c"), direct.getHeaders().get("x-multi"));
    assertEquals(1, direct.getErrors().size());
    assertEquals("x", direct.getErrors().get(0).get("code").asText());
    assertFalse(direct.getHeaders().containsKey("X-Multi"));

    ApiError minimal = new ApiError("failed");
    assertNull(minimal.getStatus());
    assertTrue(minimal.getHeaders().isEmpty());
    assertNull(minimal.getBody());
    assertTrue(minimal.getErrors().isEmpty());
    assertNull(minimal.getCode());
  }

  @Tag("CORE-060")
  @Tag("CORE-059")
  @Test
  void rateLimitErrorExposesLimitAndResetMetadata() throws Exception {
    server.stubFor(get(urlEqualTo("/limit"))
        .willReturn(aResponse().withStatus(429)
            .withHeader("X-RateLimit-Limit", "100")
            .withHeader("X-RateLimit-Reset", "1800000000")
            .withBody("")));
    server.stubFor(get(urlEqualTo("/limit-invalid"))
        .willReturn(aResponse().withStatus(429)
            .withHeader("X-RateLimit-Limit", "nope")
            .withHeader("X-RateLimit-Reset", "soon")
            .withBody("")));
    server.stubFor(get(urlEqualTo("/limit-missing"))
        .willReturn(aResponse().withStatus(429).withBody("")));

    try (Transport transport = TestSupport.transport(
        TestSupport.config(server.baseUrl(), 0), new TestSupport.RecordingPause())) {
      RateLimitError limited = assertThrows(
          RateLimitError.class, () -> transport.request(Request.get("/limit").build()));
      assertEquals(Long.valueOf(100), limited.getLimit());
      assertEquals(Instant.ofEpochSecond(1_800_000_000L), limited.getResetAt());

      RateLimitError invalid = assertThrows(
          RateLimitError.class, () -> transport.request(Request.get("/limit-invalid").build()));
      assertNull(invalid.getLimit());
      assertNull(invalid.getResetAt());

      RateLimitError missing = assertThrows(
          RateLimitError.class, () -> transport.request(Request.get("/limit-missing").build()));
      assertNull(missing.getLimit());
      assertNull(missing.getResetAt());
    }
  }

  @Test
  void connectionErrorMessageIncludesCauseClassAndMessageWithoutLeakingToken() {
    java.io.IOException cause = new java.io.IOException("connection reset");
    ConnectionError error = new ConnectionError(cause);
    assertTrue(error.getMessage().startsWith(java.io.IOException.class.getName() + ": connection reset"));
    assertEquals(cause, error.getCause());
  }
}
