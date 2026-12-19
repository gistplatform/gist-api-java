package com.getgist.api;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.verification.LoggedRequest;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

/** Async parity, cancellation, concurrency isolation and deterministic resource cleanup. */
@ExtendWith(ExecutedCaseTracker.class)
class TransportLifecycleTest {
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

  @Test
  void timedOutCreateDoesNotSendItsScheduledRetry() throws Exception {
    server.stubFor(post(urlEqualTo("/contacts")).willReturn(aResponse().withStatus(429)));
    TestSupport.RecordingPause pause = new TestSupport.RecordingPause();
    pause.inline = false;
    try (GistClient client = TestSupport.clientBuilder(server.baseUrl(), 1, pause).build()) {
      CompletableFuture<JsonNode> future = client.contacts().createAsync(java.util.Map.of("name", "Ada"));
      assertTrue(pause.awaitScheduled(5, TimeUnit.SECONDS));
      future.orTimeout(10, TimeUnit.MILLISECONDS);
      ExecutionException failure = assertThrows(ExecutionException.class,
          () -> future.get(5, TimeUnit.SECONDS));
      assertInstanceOf(java.util.concurrent.TimeoutException.class, failure.getCause());
      pause.runQueued();
      Thread.sleep(100);
      server.verify(1, postRequestedFor(urlEqualTo("/contacts")));
      assertTrue(pause.allHandlesCancelled());
    }
  }

  @Test
  void externalCompletionStopsDirectTransportRetry() throws Exception {
    server.stubFor(get(urlEqualTo("/token/info")).willReturn(aResponse().withStatus(429)));
    TestSupport.RecordingPause pause = new TestSupport.RecordingPause();
    pause.inline = false;
    try (GistClient client = TestSupport.clientBuilder(server.baseUrl(), 1, pause).build()) {
      CompletableFuture<JsonNode> future = client.tokenInfoAsync();
      assertTrue(pause.awaitScheduled(5, TimeUnit.SECONDS));
      assertTrue(future.complete(null));
      pause.runQueued();
      Thread.sleep(100);
      server.verify(1, getRequestedFor(urlEqualTo("/token/info")));
      assertTrue(pause.allHandlesCancelled());
    }
  }

  @Test
  void syncAndAsyncReturnSameJsonForSuccess() throws Exception {
    server.stubFor(get(urlEqualTo("/contacts/5"))
        .willReturn(aResponse().withStatus(200)
            .withBody("{\"contact\":{\"id\":5,\"name\":\"Ada\",\"active\":false,\"score\":0,\"meta\":null}}")));
    try (Transport transport = TestSupport.transport(
        TestSupport.config(server.baseUrl(), 0), new TestSupport.RecordingPause())) {
      JsonNode syncResult = transport.request(Request.get("/contacts/5").expect("contact").build());
      JsonNode asyncResult = transport.requestAsync(
          Request.get("/contacts/5").expect("contact").build()).get(5, TimeUnit.SECONDS);
      assertEquals(syncResult, asyncResult);
      assertEquals(5, asyncResult.get("contact").get("id").asInt());
      assertFalse(asyncResult.get("contact").get("active").asBoolean());
      assertEquals(0, asyncResult.get("contact").get("score").asInt());
      assertTrue(asyncResult.get("contact").get("meta").isNull());
    }
    server.verify(2, getRequestedFor(urlEqualTo("/contacts/5")));
  }

  @Test
  void asyncFailureExposesSameErrorAsSync() throws Exception {
    server.stubFor(get(urlEqualTo("/missing"))
        .willReturn(aResponse().withStatus(404)
            .withHeader("X-Trace", "req-1")
            .withBody("{\"errors\":[{\"code\":\"not_found\",\"message\":\"Team not found\"}]}")));
    try (Transport transport = TestSupport.transport(
        TestSupport.config(server.baseUrl(), 0), new TestSupport.RecordingPause())) {
      NotFoundError syncError = assertThrows(
          NotFoundError.class, () -> transport.request(Request.get("/missing").build()));
      ExecutionException asyncFailure = assertThrows(
          ExecutionException.class,
          () -> transport.requestAsync(Request.get("/missing").build()).get(5, TimeUnit.SECONDS));
      NotFoundError asyncError = assertInstanceOf(NotFoundError.class, asyncFailure.getCause());

      assertEquals(syncError.getClass(), asyncError.getClass());
      assertEquals(syncError.getMessage(), asyncError.getMessage());
      assertEquals(syncError.getStatus(), asyncError.getStatus());
      assertEquals(syncError.getHeaders(), asyncError.getHeaders());
      assertEquals(syncError.getBody(), asyncError.getBody());
      assertEquals(syncError.getErrors(), asyncError.getErrors());
      assertEquals(syncError.getCode(), asyncError.getCode());
    }
    server.verify(2, getRequestedFor(urlEqualTo("/missing")));
  }

