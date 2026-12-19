package com.getgist.api;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.delete;
import static com.github.tomakehurst.wiremock.client.WireMock.deleteRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.patch;
import static com.github.tomakehurst.wiremock.client.WireMock.patchRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.stubbing.Scenario.STARTED;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.client.ResponseDefinitionBuilder;
import com.github.tomakehurst.wiremock.verification.LoggedRequest;
import java.net.ConnectException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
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

/** Deterministic retry budget, delay, reset-time and jitter tests. */
@ExtendWith(ExecutedCaseTracker.class)
class TransportRetryTest {
  private static final long FIXED_EPOCH = 1_800_000_000L;
  private static final Clock FIXED_CLOCK =
      Clock.fixed(Instant.ofEpochSecond(FIXED_EPOCH), ZoneOffset.UTC);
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

  private static JsonNode awaitJson(CompletableFuture<JsonNode> future) throws Exception {
    return future.get(5, TimeUnit.SECONDS);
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
    return async ? awaitJson(transport.requestAsync(request)) : transport.request(request);
  }

  @Tag("CORE-106")
  @Test
  void allHttpMethodsRetry429WithSameRequest() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      for (String method : List.of("GET", "POST", "PATCH", "DELETE")) {
        server.resetAll();
        String path = "/retry-" + method.toLowerCase();
        String scenario = "retry-" + method + "-" + async;
        server.stubFor(com.github.tomakehurst.wiremock.client.WireMock.any(urlEqualTo(path))
            .inScenario(scenario)
            .whenScenarioStateIs(STARTED)
            .willSetStateTo("done")
            .willReturn(aResponse().withStatus(429).withBody("{\"message\":\"Slow down\"}")));
        server.stubFor(com.github.tomakehurst.wiremock.client.WireMock.any(urlEqualTo(path))
            .inScenario(scenario)
            .whenScenarioStateIs("done")
            .willReturn(aResponse().withStatus(200).withBody("{\"ok\":true}")));

        TestSupport.RecordingPause pause = new TestSupport.RecordingPause();
        Request request;
        switch (method) {
          case "GET":
            request = Request.get(path).build();
            break;
          case "POST":
            request = Request.post(path, TestSupport.map("email", "a@example.com")).build();
            break;
          case "PATCH":
            request = Request.patch(path, TestSupport.map("name", "Ada")).build();
            break;
          default:
            request = Request.delete(path, TestSupport.map("ids", List.of(1, 2))).build();
            break;
        }
        try (Transport transport = TestSupport.transport(
            TestSupport.config(server.baseUrl(), 2), pause)) {
          JsonNode result = call(transport, request, async);
          assertTrue(result.get("ok").asBoolean());
        }
        assertEquals(List.of(Duration.ofSeconds(1)), pause.delays);
        List<LoggedRequest> requests =
            server.findAll(com.github.tomakehurst.wiremock.client.WireMock.anyRequestedFor(
                urlEqualTo(path)));
        assertEquals(2, requests.size());
        assertEquals(method, requests.get(0).getMethod().getName());
        assertEquals(requests.get(0).getBodyAsString(), requests.get(1).getBodyAsString());
      }
    }
  }

  @Test
  void exhaustedRateLimitUsesCappedDelaysAndFinalResponseMetadata() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      ScriptedHttpFixture.Step limited = ScriptedHttpFixture.respond(429, "{}");
      ScriptedHttpFixture.Step last = ScriptedHttpFixture.respond(429, "{}", java.util.Map.of(
          "X-RateLimit-Limit", "37", "X-RateLimit-Reset", String.valueOf(FIXED_EPOCH + 90)));
      TestSupport.RecordingPause pause = new TestSupport.RecordingPause();
      try (ScriptedHttpFixture fixture = new ScriptedHttpFixture(
               limited, limited, limited, limited, limited, last);
           Transport transport = TestSupport.transport(
               TestSupport.config(fixture.baseUrl(), 5), pause)) {
        RateLimitError error = assertInstanceOf(RateLimitError.class,
            callFailure(transport, Request.get("/limited").build(), async));
        assertEquals(37L, error.getLimit());
        assertEquals(Instant.ofEpochSecond(FIXED_EPOCH + 90), error.getResetAt());
        assertEquals(6, fixture.requests().size());
        assertEquals(List.of(Duration.ofSeconds(1), Duration.ofSeconds(2),
            Duration.ofSeconds(4), Duration.ofSeconds(8), Duration.ofSeconds(10)), pause.delays);
      }
    }
  }

  @Tag("CORE-111")
  @Tag("CORE-109")
  @Tag("CORE-108")
  @Tag("CORE-107")
  @Test
  void rateLimitDelaysHonorFutureCapPastInvalidEqualAndAbsentReset() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      server.resetAll();
      String[][] simpleCases = new String[][] {
          {"/reset-future", String.valueOf(FIXED_EPOCH + 5), "5"},
          {"/reset-cap", String.valueOf(FIXED_EPOCH + 60), "10"},
          {"/reset-past", String.valueOf(FIXED_EPOCH - 30), "1"},
          {"/reset-invalid", "soon", "1"},
          {"/reset-equal", String.valueOf(FIXED_EPOCH), "1"}
      };
      for (String[] item : simpleCases) {
        String path = item[0];
        ResponseDefinitionBuilder first = aResponse().withStatus(429)
            .withHeader("X-RateLimit-Reset", item[1])
            .withBody("{\"message\":\"Slow down\"}");
        ResponseDefinitionBuilder second = aResponse().withStatus(200).withBody("{}");
        server.stubFor(get(urlEqualTo(path))
            .inScenario("s" + path + async)
            .whenScenarioStateIs(STARTED)
            .willSetStateTo("done")
            .willReturn(first));
        server.stubFor(get(urlEqualTo(path))
            .inScenario("s" + path + async)
            .whenScenarioStateIs("done")
            .willReturn(second));
      }
      String absentPath = "/reset-absent";
      server.stubFor(get(urlEqualTo(absentPath))
          .inScenario("s-absent" + async)
          .whenScenarioStateIs(STARTED)
          .willSetStateTo("second")
          .willReturn(aResponse().withStatus(429).withBody("{\"message\":\"Slow down\"}")));
      server.stubFor(get(urlEqualTo(absentPath))
          .inScenario("s-absent" + async)
          .whenScenarioStateIs("second")
          .willSetStateTo("third")
          .willReturn(aResponse().withStatus(429).withBody("{\"message\":\"Slow down\"}")));
      server.stubFor(get(urlEqualTo(absentPath))
          .inScenario("s-absent" + async)
          .whenScenarioStateIs("third")
          .willReturn(aResponse().withStatus(200).withBody("{}")));

      TestSupport.RecordingPause pause = new TestSupport.RecordingPause();
      try (Transport transport = TestSupport.transport(
          TestSupport.config(server.baseUrl(), 2), FIXED_CLOCK, 0.0, pause)) {
        for (String[] item : simpleCases) {
          pause.clear();
          JsonNode result = call(transport, Request.get(item[0]).build(), async);
          assertTrue(result.isObject());
          assertEquals(
              List.of(Duration.ofSeconds(Long.parseLong(item[2]))),
              pause.delays,
              item[0]);
        }
        pause.clear();
        JsonNode absentResult = call(transport, Request.get(absentPath).build(), async);
        assertTrue(absentResult.isObject());
        assertEquals(List.of(Duration.ofSeconds(1), Duration.ofSeconds(2)), pause.delays);
      }
      server.verify(3, getRequestedFor(urlEqualTo(absentPath)));
      for (String[] item : simpleCases) {
        server.verify(2, getRequestedFor(urlEqualTo(item[0])));
      }
    }
  }

  @Tag("CORE-110")
  @Test
  void non429BackoffCapsAtTenSecondsAndJitterStaysBounded() throws Exception {
    int closedPort;
    try (ServerSocket socket = new ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))) {
      closedPort = socket.getLocalPort();
    }
    String closedBaseUrl = "http://127.0.0.1:" + closedPort;
    for (boolean async : new boolean[] {false, true}) {
      TestSupport.RecordingPause pause = new TestSupport.RecordingPause();
      ClientConfig config = TestSupport.config(
          "t", closedBaseUrl, Duration.ofSeconds(1), Duration.ofSeconds(1), 6);
      try (Transport transport = TestSupport.transport(config, pause)) {
        Throwable thrown = callFailure(transport, Request.get("/unreachable").build(), async);
        assertInstanceOf(ConnectionError.class, thrown);
        assertEquals(
            List.of(
                Duration.ofMillis(500),
                Duration.ofMillis(1000),
                Duration.ofMillis(2000),
                Duration.ofMillis(4000),
                Duration.ofMillis(8000),
                Duration.ofMillis(10000)),
            pause.delays);
      }

      TestSupport.RecordingPause jitterPause = new TestSupport.RecordingPause();
      ClientConfig jitterConfig = TestSupport.config(
          "t", closedBaseUrl, Duration.ofSeconds(1), Duration.ofSeconds(1), 6);
      try (Transport transport = TestSupport.transport(
          jitterConfig, Clock.systemUTC(), 0.999999, jitterPause)) {
        callFailure(transport, Request.get("/unreachable-jitter").build(), async);
        assertEquals(6, jitterPause.delays.size());
        for (Duration delay : jitterPause.delays) {
          assertTrue(!delay.isNegative() && delay.compareTo(Duration.ofSeconds(10)) <= 0);
        }
        assertEquals(Duration.ofSeconds(10), jitterPause.delays.get(5));
      }
    }

    server.resetAll();
    server.stubFor(get(urlEqualTo("/jitter-503"))
        .inScenario("jitter-503")
        .whenScenarioStateIs(STARTED)
        .willSetStateTo("done")
        .willReturn(aResponse().withStatus(503).withBody("")));
    server.stubFor(get(urlEqualTo("/jitter-503"))
        .inScenario("jitter-503")
        .whenScenarioStateIs("done")
        .willReturn(aResponse().withStatus(200).withBody("{}")));
    TestSupport.RecordingPause upperPause = new TestSupport.RecordingPause();
    try (Transport transport = TestSupport.transport(
        TestSupport.config(server.baseUrl(), 1), Clock.systemUTC(), 0.999999, upperPause)) {
      assertTrue(transport.request(Request.get("/jitter-503").build()).isObject());
    }
    assertEquals(1, upperPause.delays.size());
    assertTrue(upperPause.delays.get(0).compareTo(Duration.ofMillis(500)) >= 0);
    assertTrue(upperPause.delays.get(0).compareTo(Duration.ofMillis(625)) <= 0);
  }

  @Tag("CORE-129")
  @Tag("CORE-113")
  @Tag("CORE-112")
  @Test
  void getRetries502503504ButNot500() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      for (int status : new int[] {502, 503, 504}) {
        server.resetAll();
        String path = "/status-" + status;
        server.stubFor(get(urlEqualTo(path))
            .inScenario("s-" + status + async)
            .whenScenarioStateIs(STARTED)
            .willSetStateTo("done")
            .willReturn(aResponse().withStatus(status).withBody("")));
        server.stubFor(get(urlEqualTo(path))
            .inScenario("s-" + status + async)
            .whenScenarioStateIs("done")
            .willReturn(aResponse().withStatus(200).withBody("{}")));
        TestSupport.RecordingPause pause = new TestSupport.RecordingPause();
        try (Transport transport = TestSupport.transport(
            TestSupport.config(server.baseUrl(), 2), pause)) {
          JsonNode result = call(transport, Request.get(path).build(), async);
          assertTrue(result.isObject());
        }
        assertEquals(List.of(Duration.ofMillis(500)), pause.delays);
        server.verify(2, getRequestedFor(urlEqualTo(path)));
      }

      server.resetAll();
      server.stubFor(get(urlEqualTo("/status-500"))
          .willReturn(aResponse().withStatus(500).withBody("{\"error\":\"Something went wrong\"}")));
      TestSupport.RecordingPause pause = new TestSupport.RecordingPause();
      try (Transport transport = TestSupport.transport(
          TestSupport.config(server.baseUrl(), 2), pause)) {
        Throwable thrown = callFailure(transport, Request.get("/status-500").build(), async);
        ServerError error = assertInstanceOf(ServerError.class, thrown);
        assertEquals("Something went wrong", error.getMessage());
        assertTrue(pause.delays.isEmpty());
      }
      server.verify(1, getRequestedFor(urlEqualTo("/status-500")));
    }
  }

  @Tag("CORE-114")
  @Test
  void writesDoNotRetry502503504() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      for (String method : List.of("POST", "PATCH", "DELETE")) {
        for (int status : new int[] {502, 503, 504}) {
          server.resetAll();
          String path = "/write-" + method.toLowerCase() + "-" + status;
          server.stubFor(com.github.tomakehurst.wiremock.client.WireMock.any(urlEqualTo(path))
              .willReturn(aResponse().withStatus(status)
                  .withBody("{\"status\":\"error\",\"errors\":\"Unavailable\"}")));
          Request request;
          switch (method) {
            case "POST":
              request = Request.post(path, TestSupport.map("email", "a@example.com")).build();
              break;
            case "PATCH":
              request = Request.patch(path, TestSupport.map("name", "Ada")).build();
              break;
            default:
              request = Request.delete(path, TestSupport.map("ids", List.of(1))).build();
              break;
          }
          TestSupport.RecordingPause pause = new TestSupport.RecordingPause();
          try (Transport transport = TestSupport.transport(
              TestSupport.config(server.baseUrl(), 2), pause)) {
            Throwable thrown = callFailure(transport, request, async);
            ServerError error = assertInstanceOf(ServerError.class, thrown);
            assertEquals(Integer.valueOf(status), error.getStatus());
            assertEquals("Unavailable", error.getMessage());
            assertTrue(pause.delays.isEmpty());
          }
          server.verify(1, com.github.tomakehurst.wiremock.client.WireMock.anyRequestedFor(
              urlEqualTo(path)));
        }
      }
    }
  }

  @Tag("CORE-126")
  @Test
  void maxRetriesZeroNeverRetriesOrPauses() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      server.resetAll();
      server.stubFor(get(urlEqualTo("/zero"))
          .willReturn(aResponse().withStatus(503).withBody("")));
      TestSupport.RecordingPause pause = new TestSupport.RecordingPause();
      try (Transport transport = TestSupport.transport(
          TestSupport.config(server.baseUrl(), 0), pause)) {
        Throwable thrown = callFailure(transport, Request.get("/zero").build(), async);
        assertInstanceOf(ServerError.class, thrown);
        assertTrue(pause.delays.isEmpty());
      }
      server.verify(1, getRequestedFor(urlEqualTo("/zero")));
    }
  }

  @Test
  void sharedAttemptBudgetAcross429And503() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      server.resetAll();
      String scenario = "mixed-" + async;
      server.stubFor(get(urlEqualTo("/mixed"))
          .inScenario(scenario)
          .whenScenarioStateIs(STARTED)
          .willSetStateTo("second")
          .willReturn(aResponse().withStatus(429).withBody("{\"message\":\"Slow down\"}")));
      server.stubFor(get(urlEqualTo("/mixed"))
          .inScenario(scenario)
          .whenScenarioStateIs("second")
          .willSetStateTo("third")
          .willReturn(aResponse().withStatus(503).withBody("{\"errors\":\"Unavailable\"}")));
      server.stubFor(get(urlEqualTo("/mixed"))
          .inScenario(scenario)
          .whenScenarioStateIs("third")
          .willReturn(aResponse().withStatus(200).withBody("{\"ok\":true}")));
      TestSupport.RecordingPause pause = new TestSupport.RecordingPause();
      try (Transport transport = TestSupport.transport(
          TestSupport.config(server.baseUrl(), 2), pause)) {
        JsonNode result = call(transport, Request.get("/mixed").build(), async);
        assertTrue(result.get("ok").asBoolean());
      }
      assertEquals(List.of(Duration.ofSeconds(1), Duration.ofSeconds(1)), pause.delays);
      server.verify(3, getRequestedFor(urlEqualTo("/mixed")));
    }
  }

  @Test
  void productionTransportUsesScheduledPauseForRetries() throws Exception {
    server.resetAll();
    server.stubFor(get(urlEqualTo("/production-retry"))
        .inScenario("production-retry")
        .whenScenarioStateIs(STARTED)
        .willSetStateTo("done")
        .willReturn(aResponse().withStatus(503).withBody("")));
    server.stubFor(get(urlEqualTo("/production-retry"))
        .inScenario("production-retry")
        .whenScenarioStateIs("done")
        .willReturn(aResponse().withStatus(200).withBody("{\"ok\":true}")));
    long started = System.nanoTime();
    try (Transport transport = new Transport(TestSupport.config(server.baseUrl(), 1))) {
      JsonNode result = transport.request(Request.get("/production-retry").build());
      assertTrue(result.get("ok").asBoolean());
    }
    long elapsedMillis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started);
    assertTrue(elapsedMillis >= 400, "Expected scheduled backoff, got " + elapsedMillis + "ms");
    assertTrue(elapsedMillis < 2000, "Unexpectedly slow backoff: " + elapsedMillis + "ms");
    server.verify(2, getRequestedFor(urlEqualTo("/production-retry")));
  }

  @Tag("CORE-127")
  @Test
  void exhaustedRetriesRaiseLastFailureAfterMaxRetriesPlusOneRequests() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      server.resetAll();
      String scenario = "exhausted-" + async;
      server.stubFor(get(urlEqualTo("/exhausted"))
          .inScenario(scenario)
          .whenScenarioStateIs(STARTED)
          .willSetStateTo("second")
          .willReturn(aResponse().withStatus(503).withBody("{\"errors\":\"First\"}")));
      server.stubFor(get(urlEqualTo("/exhausted"))
          .inScenario(scenario)
          .whenScenarioStateIs("second")
          .willSetStateTo("third")
          .willReturn(aResponse().withStatus(503).withBody("{\"errors\":\"Second\"}")));
      server.stubFor(get(urlEqualTo("/exhausted"))
          .inScenario(scenario)
          .whenScenarioStateIs("third")
          .willReturn(aResponse().withStatus(502).withBody("{\"errors\":\"Last\"}")));
      TestSupport.RecordingPause pause = new TestSupport.RecordingPause();
      try (Transport transport = TestSupport.transport(
          TestSupport.config(server.baseUrl(), 2), pause)) {
        Throwable thrown = callFailure(transport, Request.get("/exhausted").build(), async);
        ServerError error = assertInstanceOf(ServerError.class, thrown);
        assertEquals(Integer.valueOf(502), error.getStatus());
        assertEquals("Last", error.getMessage());
      }
      assertEquals(List.of(Duration.ofMillis(500), Duration.ofMillis(1000)), pause.delays);
      server.verify(3, getRequestedFor(urlEqualTo("/exhausted")));
    }
  }
}
