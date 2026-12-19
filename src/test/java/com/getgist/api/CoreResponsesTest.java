package com.getgist.api;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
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
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

/** Response and HTTP-200 error rules through the public client seams. */
@ExtendWith(ExecutedCaseTracker.class)
class CoreResponsesTest {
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

  private static JsonNode tokenInfo(GistClient client, boolean async) throws Exception {
    return async ? client.tokenInfoAsync().get(5, TimeUnit.SECONDS) : client.tokenInfo();
  }

  private static Page teamsList(GistClient client, boolean async) throws Exception {
    return async ? client.teams().listAsync().get(5, TimeUnit.SECONDS) : client.teams().list();
  }

  private static Throwable asyncFailure(CompletableFuture<?> future) throws Exception {
    try {
      future.get(5, TimeUnit.SECONDS);
      throw new AssertionError("Expected async failure");
    } catch (ExecutionException e) {
      return e.getCause();
    }
  }

  private static GistClient client(String baseUrl, int maxRetries, TestSupport.RecordingPause pause) {
    return TestSupport.clientBuilder(baseUrl, maxRetries, pause).build();
  }

  @Test
  @Tag("CORE-028")
  void emptyErrorsListDoesNotRaiseOnHttp200() throws Exception {
    server.stubFor(get(urlEqualTo("/token/info"))
        .willReturn(aResponse().withStatus(200).withBody("{\"errors\":[]}")));
    try (GistClient client = client(server.baseUrl(), 0, new TestSupport.RecordingPause())) {
      for (boolean async : new boolean[] {false, true}) {
        JsonNode body = tokenInfo(client, async);
        assertTrue(body.isObject());
        assertEquals(0, body.get("errors").size());
      }
    }
    server.verify(2, getRequestedFor(urlEqualTo("/token/info")));
  }

