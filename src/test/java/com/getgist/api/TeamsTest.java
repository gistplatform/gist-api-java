package com.getgist.api;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.deleteRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.patchRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.urlMatching;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.github.tomakehurst.wiremock.WireMockServer;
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

/** Teams resource through the public GistClient: list, find, sync/async, encoding and validation. */
@ExtendWith(ExecutedCaseTracker.class)
class TeamsTest {
  private static final String FAILURE =
      "{\"errors\":[\"Something went wrong. Please try again later.\"]}";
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

  private static GistClient client(int maxRetries) {
    return TestSupport.clientBuilder(
        server.baseUrl(), maxRetries, new TestSupport.RecordingPause()).build();
  }

  private static Page awaitPage(CompletableFuture<Page> future) throws Exception {
    return future.get(5, TimeUnit.SECONDS);
  }

  private static JsonNode await(CompletableFuture<JsonNode> future) throws Exception {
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

  private static void assertJson(String expected, JsonNode actual) throws Exception {
    assertEquals(Json.parse(expected), actual);
  }

  private static void assertNoRequests() {
    server.verify(0, getRequestedFor(urlMatching(".*")));
    server.verify(0, postRequestedFor(urlMatching(".*")));
    server.verify(0, patchRequestedFor(urlMatching(".*")));
    server.verify(0, deleteRequestedFor(urlMatching(".*")));
  }

  private static void assertInvalidId(boolean async, Supplier<?> call, String expectedMessage)
      throws Exception {
    if (!async) {
      IllegalArgumentException error =
          assertThrows(IllegalArgumentException.class, () -> call.get());
      assertEquals(expectedMessage, error.getMessage());
    } else {
      Object result = call.get();
      CompletableFuture<?> future =
          assertInstanceOf(CompletableFuture.class, result, "Async call must return a future");
      Throwable failure = asyncFailure(future);
      IllegalArgumentException error =
          assertInstanceOf(IllegalArgumentException.class, failure);
      assertEquals(expectedMessage, error.getMessage());
    }
  }

  @Test
  @Tag("RES-305")
  void listUnwrapsTeamsIntoListAndExposesNextPageLink() throws Exception {
    String body =
        "{\"teams\":[{\"id\":1,\"name\":\"Support\"}],\"pages\":{\"next\":\"https://api.getgist.com/teams?page=2\"}}";
    for (boolean async : new boolean[] {false, true}) {
      server.resetAll();
      server.stubFor(get(urlEqualTo("/teams"))
          .willReturn(aResponse().withStatus(200).withBody(body)));
      try (GistClient client = client(0)) {
        Page page = async
            ? awaitPage(client.teams().listAsync())
            : client.teams().list();
        assertInstanceOf(Page.class, page);
        assertEquals(1, page.size());
        assertJson("{\"id\":1,\"name\":\"Support\"}", page.get(0));
        assertTrue(page.hasNextPage());
        assertEquals("https://api.getgist.com/teams?page=2",
            page.pages().get("next").asText());
      }
      server.verify(1, getRequestedFor(urlEqualTo("/teams")));
    }
  }

  @Test
  @Tag("RES-306")
  void findFetchesByAndUnwrapsTeam() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      server.resetAll();
      server.stubFor(get(urlEqualTo("/teams/5"))
          .willReturn(aResponse().withStatus(200)
              .withBody("{\"team\":{\"id\":5,\"name\":\"Support\"}}")));
      try (GistClient client = client(0)) {
        JsonNode team = async
            ? await(client.teams().findAsync(5))
            : client.teams().find(5);
        assertJson("{\"id\":5,\"name\":\"Support\"}", team);
      }
      server.verify(1, getRequestedFor(urlEqualTo("/teams/5")));
    }
  }

  @Test
  @Tag("RES-307")
  void findReturnsWholeBodyWhenResponseHasNoTeamKey() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      server.resetAll();
      server.stubFor(get(urlEqualTo("/teams/5"))
          .willReturn(aResponse().withStatus(200)
              .withBody("{\"id\":5,\"name\":\"Support\"}")));
      try (GistClient client = client(0)) {
        JsonNode team = async
            ? await(client.teams().findAsync(5))
            : client.teams().find(5);
        assertJson("{\"id\":5,\"name\":\"Support\"}", team);
      }
      server.verify(1, getRequestedFor(urlEqualTo("/teams/5")));
    }
  }

  @Test
  @Tag("RES-308")
  void findRejectsNullIdBeforeIo() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      server.resetAll();
      try (GistClient client = client(0)) {
        assertInvalidId(async,
            () -> async ? (Object) client.teams().findAsync(null) : client.teams().find(null),
            "id is required");
      }
      assertNoRequests();
    }
  }

  @Test
  @Tag("RES-309")
  void findRejectsBlankIdsBeforeIo() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      server.resetAll();
      try (GistClient client = client(0)) {
        for (String blank : new String[] {" ", ""}) {
          assertInvalidId(async,
              () -> async ? (Object) client.teams().findAsync(blank) : client.teams().find(blank),
              "id is required");
        }
      }
      assertNoRequests();
    }
  }

  @Test
  @Tag("RES-310")
  void findEncodesIdInPath() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      server.resetAll();
      server.stubFor(get(urlEqualTo("/teams/a%2Fb"))
          .willReturn(aResponse().withStatus(200)
              .withBody("{\"team\":{\"id\":\"a/b\"}}")));
      try (GistClient client = client(0)) {
        JsonNode team = async
            ? await(client.teams().findAsync("a/b"))
            : client.teams().find("a/b");
        assertJson("{\"id\":\"a/b\"}", team);
      }
      server.verify(1, getRequestedFor(urlEqualTo("/teams/a%2Fb")));
    }
  }

  @Test
  void findRejectsDotAndDoubleDotIdsBeforeIo() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      server.resetAll();
      try (GistClient client = client(0)) {
        for (String bad : new String[] {".", ".."}) {
          assertInvalidId(async,
              () -> async ? (Object) client.teams().findAsync(bad) : client.teams().find(bad),
              "id is invalid");
        }
      }
      assertNoRequests();
    }
  }

  @Test
  void listAndFindCheckMarkersOnHttp200Errors() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      server.resetAll();
      server.stubFor(get(urlEqualTo("/teams"))
          .willReturn(aResponse().withStatus(200).withBody(FAILURE)));
      server.stubFor(get(urlEqualTo("/teams/5"))
          .willReturn(aResponse().withStatus(200).withBody(FAILURE)));
      try (GistClient client = client(2)) {
        if (!async) {
          assertThrows(UnprocessableEntityError.class, () -> client.teams().list());
          assertThrows(UnprocessableEntityError.class, () -> client.teams().find(5));
        } else {
          assertInstanceOf(UnprocessableEntityError.class,
              asyncFailure(client.teams().listAsync()));
          assertInstanceOf(UnprocessableEntityError.class,
              asyncFailure(client.teams().findAsync(5)));
        }
      }
      server.verify(1, getRequestedFor(urlEqualTo("/teams")));
      server.verify(1, getRequestedFor(urlEqualTo("/teams/5")));
    }
  }
}
