package com.getgist.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import java.net.SocketTimeoutException;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.TestMethodOrder;
import org.junit.jupiter.api.extension.ExtendWith;

/**
 * Socket-level contract tests for the real SDK transport, adapted from the JDK HttpClient
 * reproducers. They assert exact wire connection counts and independent connect/read timeouts.
 */
@TestMethodOrder(MethodOrderer.MethodName.class)
@ExtendWith(ExecutedCaseTracker.class)
class TransportSocketTest {

  private static final class RecordingPause implements Transport.Pause {
    final List<Duration> delays = new ArrayList<>();
    boolean inline = true;
    final List<Runnable> queued = new ArrayList<>();

    @Override
    public Handle schedule(Duration delay, Runnable task) {
      delays.add(delay);
      if (inline) {
        task.run();
      } else {
        queued.add(task);
      }
      return () -> {
      };
    }
  }

  private static Transport transport(
      LocalHttpFixture server,
      Duration openTimeout,
      Duration readTimeout,
      int maxRetries,
      RecordingPause pause) {
    ClientConfig config = new ClientConfig(
        "t",
        server.baseUrl(),
        openTimeout,
        readTimeout,
        maxRetries);
    return new Transport(config, new Transport.Hooks(Clock.systemUTC(), () -> 0.0, pause));
  }

  private static void assertConnectionErrorWithTimeout(Throwable thrown) {
    ConnectionError error = assertInstanceOf(ConnectionError.class, thrown);
    assertNotNull(error.getCause(), "ConnectionError must retain its cause");
    assertTrue(
        hasCause(error, SocketTimeoutException.class),
        "Expected a SocketTimeoutException cause, got " + error.getCause());
  }

  private static boolean hasCause(Throwable error, Class<? extends Throwable> type) {
    Throwable current = error;
    while (current != null) {
      if (type.isInstance(current)) {
        return true;
      }
      current = current.getCause();
    }
    return false;
  }

  @Test
  void connectTimeoutDoesNotAbortEstablishedResponseRead() throws Exception {
    RecordingPause pause = new RecordingPause();
    try (LocalHttpFixture server = LocalHttpFixture.respondAfterDelay(250, "{\"ok\":true}")) {
      try (Transport transport = transport(
          server, Duration.ofMillis(50), Duration.ofSeconds(2), 2, pause)) {
        JsonNode result = transport.request(Request.get("/slow").expect("ok").build());

        assertTrue(result.get("ok").isBoolean());
        assertTrue(result.get("ok").asBoolean());
        assertEquals(1, server.connectionCount());
        assertTrue(pause.delays.isEmpty());
      }
    }
  }

  @Tag("CORE-131")
  @Test
  void deleteLostResponseMakesExactlyOneConnection() throws Exception {
    RecordingPause pause = new RecordingPause();
    try (LocalHttpFixture server = LocalHttpFixture.closeWithoutResponse()) {
      try (Transport transport = transport(
          server, Duration.ofSeconds(1), Duration.ofSeconds(1), 0, pause)) {
        ConnectionError error = assertThrows(
            ConnectionError.class,
            () -> transport.request(Request.delete("/contacts/1").build()));

        assertNotNull(error.getCause());
        assertEquals(1, server.connectionCount(), "Lost DELETE response must not be replayed");
        assertEquals(1, server.requests().size());
        assertTrue(server.requests().get(0).startsWith("DELETE /contacts/1 "));
        assertTrue(pause.delays.isEmpty());
      }
    }
  }

  @Test
  void getLostResponseWithZeroRetriesMakesExactlyOneConnection() throws Exception {
    RecordingPause pause = new RecordingPause();
    try (LocalHttpFixture server = LocalHttpFixture.closeWithoutResponse()) {
      try (Transport transport = transport(
          server, Duration.ofSeconds(1), Duration.ofSeconds(1), 0, pause)) {
        assertThrows(
            ConnectionError.class,
            () -> transport.request(Request.get("/teams").build()));

        assertEquals(
            1,
            server.connectionCount(),
            "maxRetries=0 requires exactly one GET connection, server saw "
                + server.requests());
        assertEquals(1, server.requests().size());
        assertTrue(pause.delays.isEmpty());
      }
    }
  }

