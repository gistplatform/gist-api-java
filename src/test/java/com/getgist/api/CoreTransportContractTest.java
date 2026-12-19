package com.getgist.api;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.github.tomakehurst.wiremock.WireMockServer;
import java.net.ServerSocket;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

/** Transport-contract cases needing scripted sockets beyond the foundation suite. */
@ExtendWith(ExecutedCaseTracker.class)
class CoreTransportContractTest {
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

  private static JsonNode call(Transport transport, Request request, boolean async)
      throws Exception {
    return async
        ? transport.requestAsync(request).get(5, TimeUnit.SECONDS)
        : transport.request(request);
  }

  @Test
  @Tag("CORE-103")
  void foreignHostLinkIsRequestedAgainstBaseUrlOnly() throws Exception {
    server.stubFor(get(urlEqualTo("/teams?page=2"))
        .willReturn(aResponse().withStatus(200)
            .withBody("{\"teams\":[{\"id\":2}]}")));
    TestSupport.RecordingPause pause = new TestSupport.RecordingPause();
    try (Transport transport = TestSupport.transport(
        TestSupport.config(server.baseUrl(), 0), pause)) {
      Request template = Request.get("/teams").expect("teams").build();
      JsonNode syncResult = transport.followLink(
          template, "https://evil.example/teams?page=2");
      JsonNode asyncResult = transport.followLinkAsync(
          template, "https://evil.example/teams?page=2").get(5, TimeUnit.SECONDS);
      assertEquals(2, syncResult.get("teams").get(0).get("id").asInt());
      assertEquals(2, asyncResult.get("teams").get(0).get("id").asInt());
    }
    server.verify(2, getRequestedFor(urlEqualTo("/teams?page=2")));
  }

