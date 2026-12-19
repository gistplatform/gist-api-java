package com.getgist.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import org.junit.jupiter.api.function.Executable;

/** Shared assertions for the ecommerce resource contract tests. */
abstract class EcommerceBaseTest {
  private static final ObjectMapper MAPPER = new ObjectMapper();

  static GistClient client(String baseUrl) {
    return GistClient.builder()
        .accessToken("tok")
        .baseUrl(baseUrl)
        .openTimeout(Duration.ofSeconds(2))
        .readTimeout(Duration.ofSeconds(2))
        .maxRetries(0)
        .build();
  }

  static <T> T call(
      boolean async, Callable<T> sync, Supplier<CompletableFuture<T>> asyncCall) throws Exception {
    return async ? asyncCall.get().get(5, TimeUnit.SECONDS) : sync.call();
  }

  static Throwable asyncFailure(CompletableFuture<?> future) throws Exception {
    try {
      future.get(5, TimeUnit.SECONDS);
      throw new AssertionError("Expected async failure");
    } catch (ExecutionException e) {
      return e.getCause();
    }
  }

  static void assertLocalFailure(
      boolean async,
      String expectedMessage,
      Executable sync,
      Supplier<CompletableFuture<?>> asyncCall)
      throws Exception {
    if (!async) {
      IllegalArgumentException error = assertThrows(IllegalArgumentException.class, sync);
      assertEquals(expectedMessage, error.getMessage());
    } else {
      IllegalArgumentException error =
          assertInstanceOf(IllegalArgumentException.class, asyncFailure(asyncCall.get()));
      assertEquals(expectedMessage, error.getMessage());
    }
  }

  static void assertUnprocessable(
      boolean async,
      Executable sync,
      Supplier<CompletableFuture<JsonNode>> asyncCall)
      throws Exception {
    UnprocessableEntityError error;
    if (!async) {
      error = assertThrows(UnprocessableEntityError.class, sync);
    } else {
      error = assertInstanceOf(UnprocessableEntityError.class, asyncFailure(asyncCall.get()));
    }
    assertEquals(Integer.valueOf(200), error.getStatus());
    assertEquals("x", error.getMessage());
    assertEquals("{\"errors\":[\"x\"]}", error.getBody());
    assertTrue(error.getErrors().isEmpty());
  }

  static void assertJsonEquals(String expected, JsonNode actual) throws Exception {
    assertEquals(Json.parse(expected), actual);
  }

  static JsonNode snapshot(Object value) {
    return MAPPER.valueToTree(value);
  }

  static void assertNoRequests(ScriptedHttpFixture fixture) {
    assertEquals(0, fixture.requests().size());
    assertEquals(0, fixture.connectionCount());
  }

  static void assertRequest(
      ScriptedHttpFixture fixture, String expectedLine, String expectedBody, boolean jsonBody) {
    List<String> requests = fixture.requests();
    assertEquals(1, requests.size(), "expected one request");
    String raw = requests.get(0);
    int split = raw.indexOf("\r\n\r\n");
    assertTrue(split >= 0, "request headers missing");
    String head = raw.substring(0, split);
    String actualBody = raw.substring(split + 4);
    String[] lines = head.split("\r\n");
    assertEquals(expectedLine, lines[0]);
    int authorization = 0;
    int accept = 0;
    int contentType = 0;
    for (String header : lines) {
      if ("Authorization: Bearer tok".equals(header)) {
        authorization++;
      } else if ("Accept: application/json".equals(header)) {
        accept++;
      } else if (header.toLowerCase(Locale.ROOT).startsWith("content-type:")) {
        contentType++;
        assertEquals("Content-Type: application/json", header);
      }
    }
    assertEquals(1, authorization, "single bearer authorization header");
    assertEquals(1, accept, "JSON accept header");
    if (jsonBody) {
      assertEquals(1, contentType, "JSON content type");
      assertEquals(expectedBody, actualBody);
    } else {
      assertEquals(0, contentType, "bodyless request must omit content type");
      assertEquals("", actualBody);
    }
  }
}
