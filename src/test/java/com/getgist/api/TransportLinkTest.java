package com.getgist.api;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.client.WireMock.urlMatching;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.verification.LoggedRequest;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

/** Package-private pagination link seam: configured origin, base path and hostile links. */
@ExtendWith(ExecutedCaseTracker.class)
class TransportLinkTest {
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

  @Tag("CORE-104")
  @Test
  void foreignAndRelativeLinksUseConfiguredOriginAndBasePathOnce() throws Exception {
    server.stubFor(get(urlEqualTo("/api/teams?page=2"))
        .willReturn(aResponse().withStatus(200).withBody("{\"teams\":[{\"id\":2}]}")));
    ClientConfig config = TestSupport.config(
        "tok", server.baseUrl() + "/api", Duration.ofSeconds(2), Duration.ofSeconds(2), 0);
    try (Transport transport = TestSupport.transport(config, new TestSupport.RecordingPause())) {
      Request template = Request.get("/teams").expect("teams").build();
      JsonNode foreign = transport.followLink(
          template, "https://evil.example/api/teams?page=2");
      assertEquals(2, foreign.get("teams").get(0).get("id").asInt());
      JsonNode relative = transport.followLinkAsync(template, "teams?page=2")
          .get(5, TimeUnit.SECONDS);
      assertEquals(2, relative.get("teams").get(0).get("id").asInt());
    }
    server.verify(2, getRequestedFor(urlEqualTo("/api/teams?page=2")));
    server.verify(0, getRequestedFor(urlEqualTo("/evil")));
  }

  @Tag("CORE-105")
  @Test
  void postSearchLinksRepostOriginalBodyAndMarker() throws Exception {
    server.stubFor(post(urlEqualTo("/conversations/search?page=2"))
        .willReturn(aResponse().withStatus(201).withBody("{\"conversations\":[{\"id\":9}]}")));
    ClientConfig config = TestSupport.config(server.baseUrl(), 0);
    try (Transport transport = TestSupport.transport(config, new TestSupport.RecordingPause())) {
      Request template = Request.post(
          "/conversations/search", TestSupport.map("filter_query", List.of())).expect("conversations").build();
      JsonNode result = transport.followLinkAsync(
          template, "https://evil.example/conversations/search?page=2")
          .get(5, TimeUnit.SECONDS);
      assertEquals(9, result.get("conversations").get(0).get("id").asInt());
    }
    server.verify(1, postRequestedFor(urlEqualTo("/conversations/search?page=2"))
        .withRequestBody(equalTo("{\"filter_query\":[]}"))
        .withHeader("Content-Type", equalTo("application/json")));
    server.verify(0, getRequestedFor(urlMatching(".*")));
  }

  @Test
  void resolveLinkPathKeepsHostileLinksOnConfiguredOrigin() {
    ClientConfig config = TestSupport.config(
        "tok", server.baseUrl() + "/api", Duration.ofSeconds(2), Duration.ofSeconds(2), 0);
    try (Transport transport = TestSupport.transport(config, new TestSupport.RecordingPause())) {
      Map<String, String> expected = new LinkedHashMap<>();
      expected.put("@evil.com/x", "/@evil.com/x");
      expected.put(".evil.com/x", "/.evil.com/x");
      expected.put("evil", "/evil");
      expected.put("x/../@evil.com", "/x/../@evil.com");
      expected.put("//evil.com/x", "/x");
      expected.put("https://evil.example/teams?page=2", "/teams?page=2");
      expected.put("https://evil.example/api/teams?page=2", "/teams?page=2");
      expected.put(
          "https://evil.example/teams?starting_after=abc%2Fdef&order_by=updated_at",
          "/teams?starting_after=abc%2Fdef&order_by=updated_at");
      expected.put("/api", "/");
      for (Map.Entry<String, String> item : expected.entrySet()) {
        assertEquals(item.getValue(), transport.resolveLinkPath(item.getKey()), item.getKey());
      }
    }
  }

  @Test
  void hostileRelativeLinkCompletesAgainstConfiguredServer() throws Exception {
    server.stubFor(get(urlEqualTo("/api/x"))
        .willReturn(aResponse().withStatus(200).withBody("{\"ok\":true}")));
    ClientConfig config = TestSupport.config(
        "tok", server.baseUrl() + "/api", Duration.ofSeconds(2), Duration.ofSeconds(2), 0);
    try (Transport transport = TestSupport.transport(config, new TestSupport.RecordingPause())) {
      Request template = Request.get("/teams").expect("teams").build();
      JsonNode result = transport.followLink(template, "//evil.com/x");
      assertTrue(result.get("ok").asBoolean());
    }
    server.verify(1, getRequestedFor(urlEqualTo("/api/x")));
  }

  @Test
  void invalidLinksRaiseBaseErrorBeforeIoWithoutLeakingToken() throws Exception {
    ClientConfig config = TestSupport.config(server.baseUrl(), 0);
    try (Transport transport = TestSupport.transport(config, new TestSupport.RecordingPause())) {
      Request template = Request.get("/teams").expect("teams").build();
      for (String link : java.util.Arrays.asList(
          null,
          "mailto:x",
          "ftp://api.getgist.com/teams",
          "evil.com:80/x",
          "http://exa mple.com/teams",
          "http:/teams",
          "://bad",
          "ftp://x.test/teams?page=2")) {
        Error error = assertThrows(Error.class, () -> transport.followLink(template, link));
        assertEquals(Error.class, error.getClass());
        assertTrue(error.getMessage().contains("Invalid pagination link"), String.valueOf(link));
        assertFalse(error.getMessage().contains("tok"));
      }
      assertThrows(
          Error.class, () -> transport.followLinkAsync(template, "mailto:x"));
    }
    server.verify(0, getRequestedFor(urlMatching(".*")));
  }
}