  @Test
  @Tag("CORE-115")
  void getRetriesReadTimeoutAndSucceeds() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      TestSupport.RecordingPause pause = new TestSupport.RecordingPause();
      try (ScriptedHttpFixture fixture = new ScriptedHttpFixture(
          ScriptedHttpFixture.stall(),
          ScriptedHttpFixture.respond(200, "{\"teams\":[]}"))) {
        ClientConfig config = TestSupport.config(
            "tok", fixture.baseUrl(), Duration.ofSeconds(1), Duration.ofMillis(150), 1);
        try (Transport transport = TestSupport.transport(config, pause)) {
          JsonNode result = call(transport, Request.get("/teams").expect("teams").build(), async);
          assertTrue(result.get("teams").isArray());
          assertEquals(0, result.get("teams").size());
        }
        assertEquals(2, fixture.connectionCount());
        assertEquals(2, fixture.requests().size());
        assertEquals(1, pause.delays.size());
        assertTrue(pause.delays.get(0).compareTo(Duration.ofMillis(500)) >= 0);
        assertTrue(pause.delays.get(0).compareTo(Duration.ofMillis(625)) <= 0);
      }
    }
  }

  @Test
  @Tag("CORE-116")
  void postRaisesConnectionErrorImmediatelyForReadTimeout() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      TestSupport.RecordingPause pause = new TestSupport.RecordingPause();
      try (ScriptedHttpFixture fixture = new ScriptedHttpFixture(ScriptedHttpFixture.stall())) {
        ClientConfig config = TestSupport.config(
            "tok", fixture.baseUrl(), Duration.ofSeconds(1), Duration.ofMillis(150), 2);
        try (Transport transport = TestSupport.transport(config, pause)) {
          Throwable thrown = callFailure(
              transport,
              Request.post("/contacts", TestSupport.map("email", "a@example.com")).build(),
              async);
          ConnectionError error = assertInstanceOf(ConnectionError.class, thrown);
          assertNotNull(error.getCause());
          assertTrue(hasCause(error, SocketTimeoutException.class), String.valueOf(error.getCause()));
          assertTrue(error.getMessage().startsWith(error.getCause().getClass().getName() + ":"));
          assertFalse(error.getMessage().contains("tok"));
          assertTrue(pause.delays.isEmpty());
        }
        assertEquals(1, fixture.connectionCount());
        assertEquals(1, fixture.requests().size());
        assertTrue(fixture.requests().get(0).startsWith("POST /contacts "));
      }
    }
  }

  private void assertPostRetriesPreConnectFailureThenSucceeds(boolean async) throws Exception {
    int port;
    try (ServerSocket probe = new ServerSocket(0, 1)) {
      port = probe.getLocalPort();
    }
    TestSupport.RecordingPause pause = new TestSupport.RecordingPause();
    pause.inline = false;
    ClientConfig config = TestSupport.config(
        "tok", "http://127.0.0.1:" + port, Duration.ofSeconds(1), Duration.ofSeconds(1), 1);
    AtomicReference<Throwable> syncFailure = new AtomicReference<>();
    Thread syncThread = null;
    JsonNode asyncResult = null;
    Throwable asyncFailure = null;
    try (Transport transport = TestSupport.transport(config, pause)) {
      CompletableFuture<JsonNode> pending = null;
      if (!async) {
        syncThread = new Thread(() -> {
          try {
            transport.request(Request.post("/contacts", TestSupport.map("email", "a@example.com")).build());
          } catch (Throwable thrown) {
            syncFailure.set(thrown);
          }
        });
        syncThread.start();
      } else {
        pending = transport.requestAsync(
            Request.post("/contacts", TestSupport.map("email", "a@example.com")).build());
      }
      assertTrue(pause.awaitScheduled(3, TimeUnit.SECONDS));
      try (ScriptedHttpFixture fixture = new ScriptedHttpFixture(
          port, ScriptedHttpFixture.respond(200, "{\"ok\":true}"))) {
        pause.runQueued();
        if (async) {
          try {
            asyncResult = pending.get(5, TimeUnit.SECONDS);
          } catch (ExecutionException e) {
            asyncFailure = e.getCause();
          }
        } else {
          syncThread.join(5000);
          assertFalse(syncThread.isAlive());
        }
        assertEquals(1, fixture.connectionCount());
        assertEquals(1, fixture.requests().size());
        assertTrue(fixture.requests().get(0).startsWith("POST /contacts "));
        assertTrue(fixture.requests().get(0).endsWith("{\"email\":\"a@example.com\"}"));
      }
      assertEquals(1, pause.delays.size());
      assertTrue(pause.delays.get(0).compareTo(Duration.ofMillis(500)) >= 0);
      assertTrue(pause.delays.get(0).compareTo(Duration.ofMillis(625)) <= 0);
    }
    if (async) {
      if (asyncFailure != null) {
        throw new AssertionError("Unexpected async failure", asyncFailure);
      }
      assertTrue(asyncResult.get("ok").asBoolean());
    } else {
      if (syncFailure.get() != null) {
        throw new AssertionError("Unexpected sync failure", syncFailure.get());
      }
    }
  }

  @Test
  @Tag("CORE-117")
  void postRetriesPreConnectFailureAndSucceeds() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      assertPostRetriesPreConnectFailureThenSucceeds(async);
    }
  }

  @Test
  @Tag("CORE-119")
  void postRetriesPreConnectHostFailureAndSucceeds() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      assertPostRetriesPreConnectFailureThenSucceeds(async);
    }
  }

  @Test
  @Tag("CORE-121")
  void malformedHttpResponseIsWrappedAsConnectionError() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      TestSupport.RecordingPause pause = new TestSupport.RecordingPause();
      try (ScriptedHttpFixture fixture = new ScriptedHttpFixture(
          ScriptedHttpFixture.raw("NOT AN HTTP RESPONSE\r\n\r\n"))) {
        ClientConfig config = TestSupport.config(
            "tok", fixture.baseUrl(), Duration.ofSeconds(1), Duration.ofSeconds(1), 2);
        try (Transport transport = TestSupport.transport(config, pause)) {
          Throwable thrown = callFailure(
              transport,
              Request.post("/contacts", TestSupport.map("email", "a@example.com")).build(),
              async);
          ConnectionError error = assertInstanceOf(ConnectionError.class, thrown);
          assertNotNull(error.getCause());
          assertFalse(error.getMessage().contains("tok"));
          assertTrue(pause.delays.isEmpty());
        }
        assertEquals(1, fixture.connectionCount());
        assertEquals(1, fixture.requests().size());
      }
    }
  }

  @Test
  @Tag("CORE-122")
  void decompressionErrorIsWrappedAsConnectionError() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      TestSupport.RecordingPause pause = new TestSupport.RecordingPause();
      byte[] invalidGzip = new byte[] {0x1f, (byte) 0x8b, 0x08, 0x00, 0x01, 0x02};
      try (ScriptedHttpFixture fixture = new ScriptedHttpFixture(
          ScriptedHttpFixture.respondBytes(
              200, invalidGzip, Map.of("Content-Encoding", "gzip")))) {
        ClientConfig config = TestSupport.config(
            "tok", fixture.baseUrl(), Duration.ofSeconds(1), Duration.ofSeconds(1), 2);
        try (Transport transport = TestSupport.transport(config, pause)) {
          Throwable thrown = callFailure(
              transport,
              Request.post("/contacts", TestSupport.map("email", "a@example.com")).build(),
              async);
          ConnectionError error = assertInstanceOf(ConnectionError.class, thrown);
          assertNotNull(error.getCause());
          assertTrue(pause.delays.isEmpty());
        }
        assertEquals(1, fixture.connectionCount());
        assertEquals(1, fixture.requests().size());
      }
    }
  }

  @Test
  @Tag("CORE-124")
  void responseIsRetainedWhenServerClosesConnection() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      TestSupport.RecordingPause pause = new TestSupport.RecordingPause();
      try (ScriptedHttpFixture fixture = new ScriptedHttpFixture(
          ScriptedHttpFixture.respond(201, "{\"contact\":{\"id\":1}}"))) {
        ClientConfig config = TestSupport.config(
            "tok", fixture.baseUrl(), Duration.ofSeconds(1), Duration.ofSeconds(1), 0);
        try (Transport transport = TestSupport.transport(config, pause)) {
          JsonNode result = call(
              transport,
              Request.post("/contacts", TestSupport.map("email", "a@example.com"))
                  .expect("contact")
                  .build(),
              async);
          assertEquals(1, result.get("contact").get("id").asInt());
        }
        assertEquals(1, fixture.connectionCount());
      }
    }
  }

  private void assertRepeatedReadTimeoutRetries() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      TestSupport.RecordingPause pause = new TestSupport.RecordingPause();
      try (ScriptedHttpFixture fixture = new ScriptedHttpFixture(
          ScriptedHttpFixture.stall(),
          ScriptedHttpFixture.stall(),
          ScriptedHttpFixture.stall())) {
        ClientConfig config = TestSupport.config(
            "tok", fixture.baseUrl(), Duration.ofSeconds(1), Duration.ofMillis(150), 2);
        try (Transport transport = TestSupport.transport(config, pause)) {
          Throwable thrown = callFailure(
              transport, Request.get("/teams").expect("teams").build(), async);
          ConnectionError error = assertInstanceOf(ConnectionError.class, thrown);
          assertNotNull(error.getCause());
          assertTrue(hasCause(error, SocketTimeoutException.class), String.valueOf(error.getCause()));
          assertFalse(error.getMessage().contains("tok"));
        }
        assertEquals(3, fixture.connectionCount());
        assertEquals(3, fixture.requests().size());
        assertEquals(2, pause.delays.size());
        assertEquals(Duration.ofMillis(500), pause.delays.get(0));
        assertEquals(Duration.ofMillis(1000), pause.delays.get(1));
      }
    }
  }

  @Test
  @Tag("CORE-128")
  void exhaustedRetriesWrapLastNetworkError() throws Exception {
    assertRepeatedReadTimeoutRetries();
  }

  @Test
  @Tag("CORE-130")
  void timeoutIsWrappedAsConnectionErrorWithCause() throws Exception {
    assertRepeatedReadTimeoutRetries();
  }

  @Test
  @Tag("CORE-125")
  void getRetriesPostConnectFailureAndSucceeds() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      TestSupport.RecordingPause pause = new TestSupport.RecordingPause();
      try (ScriptedHttpFixture fixture = new ScriptedHttpFixture(
          ScriptedHttpFixture.raw(
              "HTTP/1.1 200 OK\r\nContent-Length: 20\r\nConnection: close\r\n\r\n{\"teams\":"),
          ScriptedHttpFixture.respond(200, "{\"teams\":[]}"))) {
        ClientConfig config = TestSupport.config(
            "tok", fixture.baseUrl(), Duration.ofSeconds(1), Duration.ofSeconds(1), 1);
        try (Transport transport = TestSupport.transport(config, pause)) {
          JsonNode result = call(transport, Request.get("/teams").expect("teams").build(), async);
          assertEquals(0, result.get("teams").size());
        }
        assertEquals(2, fixture.connectionCount());
        assertEquals(2, fixture.requests().size());
        assertEquals(1, pause.delays.size());
        assertTrue(pause.delays.get(0).compareTo(Duration.ofMillis(500)) >= 0);
        assertTrue(pause.delays.get(0).compareTo(Duration.ofMillis(625)) <= 0);
      }
    }
  }

  @Test
  @Tag("CORE-132")
  void publicClientListRetriesClosedConnectionExactlyMaxRetriesTimes() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      TestSupport.RecordingPause pause = new TestSupport.RecordingPause();
      try (LocalHttpFixture fixture = LocalHttpFixture.closeWithoutResponse()) {
        try (GistClient client = TestSupport.clientBuilder(fixture.baseUrl(), 2, pause).build()) {
          if (!async) {
            assertThrows(ConnectionError.class, () -> client.teams().list());
          } else {
            try {
              client.teams().listAsync().get(5, TimeUnit.SECONDS);
              throw new AssertionError("Expected async ConnectionError");
            } catch (ExecutionException e) {
              assertInstanceOf(ConnectionError.class, e.getCause());
            }
          }
        }
        assertEquals(3, fixture.connectionCount());
        assertEquals(3, fixture.requests().size());
        assertEquals(2, pause.delays.size());
        assertEquals(Duration.ofMillis(500), pause.delays.get(0));
        assertEquals(Duration.ofMillis(1000), pause.delays.get(1));
      }
    }
  }
}
