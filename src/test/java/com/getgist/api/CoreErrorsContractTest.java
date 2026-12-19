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
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

/** Exact error-contract cases not fully asserted by the foundation transport tests. */
@ExtendWith(ExecutedCaseTracker.class)
class CoreErrorsContractTest {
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

  private static Throwable callFailure(String path, boolean async) throws Exception {
    TestSupport.RecordingPause pause = new TestSupport.RecordingPause();
    try (Transport transport = TestSupport.transport(
        TestSupport.config(server.baseUrl(), 0), pause)) {
      Request request = Request.get(path).build();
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
  }

  @Test
  @Tag("CORE-041")
  void errorClassesFormExpectedHierarchy() {
    assertTrue(RuntimeException.class.isAssignableFrom(Error.class));
    assertTrue(Error.class.isAssignableFrom(ConnectionError.class));
    assertTrue(Error.class.isAssignableFrom(ApiError.class));
    assertTrue(ApiError.class.isAssignableFrom(BadRequestError.class));
    assertTrue(ApiError.class.isAssignableFrom(AuthenticationError.class));
    assertTrue(ApiError.class.isAssignableFrom(PermissionError.class));
    assertTrue(ApiError.class.isAssignableFrom(NotFoundError.class));
    assertTrue(ApiError.class.isAssignableFrom(UnprocessableEntityError.class));
    assertTrue(ApiError.class.isAssignableFrom(RateLimitError.class));
    assertTrue(ApiError.class.isAssignableFrom(ServerError.class));
  }

  @Test
  @Tag("CORE-044")
  void errorParserExtractsErrorsCodeMessageAndLowercaseHeaders() throws Exception {
    String body = "{\"errors\":[{\"code\":\"validation_error\",\"message\":\"Email is invalid\","
        + "\"field\":\"email\",\"value\":\"bad\"}]}";
    server.stubFor(get(urlEqualTo("/core44"))
        .willReturn(aResponse().withStatus(400)
            .withHeader("X-Request-Id", "req-123")
            .withBody(body)));
    for (boolean async : new boolean[] {false, true}) {
      BadRequestError error =
          assertInstanceOf(BadRequestError.class, callFailure("/core44", async));
      assertEquals(Integer.valueOf(400), error.getStatus());
      assertEquals(body, error.getBody());
      assertEquals("validation_error", error.getCode());
      assertEquals("Email is invalid", error.getMessage());
      assertEquals(Arrays.asList("req-123"), error.getHeaders().get("x-request-id"));
      assertFalse(error.getHeaders().containsKey("X-Request-Id"));
      assertEquals(1, error.getErrors().size());
      JsonNode entry = error.getErrors().get(0);
      assertEquals("email", entry.get("field").asText());
      assertEquals("bad", entry.get("value").asText());
      assertEquals("validation_error", entry.get("code").asText());
      assertEquals("Email is invalid", entry.get("message").asText());
    }
    server.verify(2, getRequestedFor(urlEqualTo("/core44")));
  }

  @Test
  @Tag("CORE-049")
  void nonJsonErrorBodyFallsBackToHttpStatusAndKeepsRawBody() throws Exception {
    String html = "<html><body>Bad gateway</body></html>";
    server.stubFor(get(urlEqualTo("/core49"))
        .willReturn(aResponse().withStatus(502).withBody(html)));
    for (boolean async : new boolean[] {false, true}) {
      ServerError error = assertInstanceOf(ServerError.class, callFailure("/core49", async));
      assertEquals("HTTP 502", error.getMessage());
      assertTrue(error.getErrors().isEmpty());
      assertEquals(html, error.getBody());
    }
    server.verify(2, getRequestedFor(urlEqualTo("/core49")));
  }

  @Test
  @Tag("CORE-051")
  void invalidUtf8InErrorMessageBodyIsScrubbed() throws Exception {
    byte[] prefix = "{\"message\":\"bad ".getBytes(StandardCharsets.UTF_8);
    byte[] suffix = "\"}".getBytes(StandardCharsets.UTF_8);
    byte[] raw = new byte[prefix.length + 1 + suffix.length];
    System.arraycopy(prefix, 0, raw, 0, prefix.length);
    raw[prefix.length] = (byte) 0xFF;
    System.arraycopy(suffix, 0, raw, prefix.length + 1, suffix.length);
    server.stubFor(get(urlEqualTo("/core51"))
        .willReturn(aResponse().withStatus(400).withBody(raw)));
    for (boolean async : new boolean[] {false, true}) {
      BadRequestError error =
          assertInstanceOf(BadRequestError.class, callFailure("/core51", async));
      assertTrue(error.getMessage().contains("\uFFFD"), error.getMessage());
      assertEquals(error.getMessage(), new String(
          error.getMessage().getBytes(StandardCharsets.UTF_8), StandardCharsets.UTF_8));
    }
    server.verify(2, getRequestedFor(urlEqualTo("/core51")));
  }

  @Test
  @Tag("CORE-052")
  void invalidUtf8InBinaryErrorBodyIsScrubbed() throws Exception {
    byte[] prefix = "{\"errors\":[{\"code\":\"x\",\"message\":\"bad ".getBytes(StandardCharsets.UTF_8);
    byte[] suffix = "\"}]}".getBytes(StandardCharsets.UTF_8);
    byte[] raw = new byte[prefix.length + 1 + suffix.length];
    System.arraycopy(prefix, 0, raw, 0, prefix.length);
    raw[prefix.length] = (byte) 0xFF;
    System.arraycopy(suffix, 0, raw, prefix.length + 1, suffix.length);
    server.stubFor(get(urlEqualTo("/core52"))
        .willReturn(aResponse().withStatus(422).withBody(raw)));
    for (boolean async : new boolean[] {false, true}) {
      UnprocessableEntityError error =
          assertInstanceOf(UnprocessableEntityError.class, callFailure("/core52", async));
      assertTrue(error.getMessage().contains("\uFFFD"), error.getMessage());
      assertTrue(error.getErrors().get(0).get("message").asText().contains("\uFFFD"));
      assertEquals(error.getErrors().get(0).get("message").asText(), new String(
          error.getErrors().get(0).get("message").asText().getBytes(StandardCharsets.UTF_8),
          StandardCharsets.UTF_8));
    }
    server.verify(2, getRequestedFor(urlEqualTo("/core52")));
  }

  @Test
  @Tag("CORE-053")
  void invalidUtf8InStringErrorsFieldIsScrubbed() throws Exception {
    byte[] prefix = "{\"errors\":\"".getBytes(StandardCharsets.UTF_8);
    byte[] suffix = " \"}".getBytes(StandardCharsets.UTF_8);
    byte[] raw = new byte[prefix.length + 1 + suffix.length];
    System.arraycopy(prefix, 0, raw, 0, prefix.length);
    raw[prefix.length] = (byte) 0xFF;
    System.arraycopy(suffix, 0, raw, prefix.length + 1, suffix.length);
    server.stubFor(get(urlEqualTo("/core53"))
        .willReturn(aResponse().withStatus(503).withBody(raw)));
    for (boolean async : new boolean[] {false, true}) {
      ServerError error = assertInstanceOf(ServerError.class, callFailure("/core53", async));
      assertTrue(error.getMessage().contains("\uFFFD"), error.getMessage());
    }
    server.verify(2, getRequestedFor(urlEqualTo("/core53")));
  }

  @Test
  @Tag("CORE-055")
  void directApiErrorConstructionStoresOnlyObjectErrorsEntries() {
    ObjectNode object = JsonNodeFactory.instance.objectNode();
    object.put("code", "x");
    List<JsonNode> rawErrors = new ArrayList<>();
    rawErrors.add(null);
    rawErrors.add(IntNode.valueOf(5));
    rawErrors.add(object);
    ApiError error = new ApiError("failed", 400, null, "body", rawErrors, "x");
    assertEquals(1, error.getErrors().size());
    assertEquals("x", error.getErrors().get(0).get("code").asText());
    assertTrue(error.getHeaders().isEmpty());
  }

  @Test
  @Tag("CORE-056")
  void http200ErrorBodyKeepsRealStatusAndHeaders() throws Exception {
    String body = "{\"errors\":[\"Failed to create article for en locale.\"]}";
    server.stubFor(get(urlEqualTo("/core56"))
        .willReturn(aResponse().withStatus(200)
            .withHeader("X-Id", "1")
            .withBody(body)));
    TestSupport.RecordingPause pause = new TestSupport.RecordingPause();
    try (Transport transport = TestSupport.transport(
        TestSupport.config(server.baseUrl(), 0), pause)) {
      Request request = Request.get("/core56").expect("contact").build();
      for (boolean async : new boolean[] {false, true}) {
        Throwable thrown;
        if (!async) {
          thrown = assertThrows(Error.class, () -> transport.request(request));
        } else {
          try {
            transport.requestAsync(request).get(5, TimeUnit.SECONDS);
            throw new AssertionError("Expected async failure");
          } catch (ExecutionException e) {
            thrown = e.getCause();
          }
        }
        UnprocessableEntityError error =
            assertInstanceOf(UnprocessableEntityError.class, thrown);
        assertEquals(Integer.valueOf(200), error.getStatus());
        assertEquals("Failed to create article for en locale.", error.getMessage());
        assertEquals(Arrays.asList("1"), error.getHeaders().get("x-id"));
      }
    }
    server.verify(2, getRequestedFor(urlEqualTo("/core56")));
  }

  @Test
  @Tag("CORE-057")
  void http200ErrorBodyFallsBackToGenericMessageWhenNoEntryHasText() throws Exception {
    server.stubFor(get(urlEqualTo("/core57"))
        .willReturn(aResponse().withStatus(200).withBody("{\"errors\":[422,\"\"]}")));
    TestSupport.RecordingPause pause = new TestSupport.RecordingPause();
    try (Transport transport = TestSupport.transport(
        TestSupport.config(server.baseUrl(), 0), pause)) {
      Request request = Request.get("/core57").expect("contact").build();
      for (boolean async : new boolean[] {false, true}) {
        Throwable thrown;
        if (!async) {
          thrown = assertThrows(Error.class, () -> transport.request(request));
        } else {
          try {
            transport.requestAsync(request).get(5, TimeUnit.SECONDS);
            throw new AssertionError("Expected async failure");
          } catch (ExecutionException e) {
            thrown = e.getCause();
          }
        }
        UnprocessableEntityError error =
            assertInstanceOf(UnprocessableEntityError.class, thrown);
        assertEquals("The API returned errors with HTTP 200", error.getMessage());
      }
    }
    server.verify(2, getRequestedFor(urlEqualTo("/core57")));
  }

  @Test
  @Tag("CORE-102")
  void notFoundErrorPreservesErrorsFieldsAndMessage() throws Exception {
    String body = "{\"errors\":[{\"code\":\"not_found\",\"message\":\"Team not found\","
        + "\"field\":null,\"value\":null}]}";
    server.stubFor(get(urlEqualTo("/core102"))
        .willReturn(aResponse().withStatus(404).withBody(body)));
    for (boolean async : new boolean[] {false, true}) {
      NotFoundError error = assertInstanceOf(NotFoundError.class, callFailure("/core102", async));
      assertEquals(Integer.valueOf(404), error.getStatus());
      assertEquals("not_found", error.getCode());
      assertEquals("Team not found", error.getMessage());
      assertEquals(1, error.getErrors().size());
      JsonNode entry = error.getErrors().get(0);
      assertTrue(entry.has("field"));
      assertTrue(entry.get("field").isNull());
      assertTrue(entry.has("value"));
      assertTrue(entry.get("value").isNull());
    }
    server.verify(2, getRequestedFor(urlEqualTo("/core102")));
  }
}