  @Tag("CORE-132")
  @Test
  void getLostResponseWithTwoRetriesMakesExactlyThreeConnections() throws Exception {
    RecordingPause pause = new RecordingPause();
    try (LocalHttpFixture server = LocalHttpFixture.closeWithoutResponse()) {
      try (Transport transport = transport(
          server, Duration.ofSeconds(1), Duration.ofSeconds(1), 2, pause)) {
        assertThrows(
            ConnectionError.class,
            () -> transport.request(Request.get("/teams").build()));

        assertEquals(
            3,
            server.connectionCount(),
            "maxRetries=2 requires exactly three GET connections, server saw "
                + server.requests());
        assertEquals(2, pause.delays.size());
        assertEquals(Duration.ofMillis(500), pause.delays.get(0));
        assertEquals(Duration.ofMillis(1000), pause.delays.get(1));
      }
    }
  }

  @Tag("CORE-120")
  @Test
  void postLostResponseMakesExactlyOneConnectionEvenWithRetriesConfigured() throws Exception {
    RecordingPause pause = new RecordingPause();
    try (LocalHttpFixture server = LocalHttpFixture.closeWithoutResponse()) {
      try (Transport transport = transport(
          server, Duration.ofSeconds(1), Duration.ofSeconds(1), 2, pause)) {
        java.util.Map<String, Object> body = new java.util.LinkedHashMap<>();
        body.put("email", "a@example.com");

        assertThrows(
            ConnectionError.class,
            () -> transport.request(Request.post("/contacts", body).build()));

        assertEquals(1, server.connectionCount(), "Lost POST response must not be replayed");
        assertEquals(1, server.requests().size());
        String received = server.requests().get(0);
        assertTrue(received.startsWith("POST /contacts "));
        assertTrue(received.endsWith("{\"email\":\"a@example.com\"}"));
        assertTrue(pause.delays.isEmpty());
      }
    }
  }

  @Test
  void requestTimeoutFiresWhileWaitingForResponseHeaders() throws Exception {
    RecordingPause pause = new RecordingPause();
    try (LocalHttpFixture server = LocalHttpFixture.stallHeaders()) {
      try (Transport transport = transport(
          server, Duration.ofSeconds(2), Duration.ofMillis(200), 0, pause)) {
        long started = System.nanoTime();
        Throwable thrown = assertThrows(
            ConnectionError.class,
            () -> transport.request(Request.get("/stalled-headers").build()));

        long elapsedMillis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started);
        assertConnectionErrorWithTimeout(thrown);
        assertTrue(elapsedMillis < 1500, "Header timeout took " + elapsedMillis + "ms");
        assertEquals(1, server.connectionCount());
        assertTrue(pause.delays.isEmpty());
      }
    }
  }

  @Test
  void stalledResponseBodyMustHonorReadTimeout() throws Exception {
    RecordingPause pause = new RecordingPause();
    try (LocalHttpFixture server = LocalHttpFixture.stallBody("{\"teams\":[]}")) {
      try (Transport transport = transport(
          server, Duration.ofSeconds(2), Duration.ofMillis(200), 0, pause)) {
        long started = System.nanoTime();
        Throwable thrown = assertThrows(
            ConnectionError.class,
            () -> transport.request(Request.get("/stalled-body").build()));

        long elapsedMillis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started);
        assertConnectionErrorWithTimeout(thrown);
        assertTrue(
            elapsedMillis < 1500,
            "Stalled response body took " + elapsedMillis
                + "ms with a 200ms read timeout; request deadline is not a read timeout");
        assertEquals(1, server.connectionCount());
        assertTrue(pause.delays.isEmpty());
      }
    }
  }
}
