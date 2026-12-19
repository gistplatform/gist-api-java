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
import java.net.NoRouteToHostException;
import java.time.Clock;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import javax.net.ssl.SSLException;
import org.apache.hc.client5.http.ConnectTimeoutException;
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

  private static Transport.Hooks failBeforeConnect(
      TestSupport.RecordingPause pause, AtomicInteger attempts, int failures, Exception cause) {
    return new Transport.Hooks(Clock.systemUTC(), () -> 0, pause, builder ->
        builder.addExecInterceptorFirst("fail-before-connect", (request, entity, scope, chain, callback) -> {
          if (attempts.incrementAndGet() <= failures) {
            callback.failed(cause);
          } else {
            chain.proceed(request, entity, scope, callback);
          }
        }));
  }

  private void assertPostRetriesPreConnectFailureThenSucceeds(Exception cause) throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      TestSupport.RecordingPause pause = new TestSupport.RecordingPause();
      AtomicInteger attempts = new AtomicInteger();
      try (ScriptedHttpFixture fixture = new ScriptedHttpFixture(
               ScriptedHttpFixture.respond(200, "{\"ok\":true}"));
           Transport transport = new Transport(TestSupport.config(fixture.baseUrl(), 1),
               failBeforeConnect(pause, attempts, 1, cause))) {
        JsonNode result = call(transport, Request.post("/contacts", Map.of()).build(), async);
        assertTrue(result.get("ok").asBoolean());
        assertEquals(2, attempts.get());
        assertEquals(List.of(Duration.ofMillis(500)), pause.delays);
        assertEquals(1, fixture.requests().size());
        assertTrue(fixture.requests().get(0).startsWith("POST /contacts "));
        assertTrue(fixture.requests().get(0).endsWith("{}"));
      }
    }
  }

  @Test
  @Tag("CORE-117")
  void postRetriesConnectTimeoutAndSucceeds() throws Exception {
    assertPostRetriesPreConnectFailureThenSucceeds(new ConnectTimeoutException("timed out"));
  }

  @Test
  @Tag("CORE-119")
  void postRetriesPreConnectHostFailureAndSucceeds() throws Exception {
    assertPostRetriesPreConnectFailureThenSucceeds(new NoRouteToHostException("unreachable"));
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
    for (boolean async : new boolean[] {false, true}) {
      TestSupport.RecordingPause pause = new TestSupport.RecordingPause();
      AtomicInteger attempts = new AtomicInteger();
      try (Transport transport = new Transport(TestSupport.config(server.baseUrl(), 2),
          failBeforeConnect(pause, attempts, 3, new ConnectTimeoutException("timed out")))) {
        Throwable failure = callFailure(transport, Request.get("/teams").build(), async);
        assertInstanceOf(ConnectionError.class, failure);
        assertTrue(hasCause(failure, ConnectTimeoutException.class));
        assertEquals(3, attempts.get());
        assertEquals(List.of(Duration.ofMillis(500), Duration.ofSeconds(1)), pause.delays);
        assertEquals(0, server.getAllServeEvents().size());
      }
    }
  }

  @Test
  @Tag("CORE-125")
  void getRetriesTlsFailureAfterConnection() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      TestSupport.RecordingPause pause = new TestSupport.RecordingPause();
      AtomicInteger responses = new AtomicInteger();
      Transport.Hooks hooks = new Transport.Hooks(Clock.systemUTC(), () -> 0, pause, builder ->
          builder.addResponseInterceptorFirst((response, entity, context) -> {
            if (responses.incrementAndGet() == 1) {
              throw new SSLException("unexpected eof");
            }
          }));
      ScriptedHttpFixture.Step ok = ScriptedHttpFixture.respond(200, "{\"teams\":[]}");
      try (ScriptedHttpFixture fixture = new ScriptedHttpFixture(ok, ok);
           Transport transport = new Transport(TestSupport.config(fixture.baseUrl(), 1), hooks)) {
        JsonNode result = call(transport, Request.get("/teams").build(), async);
        assertTrue(result.get("teams").isArray());
        assertEquals(2, fixture.requests().size());
        assertEquals(2, responses.get());
        assertEquals(List.of(Duration.ofMillis(500)), pause.delays);
      }
    }
  }

  @Test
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