  @Test
  void concurrentClientsAndRequestsStayIsolated() throws Exception {
    server.stubFor(get(urlEqualTo("/who"))
        .willReturn(aResponse().withStatus(200).withBody("{}")));
    WireMockServer secondServer = TestSupport.startServer();
    try {
      secondServer.stubFor(get(urlEqualTo("/who"))
          .willReturn(aResponse().withStatus(200).withBody("{}")));
      try (Transport alpha = TestSupport.transport(
              TestSupport.config("alpha", server.baseUrl(), Duration.ofSeconds(2),
                  Duration.ofSeconds(2), 0),
              new TestSupport.RecordingPause());
          Transport beta = TestSupport.transport(
              TestSupport.config("beta", secondServer.baseUrl(), Duration.ofSeconds(2),
                  Duration.ofSeconds(2), 0),
              new TestSupport.RecordingPause())) {
        ExecutorService pool = Executors.newFixedThreadPool(4);
        try {
          List<Future<JsonNode>> futures = new ArrayList<>();
          for (int i = 0; i < 4; i++) {
            final boolean useAlpha = i % 2 == 0;
            final boolean async = i % 4 < 2;
            futures.add(pool.submit(() -> {
              Transport transport = useAlpha ? alpha : beta;
              Request request = Request.get("/who").build();
              if (async) {
                return transport.requestAsync(request).get(5, TimeUnit.SECONDS);
              }
              return transport.request(request);
            }));
          }
          for (Future<JsonNode> future : futures) {
            assertNotNull(future.get(10, TimeUnit.SECONDS));
          }
        } finally {
          pool.shutdownNow();
        }
      }
      List<LoggedRequest> alphaRequests = server.findAll(getRequestedFor(urlEqualTo("/who")));
      List<LoggedRequest> betaRequests = secondServer.findAll(getRequestedFor(urlEqualTo("/who")));
      assertEquals(2, alphaRequests.size());
      assertEquals(2, betaRequests.size());
      for (LoggedRequest request : alphaRequests) {
        assertEquals("Bearer alpha", request.getHeader("Authorization"));
      }
      for (LoggedRequest request : betaRequests) {
        assertEquals("Bearer beta", request.getHeader("Authorization"));
      }
    } finally {
      secondServer.stop();
    }
  }

  @Test
  void closeIsIdempotentRejectsRequestsAndCancelsPendingRetries() throws Exception {
    server.stubFor(get(urlEqualTo("/teams"))
        .willReturn(aResponse().withStatus(200).withBody("{}")));
    server.stubFor(get(urlEqualTo("/retry-close"))
        .willReturn(aResponse().withStatus(503).withBody("")));

    Transport first = TestSupport.transport(
        TestSupport.config(server.baseUrl(), 0), new TestSupport.RecordingPause());
    assertTrue(first.request(Request.get("/teams").build()).isObject());
    first.close();
    first.close();
    assertThrows(IllegalStateException.class, () -> first.request(Request.get("/teams").build()));
    assertThrows(
        IllegalStateException.class,
        () -> first.requestAsync(Request.get("/teams").build()));
    server.verify(1, getRequestedFor(urlEqualTo("/teams")));

    TestSupport.RecordingPause pause = new TestSupport.RecordingPause();
    pause.inline = false;
    Transport second = TestSupport.transport(TestSupport.config(server.baseUrl(), 2), pause);
    CompletableFuture<JsonNode> pending =
        second.requestAsync(Request.get("/retry-close").build());
    assertTrue(pause.awaitScheduled(2, TimeUnit.SECONDS));
    assertFalse(pending.isDone());
    second.close();
    assertTrue(pending.isCancelled());
    assertTrue(pause.allHandlesCancelled());
    server.verify(1, getRequestedFor(urlEqualTo("/retry-close")));
    pause.runQueued();
    Thread.sleep(100);
    server.verify(1, getRequestedFor(urlEqualTo("/retry-close")));
  }

