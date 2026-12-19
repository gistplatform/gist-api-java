package com.getgist.api;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.anyRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.anyUrl;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.github.tomakehurst.wiremock.WireMockServer;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.function.Executable;

/** NewsCenters resource contract cases RES-213 through RES-216, sync and async. */
@ExtendWith(ExecutedCaseTracker.class)
class NewsCentersTest {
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

  private static GistClient client() {
    return TestSupport.clientBuilder(
        server.baseUrl(), 0, new TestSupport.RecordingPause()).build();
  }

  private static JsonNode await(CompletableFuture<JsonNode> future) throws Exception {
    return future.get(5, TimeUnit.SECONDS);
  }

  private static Page awaitPage(CompletableFuture<Page> future) throws Exception {
    return future.get(5, TimeUnit.SECONDS);
  }

  private static Throwable asyncFailure(CompletableFuture<?> future) throws Exception {
    try {
      future.get(5, TimeUnit.SECONDS);
      throw new AssertionError("Expected async failure");
    } catch (ExecutionException e) {
      return e.getCause();
    }
  }

  private static void assertLocalFailure(
      boolean async,
      Executable syncCall,
      Supplier<CompletableFuture<?>> asyncCall,
      String message) throws Exception {
    if (!async) {
      IllegalArgumentException error =
          assertThrows(IllegalArgumentException.class, syncCall);
      assertEquals(message, error.getMessage());
    } else {
      CompletableFuture<?> future = asyncCall.get();
      IllegalArgumentException error =
          assertInstanceOf(IllegalArgumentException.class, asyncFailure(future));
      assertEquals(message, error.getMessage());
    }
  }

  @Test
  @Tag("RES-213")
  void listRequestsNewsCentersAndReturnsList() throws Exception {
    server.stubFor(get(urlEqualTo("/news_centers"))
        .willReturn(aResponse().withStatus(200).withBody(
            "{\"news_centers\":[{\"id\":1,\"name\":\"Updates\"}],\"page\":{}}")));
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        Page page = async
            ? awaitPage(client.newsCenters().listAsync())
            : client.newsCenters().list();
        assertEquals(1, page.size());
        assertEquals(1, page.get(0).get("id").asInt());
        assertEquals("Updates", page.get(0).get("name").asText());
        assertFalse(page.hasNextPage());
      }
    }
    server.verify(2, getRequestedFor(urlEqualTo("/news_centers")));
  }

  @Test
  @Tag("RES-214")
  void findFetchesNewsCenterAndUnwrapsEnvelope() throws Exception {
    server.stubFor(get(urlEqualTo("/news_centers/1"))
        .willReturn(aResponse().withStatus(200)
            .withBody("{\"news_center\":{\"id\":1,\"name\":\"Updates\"}}")));
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        JsonNode center = async
            ? await(client.newsCenters().findAsync(1))
            : client.newsCenters().find(1);
        assertEquals(1, center.get("id").asInt());
        assertEquals("Updates", center.get("name").asText());
      }
    }
    server.verify(2, getRequestedFor(urlEqualTo("/news_centers/1")));
  }

  @Test
  @Tag("RES-215")
  void findRejectsNullOrDotIdBeforeIo() throws Exception {
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        assertLocalFailure(
            async,
            () -> client.newsCenters().find(null),
            () -> client.newsCenters().findAsync(null),
            "id is required");
        assertLocalFailure(
            async,
            () -> client.newsCenters().find("."),
            () -> client.newsCenters().findAsync("."),
            "id is invalid");
      }
    }
    server.verify(0, anyRequestedFor(anyUrl()));
  }

  @Test
  @Tag("RES-216")
  void findRaisesOnHttp200ErrorsBody() throws Exception {
    TestSupport.RecordingPause pause = new TestSupport.RecordingPause();
    for (boolean async : new boolean[] {false, true}) {
      server.resetAll();
      server.stubFor(get(urlEqualTo("/news_centers/1"))
          .willReturn(aResponse().withStatus(200).withBody("{\"errors\":[\"x\"]}")));
      try (GistClient client = TestSupport.clientBuilder(
          server.baseUrl(), 2, pause).build()) {
        if (!async) {
          UnprocessableEntityError error = assertThrows(
              UnprocessableEntityError.class, () -> client.newsCenters().find(1));
          assertEquals("x", error.getMessage());
        } else {
          Throwable failure = asyncFailure(client.newsCenters().findAsync(1));
          UnprocessableEntityError error =
              assertInstanceOf(UnprocessableEntityError.class, failure);
          assertEquals("x", error.getMessage());
        }
      }
      server.verify(1, getRequestedFor(urlEqualTo("/news_centers/1")));
      assertTrue(pause.delays.isEmpty());
    }
  }

  @Test
  void findValidatesBlankDotDotAndEncodesPathSegment() throws Exception {
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        for (String id : List.of("", "   ")) {
          assertLocalFailure(
              async,
              () -> client.newsCenters().find(id),
              () -> client.newsCenters().findAsync(id),
              "id is required");
        }
        assertLocalFailure(
            async,
            () -> client.newsCenters().find(".."),
            () -> client.newsCenters().findAsync(".."),
            "id is invalid");
      }
      server.stubFor(get(urlEqualTo("/news_centers/a%2Fb%2Ec"))
          .willReturn(aResponse().withStatus(200)
              .withBody("{\"news_center\":{\"id\":\"a/b.c\"}}")));
      for (boolean async : new boolean[] {false, true}) {
        JsonNode center = async
            ? await(client.newsCenters().findAsync("a/b.c"))
            : client.newsCenters().find("a/b.c");
        assertEquals("a/b.c", center.get("id").asText());
      }
    }
  }
}
