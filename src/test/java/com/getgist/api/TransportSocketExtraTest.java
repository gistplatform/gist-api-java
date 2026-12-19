package com.getgist.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.core.WireMockConfiguration;
import java.net.ConnectException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.SocketTimeoutException;
import java.time.Duration;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import javax.net.ssl.SSLHandshakeException;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

/** Additional socket-boundary coverage for the real Apache HttpClient 5 transport. */
@ExtendWith(ExecutedCaseTracker.class)
class TransportSocketExtraTest {

  private static Transport transport(
      ClientConfig config, TestSupport.RecordingPause pause) {
    return TestSupport.transport(config, pause);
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

  private static Throwable awaitFailure(Transport transport, Request request, boolean async)
      throws Exception {
    if (!async) {
      return assertThrows(Error.class, () -> transport.request(request));
    }
    CompletableFutureFailure failure = new CompletableFutureFailure(
        transport.requestAsync(request));
    return failure.awaitError();
  }

  /** Small helper to await a CompletableFuture exceptionally without losing the cause. */
  private static final class CompletableFutureFailure {
    private final java.util.concurrent.CompletableFuture<JsonNode> future;

    CompletableFutureFailure(java.util.concurrent.CompletableFuture<JsonNode> future) {
      this.future = future;
    }

    Throwable awaitError() throws Exception {
      try {
        future.get(5, TimeUnit.SECONDS);
        throw new AssertionError("Expected async request to fail");
      } catch (ExecutionException e) {
        return e.getCause();
      }
    }
  }

  @Test
  void patchLostResponseMakesExactlyOneConnectionForBothModes() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      TestSupport.RecordingPause pause = new TestSupport.RecordingPause();
      try (LocalHttpFixture server = LocalHttpFixture.closeWithoutResponse()) {
        ClientConfig config = TestSupport.config(
            "t", server.baseUrl(), Duration.ofSeconds(1), Duration.ofSeconds(1), 2);
        try (Transport transport = transport(config, pause)) {
          Throwable thrown = awaitFailure(
              transport,
              Request.patch("/contacts/7", TestSupport.map("name", "Ada")).build(),
              async);
          assertInstanceOf(ConnectionError.class, thrown);
          assertNotNull(thrown.getCause());
          assertEquals(1, server.connectionCount(), "Lost PATCH response must not be replayed");
          assertEquals(1, server.requests().size());
          String received = server.requests().get(0);
          assertTrue(received.startsWith("PATCH /contacts/7 "));
          assertTrue(received.endsWith("{\"name\":\"Ada\"}"));
          assertTrue(pause.delays.isEmpty());
        }
      }
    }
  }

  @Test
  void asyncLostDeleteAndGetCountsAreExact() throws Exception {
    TestSupport.RecordingPause deletePause = new TestSupport.RecordingPause();
    try (LocalHttpFixture server = LocalHttpFixture.closeWithoutResponse()) {
      ClientConfig config = TestSupport.config(
          "t", server.baseUrl(), Duration.ofSeconds(1), Duration.ofSeconds(1), 2);
      try (Transport transport = transport(config, deletePause)) {
        Throwable thrown = awaitFailure(
            transport, Request.delete("/contacts/1").build(), true);
        assertInstanceOf(ConnectionError.class, thrown);
        assertEquals(1, server.connectionCount());
        assertTrue(deletePause.delays.isEmpty());
      }
    }

    for (int retries : new int[] {0, 2}) {
      TestSupport.RecordingPause pause = new TestSupport.RecordingPause();
      try (LocalHttpFixture server = LocalHttpFixture.closeWithoutResponse()) {
        ClientConfig config = TestSupport.config(
            "t", server.baseUrl(), Duration.ofSeconds(1), Duration.ofSeconds(1), retries);
        try (Transport transport = transport(config, pause)) {
          Throwable thrown = awaitFailure(transport, Request.get("/teams").build(), true);
          assertInstanceOf(ConnectionError.class, thrown);
          assertEquals(retries + 1, server.connectionCount());
          assertEquals(retries, pause.delays.size());
        }
      }
    }
  }

  @Test
  void asyncStalledBodyHonorsReadTimeout() throws Exception {
    TestSupport.RecordingPause pause = new TestSupport.RecordingPause();
    try (LocalHttpFixture server = LocalHttpFixture.stallBody("{\"teams\":[]}")) {
      ClientConfig config = TestSupport.config(
          "t", server.baseUrl(), Duration.ofSeconds(2), Duration.ofMillis(200), 0);
      try (Transport transport = transport(config, pause)) {
        long started = System.nanoTime();
        Throwable thrown = awaitFailure(
            transport, Request.get("/stalled-body").build(), true);
        long elapsedMillis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started);

        assertInstanceOf(ConnectionError.class, thrown);
        assertTrue(hasCause(thrown, SocketTimeoutException.class));
        assertTrue(elapsedMillis < 1500, "Stalled body took " + elapsedMillis + "ms");
        assertEquals(1, server.connectionCount());
        assertTrue(pause.delays.isEmpty());
      }
    }
  }

  @Test
  void readTimeoutIsSeparateFromShortOpenTimeout() throws Exception {
    TestSupport.RecordingPause pause = new TestSupport.RecordingPause();
    try (LocalHttpFixture server = LocalHttpFixture.stallHeaders()) {
      ClientConfig config = TestSupport.config(
          "t", server.baseUrl(), Duration.ofMillis(50), Duration.ofMillis(250), 0);
      try (Transport transport = transport(config, pause)) {
        long started = System.nanoTime();
        Throwable thrown = assertThrows(
            ConnectionError.class,
            () -> transport.request(Request.get("/stalled-headers").build()));
        long elapsedMillis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started);

        assertTrue(hasCause(thrown, SocketTimeoutException.class));
        assertTrue(
            elapsedMillis >= 150,
            "Read timeout fired too early (" + elapsedMillis + "ms); open timeout leaked");
        assertTrue(elapsedMillis < 1500, "Header timeout took " + elapsedMillis + "ms");
        assertEquals(1, server.connectionCount());
      }
    }
  }

  @Test
  void trickledResponseBodyResetsReadInactivityTimeout() throws Exception {
    TestSupport.RecordingPause pause = new TestSupport.RecordingPause();
    String body = "{\"ok\":true}";
    try (LocalHttpFixture server = LocalHttpFixture.trickleBody(body, 100)) {
      ClientConfig config = TestSupport.config(
          "t", server.baseUrl(), Duration.ofSeconds(1), Duration.ofMillis(250), 0);
      try (Transport transport = transport(config, pause)) {
        long started = System.nanoTime();
        java.util.concurrent.CompletableFuture<JsonNode> future =
            transport.requestAsync(Request.get("/trickle").build());
        JsonNode result = future.get(5, TimeUnit.SECONDS);
        long elapsedMillis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started);

        assertTrue(result.get("ok").asBoolean());
        assertTrue(elapsedMillis >= 800, "Expected slow trickled body, got " + elapsedMillis + "ms");
        assertEquals(1, server.connectionCount());
        assertTrue(pause.delays.isEmpty());
      }
    }
  }

  @Test
  void truncatedResponseRetriesGetOnly() throws Exception {
    TestSupport.RecordingPause getPause = new TestSupport.RecordingPause();
    try (LocalHttpFixture server = LocalHttpFixture.truncatedBody("x".repeat(100), "{\"teams\":[]}")) {
      ClientConfig config = TestSupport.config(
          "t", server.baseUrl(), Duration.ofSeconds(1), Duration.ofSeconds(1), 1);
      try (Transport transport = transport(config, getPause)) {
        Throwable thrown = awaitFailure(transport, Request.get("/teams").build(), true);
        assertInstanceOf(ConnectionError.class, thrown);
        assertNotNull(thrown.getCause());
        assertEquals(2, server.connectionCount());
        assertEquals(1, getPause.delays.size());
        assertEquals(Duration.ofMillis(500), getPause.delays.get(0));
      }
    }

    TestSupport.RecordingPause postPause = new TestSupport.RecordingPause();
    try (LocalHttpFixture server = LocalHttpFixture.truncatedBody("x".repeat(100), "{\"ok\":true}")) {
      ClientConfig config = TestSupport.config(
          "t", server.baseUrl(), Duration.ofSeconds(1), Duration.ofSeconds(1), 2);
      try (Transport transport = transport(config, postPause)) {
        Throwable thrown = awaitFailure(
            transport, Request.post("/contacts", TestSupport.map("email", "a@example.com")).build(), false);
        assertInstanceOf(ConnectionError.class, thrown);
        assertEquals(1, server.connectionCount());
        assertTrue(postPause.delays.isEmpty());
      }
    }
  }

  @Tag("CORE-118")
  @Test
  void untrustedServerCertificateIsNeverRetried() throws Exception {
    WireMockServer server = new WireMockServer(WireMockConfiguration.options()
        .bindAddress("127.0.0.1").dynamicHttpsPort().httpDisabled(true));
    server.start();
    try {
      for (boolean async : new boolean[] {false, true}) {
        TestSupport.RecordingPause pause = new TestSupport.RecordingPause();
        ClientConfig config = TestSupport.config(
            "t", "https://127.0.0.1:" + server.httpsPort(),
            Duration.ofSeconds(3), Duration.ofSeconds(3), 2);
        try (Transport transport = transport(config, pause)) {
          Throwable failure = awaitFailure(transport, Request.get("/teams").build(), async);
          assertInstanceOf(ConnectionError.class, failure);
          assertTrue(hasCause(failure, SSLHandshakeException.class));
          assertTrue(hasCause(failure, java.security.cert.CertificateException.class));
          assertTrue(pause.delays.isEmpty());
        }
      }
      assertTrue(server.getAllServeEvents().isEmpty());
    } finally {
      server.stop();
    }
  }

  @Tag("CORE-118")
  @Test
  void tlsRefusalIsNeverRetriedForGet() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      TestSupport.RecordingPause plainPause = new TestSupport.RecordingPause();
      try (LocalHttpFixture server = LocalHttpFixture.tlsPlainResponse()) {
        ClientConfig config = TestSupport.config(
            "t", server.httpsBaseUrl(), Duration.ofSeconds(1), Duration.ofSeconds(1), 2);
        try (Transport transport = transport(config, plainPause)) {
          Throwable thrown = awaitFailure(transport, Request.get("/teams").build(), async);
          assertInstanceOf(ConnectionError.class, thrown);
          assertTrue(
              hasCause(thrown, SSLHandshakeException.class),
              "Expected TLS handshake cause, got " + thrown.getCause());
          assertEquals(1, server.connectionCount(), "TLS refusal must not retry");
          assertTrue(plainPause.delays.isEmpty());
        }
      }

      TestSupport.RecordingPause closePause = new TestSupport.RecordingPause();
      try (LocalHttpFixture server = LocalHttpFixture.tlsClose()) {
        ClientConfig config = TestSupport.config(
            "t", server.httpsBaseUrl(), Duration.ofSeconds(1), Duration.ofSeconds(1), 2);
        try (Transport transport = transport(config, closePause)) {
          Throwable thrown = awaitFailure(transport, Request.get("/teams").build(), async);
          assertInstanceOf(ConnectionError.class, thrown);
          assertTrue(
              hasCause(thrown, SSLHandshakeException.class),
              "Expected TLS handshake cause, got " + thrown.getCause());
          assertEquals(1, server.connectionCount(), "TLS refusal must not retry");
          assertTrue(closePause.delays.isEmpty());
        }
      }
    }
  }

  @Test
  void tlsConnectionRefusedStillRetriesPreConnectFailuresOnPost() throws Exception {
    int closedPort;
    try (ServerSocket socket = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))) {
      closedPort = socket.getLocalPort();
    }
    String baseUrl = "https://127.0.0.1:" + closedPort;

    for (boolean async : new boolean[] {false, true}) {
      TestSupport.RecordingPause pause = new TestSupport.RecordingPause();
      ClientConfig config = TestSupport.config(
          "t", baseUrl, Duration.ofSeconds(1), Duration.ofSeconds(1), 2);
      try (Transport transport = transport(config, pause)) {
        Throwable thrown = awaitFailure(
            transport,
            Request.post("/contacts", TestSupport.map("email", "a@example.com")).build(),
            async);
        assertInstanceOf(ConnectionError.class, thrown);
        assertTrue(
            hasCause(thrown, ConnectException.class),
            "Expected ConnectException cause, got " + thrown.getCause());
        assertEquals(2, pause.delays.size());
        assertEquals(Duration.ofMillis(500), pause.delays.get(0));
        assertEquals(Duration.ofMillis(1000), pause.delays.get(1));
      }
    }
  }

  @Test
  void connectionRefusedRetriesPreConnectFailuresOnPost() throws Exception {
    int closedPort;
    try (ServerSocket socket = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))) {
      closedPort = socket.getLocalPort();
    }
    String baseUrl = "http://127.0.0.1:" + closedPort;

    for (boolean async : new boolean[] {false, true}) {
      TestSupport.RecordingPause pause = new TestSupport.RecordingPause();
      ClientConfig config = TestSupport.config(
          "t", baseUrl, Duration.ofSeconds(1), Duration.ofSeconds(1), 2);
      try (Transport transport = transport(config, pause)) {
        Throwable thrown = awaitFailure(
            transport,
            Request.post("/contacts", TestSupport.map("email", "a@example.com")).build(),
            async);
        assertInstanceOf(ConnectionError.class, thrown);
        assertTrue(
            hasCause(thrown, ConnectException.class),
            "Expected ConnectException cause, got " + thrown.getCause());
        assertEquals(2, pause.delays.size());
        assertEquals(Duration.ofMillis(500), pause.delays.get(0));
        assertEquals(Duration.ofMillis(1000), pause.delays.get(1));
      }
    }
  }
}