  @Test
  @Tag("CORE-031")
  void listRaisesWhenRecordsKeyIsMissingAndHttp200HasErrors() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      server.resetAll();
      server.stubFor(get(urlEqualTo("/teams"))
          .willReturn(aResponse().withStatus(200).withBody(FAILURE)));
      try (GistClient client = client(server.baseUrl(), 2, new TestSupport.RecordingPause())) {
        if (!async) {
          UnprocessableEntityError error =
              assertThrows(UnprocessableEntityError.class, () -> client.teams().list());
          assertEquals("Something went wrong. Please try again later.", error.getMessage());
          assertEquals(FAILURE, error.getBody());
        } else {
          Throwable failure = asyncFailure(client.teams().listAsync());
          UnprocessableEntityError error =
              assertInstanceOf(UnprocessableEntityError.class, failure);
          assertEquals("Something went wrong. Please try again later.", error.getMessage());
          assertEquals(FAILURE, error.getBody());
        }
      }
      server.verify(1, getRequestedFor(urlEqualTo("/teams")));
    }
  }

  @Test
  @Tag("CORE-032")
  void nextPageHttp200ErrorsRaiseForManualAndAutomaticPaging() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      server.resetAll();
      server.stubFor(get(urlEqualTo("/teams"))
          .willReturn(aResponse().withStatus(200).withBody(
              "{\"teams\":[{\"id\":1}],\"pages\":{\"next\":\"https://api.getgist.com/teams?page=2\"}}")));
      server.stubFor(get(urlEqualTo("/teams?page=2"))
          .willReturn(aResponse().withStatus(200).withBody(FAILURE)));
      TestSupport.RecordingPause pause = new TestSupport.RecordingPause();
      try (GistClient client = client(server.baseUrl(), 2, pause)) {
        Page page = teamsList(client, async);
        if (!async) {
          assertThrows(UnprocessableEntityError.class, page::nextPage);
          assertThrows(
              UnprocessableEntityError.class,
              () -> page.autoPagingIterable().forEach(record -> {
              }));
          server.verify(2, getRequestedFor(urlEqualTo("/teams?page=2")));
        } else {
          Throwable failure = asyncFailure(page.nextPageAsync());
          assertInstanceOf(UnprocessableEntityError.class, failure);
          server.verify(1, getRequestedFor(urlEqualTo("/teams?page=2")));
        }
        assertTrue(pause.delays.isEmpty());
      }
    }
  }

  @Test
  @Tag("CORE-033")
  void http200ErrorsAreNotRetriedOnGet() throws Exception {
    server.stubFor(get(urlEqualTo("/token/info"))
        .willReturn(aResponse().withStatus(200).withBody(FAILURE)));
    TestSupport.RecordingPause pause = new TestSupport.RecordingPause();
    try (GistClient client = client(server.baseUrl(), 2, pause)) {
      for (boolean async : new boolean[] {false, true}) {
        if (!async) {
          UnprocessableEntityError error =
              assertThrows(UnprocessableEntityError.class, client::tokenInfo);
          assertEquals(Integer.valueOf(200), error.getStatus());
          assertEquals(FAILURE, error.getBody());
          assertTrue(error.getErrors().isEmpty());
        } else {
          Throwable failure = asyncFailure(client.tokenInfoAsync());
          assertInstanceOf(UnprocessableEntityError.class, failure);
        }
      }
    }
    assertTrue(pause.delays.isEmpty());
    server.verify(2, getRequestedFor(urlEqualTo("/token/info")));
  }

  @Test
  @Tag("CORE-035")
  void topLevelStringErrorsValueBecomesMessage() throws Exception {
    server.stubFor(get(urlEqualTo("/token/info"))
        .willReturn(aResponse().withStatus(200).withBody("{\"errors\":\"Invalid email\"}")));
    try (GistClient client = client(server.baseUrl(), 0, new TestSupport.RecordingPause())) {
      for (boolean async : new boolean[] {false, true}) {
        if (!async) {
          UnprocessableEntityError error =
              assertThrows(UnprocessableEntityError.class, client::tokenInfo);
          assertEquals("Invalid email", error.getMessage());
        } else {
          Throwable failure = asyncFailure(client.tokenInfoAsync());
          UnprocessableEntityError error =
              assertInstanceOf(UnprocessableEntityError.class, failure);
          assertEquals("Invalid email", error.getMessage());
        }
      }
    }
    server.verify(2, getRequestedFor(urlEqualTo("/token/info")));
  }

  @Test
  @Tag("CORE-036")
  void nonEmptyErrorsObjectUsesGenericHttp200Message() throws Exception {
    server.stubFor(get(urlEqualTo("/token/info"))
        .willReturn(aResponse().withStatus(200)
            .withBody("{\"errors\":{\"email\":[\"is invalid\"]}}")));
    try (GistClient client = client(server.baseUrl(), 0, new TestSupport.RecordingPause())) {
      for (boolean async : new boolean[] {false, true}) {
        if (!async) {
          UnprocessableEntityError error =
              assertThrows(UnprocessableEntityError.class, client::tokenInfo);
          assertEquals("The API returned errors with HTTP 200", error.getMessage());
          assertTrue(error.getErrors().isEmpty());
        } else {
          Throwable failure = asyncFailure(client.tokenInfoAsync());
          UnprocessableEntityError error =
              assertInstanceOf(UnprocessableEntityError.class, failure);
          assertEquals("The API returned errors with HTTP 200", error.getMessage());
          assertTrue(error.getErrors().isEmpty());
        }
      }
    }
    server.verify(2, getRequestedFor(urlEqualTo("/token/info")));
  }

  @Test
  @Tag("CORE-037")
  void nonTriggeringErrorsValuesAreReturnedUnchanged() throws Exception {
    for (String[] item : new String[][] {
        {"0", "0"}, {"true", "true"}, {"\" \"", "\" \""}
    }) {
      server.resetAll();
      server.stubFor(get(urlEqualTo("/token/info"))
          .willReturn(aResponse().withStatus(200)
              .withBody("{\"errors\":" + item[0] + "}")));
      try (GistClient client = client(server.baseUrl(), 0, new TestSupport.RecordingPause())) {
        for (boolean async : new boolean[] {false, true}) {
          JsonNode body = tokenInfo(client, async);
          assertTrue(body.isObject());
          assertEquals(item[1], body.get("errors").toString(), item[0]);
        }
      }
      server.verify(2, getRequestedFor(urlEqualTo("/token/info")));
    }
  }

  @Test
  @Tag("CORE-038")
  void nonObjectHttp200BodiesAreReturnedUnchanged() throws Exception {
    server.stubFor(get(urlEqualTo("/token/info"))
        .willReturn(aResponse().withStatus(200).withBody("[1]")));
    try (GistClient client = client(server.baseUrl(), 0, new TestSupport.RecordingPause())) {
      for (boolean async : new boolean[] {false, true}) {
        JsonNode body = tokenInfo(client, async);
        assertTrue(body.isArray());
        assertEquals(1, body.size());
        assertEquals(1, body.get(0).asInt());
      }
    }
    server.verify(2, getRequestedFor(urlEqualTo("/token/info")));
  }

  @Test
  @Tag("CORE-040")
  void http200ErrorIsAnApiError() throws Exception {
    server.stubFor(get(urlEqualTo("/token/info"))
        .willReturn(aResponse().withStatus(200).withBody(FAILURE)));
    try (GistClient client = client(server.baseUrl(), 0, new TestSupport.RecordingPause())) {
      UnprocessableEntityError syncError =
          assertThrows(UnprocessableEntityError.class, client::tokenInfo);
      assertInstanceOf(ApiError.class, syncError);
      Throwable asyncError = asyncFailure(client.tokenInfoAsync());
      assertInstanceOf(UnprocessableEntityError.class, asyncError);
      assertInstanceOf(ApiError.class, asyncError);
      assertFalse(asyncError.getClass().equals(Error.class));
    }
    server.verify(2, getRequestedFor(urlEqualTo("/token/info")));
  }
}