  @Test
  void asyncCancellationStopsPendingRetry() throws Exception {
    server.stubFor(get(urlEqualTo("/cancel-retry"))
        .willReturn(aResponse().withStatus(503).withBody("")));
    TestSupport.RecordingPause pause = new TestSupport.RecordingPause();
    pause.inline = false;
    try (Transport transport = TestSupport.transport(
        TestSupport.config(server.baseUrl(), 2), pause)) {
      CompletableFuture<JsonNode> future =
          transport.requestAsync(Request.get("/cancel-retry").build());
      assertTrue(pause.awaitScheduled(2, TimeUnit.SECONDS));
      assertFalse(future.isDone());
      assertTrue(future.cancel(true));
      assertTrue(future.isCancelled());
      assertTrue(pause.allHandlesCancelled());
      pause.runQueued();
      Thread.sleep(100);
      server.verify(1, getRequestedFor(urlEqualTo("/cancel-retry")));
    }
  }

  @Test
  void asyncCancellationAbortsInFlightRequestWithoutRetry() throws Exception {
    TestSupport.RecordingPause pause = new TestSupport.RecordingPause();
    try (LocalHttpFixture fixture = LocalHttpFixture.stallHeaders()) {
      ClientConfig config = TestSupport.config(
          "t", fixture.baseUrl(), Duration.ofSeconds(1), Duration.ofSeconds(5), 2);
      try (Transport transport = TestSupport.transport(config, pause)) {
        CompletableFuture<JsonNode> future =
            transport.requestAsync(Request.get("/in-flight").expect("teams").build());
        assertTrue(fixture.awaitRequestReceived(2, TimeUnit.SECONDS));
        assertTrue(future.cancel(true));
        assertTrue(future.isCancelled());
        Thread.sleep(200);
        assertEquals(1, fixture.connectionCount());
        assertTrue(pause.delays.isEmpty());
      }
    }
  }

  @Test
  void syncThreadInterruptStopsPendingRetry() throws Exception {
    server.stubFor(get(urlEqualTo("/sync-interrupt"))
        .willReturn(aResponse().withStatus(503).withBody("")));
    TestSupport.RecordingPause pause = new TestSupport.RecordingPause();
    pause.inline = false;
    try (Transport transport = TestSupport.transport(
        TestSupport.config(server.baseUrl(), 2), pause)) {
      AtomicReference<Throwable> failure = new AtomicReference<>();
      Thread worker = new Thread(() -> {
        try {
          transport.request(Request.get("/sync-interrupt").build());
        } catch (Throwable thrown) {
          failure.set(thrown);
        }
      });
      worker.start();
      assertTrue(pause.awaitScheduled(2, TimeUnit.SECONDS));
      worker.interrupt();
      worker.join(2000);
      assertFalse(worker.isAlive());
      ConnectionError error = assertInstanceOf(ConnectionError.class, failure.get());
      assertInstanceOf(InterruptedException.class, error.getCause());
      assertTrue(pause.allHandlesCancelled());
      pause.runQueued();
      Thread.sleep(100);
      server.verify(1, getRequestedFor(urlEqualTo("/sync-interrupt")));
    }
  }

  @Test
  void productionTransportClosesCleanly() throws Exception {
    server.stubFor(get(urlEqualTo("/prod"))
        .willReturn(aResponse().withStatus(200).withBody("{\"ok\":true}")));
    ClientConfig config = TestSupport.config(server.baseUrl(), 0);
    try (Transport unused = new Transport(config)) {
      // Closing a transport that never opened a client must be safe.
    }
    try (Transport transport = new Transport(config)) {
      JsonNode result = transport.request(Request.get("/prod").build());
      assertTrue(result.get("ok").asBoolean());
    }
  }
}
