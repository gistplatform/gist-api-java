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
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.fasterxml.jackson.databind.JsonNode;
import com.github.tomakehurst.wiremock.WireMockServer;
import java.util.Map;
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

/** Teammates resource through the public GistClient: list, find, find_by, sync/async and validation. */
@ExtendWith(ExecutedCaseTracker.class)
class TeammatesTest {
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

  private static void assertInvalidArgument(
      boolean async, Supplier<?> call, String expectedMessage) throws Exception {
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
  @Tag("RES-297")
  void listUnwrapsTeammatesIntoListWithoutNextPage() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      server.resetAll();
      server.stubFor(get(urlEqualTo("/teammates"))
          .willReturn(aResponse().withStatus(200)
              .withBody("{\"teammates\":[{\"id\":3,\"name\":\"Ada\"}],\"pages\":{}}")));
      try (GistClient client = client(0)) {
        Page page = async
            ? awaitPage(client.teammates().listAsync())
            : client.teammates().list();
        assertInstanceOf(Page.class, page);
        assertEquals(1, page.size());
        assertJson("{\"id\":3,\"name\":\"Ada\"}", page.get(0));
        assertFalse(page.hasNextPage());
      }
      server.verify(1, getRequestedFor(urlEqualTo("/teammates")));
    }
  }

  @Test
  @Tag("RES-298")
  void findFetchesByAndUnwrapsTeammate() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      server.resetAll();
      server.stubFor(get(urlEqualTo("/teammates/5"))
          .willReturn(aResponse().withStatus(200)
              .withBody("{\"teammate\":{\"id\":5,\"name\":\"Ada\"}}")));
      try (GistClient client = client(0)) {
        JsonNode teammate = async
            ? await(client.teammates().findAsync(5))
            : client.teammates().find(5);
        assertJson("{\"id\":5,\"name\":\"Ada\"}", teammate);
      }
      server.verify(1, getRequestedFor(urlEqualTo("/teammates/5")));
    }
  }

  @Test
  @Tag("RES-299")
  void findRejectsNullIdBeforeIo() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      server.resetAll();
      try (GistClient client = client(0)) {
        assertInvalidArgument(async,
            () -> async ? (Object) client.teammates().findAsync(null)
                : client.teammates().find(null),
            "id is required");
      }
      assertNoRequests();
    }
  }

  @Test
  @Tag("RES-300")
  void findRejectsBlankIdBeforeIo() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      server.resetAll();
      try (GistClient client = client(0)) {
        assertInvalidArgument(async,
            () -> async ? (Object) client.teammates().findAsync(" ")
                : client.teammates().find(" "),
            "id is required");
      }
      assertNoRequests();
    }
  }

  @Test
  @Tag("RES-301")
  void findEncodesIdInPath() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      server.resetAll();
      server.stubFor(get(urlEqualTo("/teammates/a%2Fb"))
          .willReturn(aResponse().withStatus(200)
              .withBody("{\"teammate\":{\"id\":\"a/b\"}}")));
      try (GistClient client = client(0)) {
        JsonNode teammate = async
            ? await(client.teammates().findAsync("a/b"))
            : client.teammates().find("a/b");
        assertJson("{\"id\":\"a/b\"}", teammate);
      }
      server.verify(1, getRequestedFor(urlEqualTo("/teammates/a%2Fb")));
    }
  }

  @Test
  @Tag("RES-302")
  void findByFetchesByEmailAndUnwrapsTeammate() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      server.resetAll();
      server.stubFor(get(urlEqualTo("/teammates?email=a%40example.com"))
          .willReturn(aResponse().withStatus(200)
              .withBody("{\"teammate\":{\"id\":5,\"email\":\"a@example.com\"}}")));
      Map<String, Object> lookup = TestSupport.map("email", "a@example.com");
      try (GistClient client = client(0)) {
        JsonNode teammate = async
            ? await(client.teammates().findByAsync(lookup))
            : client.teammates().findBy(lookup);
        assertJson("{\"id\":5,\"email\":\"a@example.com\"}", teammate);
      }
      assertEquals(TestSupport.map("email", "a@example.com"), lookup);
      server.verify(1, getRequestedFor(urlEqualTo("/teammates?email=a%40example.com")));
    }
  }

  @Test
  @Tag("RES-303")
  void findByRaisesNotFoundWhenNoTeammateMatches() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      server.resetAll();
      server.stubFor(get(urlEqualTo("/teammates?email=missing%40example.com"))
          .willReturn(aResponse().withStatus(404).withBody(
              "{\"errors\":[{\"code\":\"not_found\",\"message\":\"Couldn't find Teammate\"}]}")));
      Map<String, Object> lookup = TestSupport.map("email", "missing@example.com");
      try (GistClient client = client(0)) {
        if (!async) {
          NotFoundError error = assertThrows(
              NotFoundError.class, () -> client.teammates().findBy(lookup));
          assertEquals("Couldn't find Teammate", error.getMessage());
          assertEquals(404, error.getStatus());
        } else {
          Throwable failure = asyncFailure(client.teammates().findByAsync(lookup));
          NotFoundError error = assertInstanceOf(NotFoundError.class, failure);
          assertEquals("Couldn't find Teammate", error.getMessage());
          assertEquals(404, error.getStatus());
        }
      }
      server.verify(1,
          getRequestedFor(urlEqualTo("/teammates?email=missing%40example.com")));
    }
  }

  @Test
  @Tag("RES-304")
  void findByRejectsBlankEmailBeforeIo() throws Exception {
    Map<String, Object> nullEmail = TestSupport.map("email", null);
    Map<String, Object> emptyEmail = TestSupport.map("email", "");
    Map<String, Object> spacesEmail = TestSupport.map("email", "   ");
    Map<String, Object> missingEmail = TestSupport.map();
    for (boolean async : new boolean[] {false, true}) {
      server.resetAll();
      try (GistClient client = client(0)) {
        assertInvalidArgument(async,
            () -> async ? (Object) client.teammates().findByAsync(null)
                : client.teammates().findBy(null),
            "email must not be blank");
        assertInvalidArgument(async,
            () -> async ? (Object) client.teammates().findByAsync(nullEmail)
                : client.teammates().findBy(nullEmail),
            "email must not be blank");
        assertInvalidArgument(async,
            () -> async ? (Object) client.teammates().findByAsync(emptyEmail)
                : client.teammates().findBy(emptyEmail),
            "email must not be blank");
        assertInvalidArgument(async,
            () -> async ? (Object) client.teammates().findByAsync(spacesEmail)
                : client.teammates().findBy(spacesEmail),
            "email must not be blank");
        assertInvalidArgument(async,
            () -> async ? (Object) client.teammates().findByAsync(missingEmail)
                : client.teammates().findBy(missingEmail),
            "email must not be blank");
      }
      assertNoRequests();
    }
  }

  @Test
  void findRejectsEmptyDotAndDoubleDotIdsBeforeIo() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      server.resetAll();
      try (GistClient client = client(0)) {
        assertInvalidArgument(async,
            () -> async ? (Object) client.teammates().findAsync("")
                : client.teammates().find(""),
            "id is required");
        for (String bad : new String[] {".", ".."}) {
          assertInvalidArgument(async,
              () -> async ? (Object) client.teammates().findAsync(bad)
                  : client.teammates().find(bad),
              "id is invalid");
        }
      }
      assertNoRequests();
    }
  }

  @Test
  void findByEncodesQueryCharactersAndPreservesServerErrorStatus() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      server.resetAll();
      server.stubFor(get(urlEqualTo("/teammates?email=a%2Bb%40example.com"))
          .willReturn(aResponse().withStatus(200)
              .withBody("{\"teammate\":{\"id\":5}}")));
      Map<String, Object> lookup = TestSupport.map("email", "a+b@example.com");
      try (GistClient client = client(0)) {
        JsonNode teammate = async
            ? await(client.teammates().findByAsync(lookup))
            : client.teammates().findBy(lookup);
        assertJson("{\"id\":5}", teammate);
      }
      server.verify(1, getRequestedFor(urlEqualTo("/teammates?email=a%2Bb%40example.com")));
    }
    for (boolean async : new boolean[] {false, true}) {
      server.resetAll();
      server.stubFor(get(urlEqualTo("/teammates?email=missing%40example.com"))
          .willReturn(aResponse().withStatus(500).withBody("{\"error\":\"Teammate error\"}")));
      Map<String, Object> lookup = TestSupport.map("email", "missing@example.com");
      try (GistClient client = client(0)) {
        if (!async) {
          ServerError error = assertThrows(
              ServerError.class, () -> client.teammates().findBy(lookup));
          assertEquals(500, error.getStatus());
          assertEquals("Teammate error", error.getMessage());
        } else {
          Throwable failure = asyncFailure(client.teammates().findByAsync(lookup));
          ServerError error = assertInstanceOf(ServerError.class, failure);
          assertEquals(500, error.getStatus());
          assertEquals("Teammate error", error.getMessage());
        }
      }
    }
  }

  @Test
  void listAndFindCheckMarkersOnHttp200Errors() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      server.resetAll();
      server.stubFor(get(urlEqualTo("/teammates"))
          .willReturn(aResponse().withStatus(200).withBody(FAILURE)));
      server.stubFor(get(urlEqualTo("/teammates/5"))
          .willReturn(aResponse().withStatus(200).withBody(FAILURE)));
      try (GistClient client = client(2)) {
        if (!async) {
          assertThrows(UnprocessableEntityError.class, () -> client.teammates().list());
          assertThrows(UnprocessableEntityError.class, () -> client.teammates().find(5));
        } else {
          assertInstanceOf(UnprocessableEntityError.class,
              asyncFailure(client.teammates().listAsync()));
          assertInstanceOf(UnprocessableEntityError.class,
              asyncFailure(client.teammates().findAsync(5)));
        }
      }
      server.verify(1, getRequestedFor(urlEqualTo("/teammates")));
      server.verify(1, getRequestedFor(urlEqualTo("/teammates/5")));
    }
  }
}
