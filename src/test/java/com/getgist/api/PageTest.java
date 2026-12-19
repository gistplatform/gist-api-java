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
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.verification.LoggedRequest;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

/** Page collection, metadata, links, hostile URL safety, lazy paging and public list seams. */
@ExtendWith(ExecutedCaseTracker.class)
class PageTest {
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

  private static Page directPage(
      Transport transport, String bodyJson, String recordsKey, Request template) throws Exception {
    JsonNode body = bodyJson == null ? null : Json.parse(bodyJson);
    return new Page(transport, body, recordsKey, template);
  }

  private static Request getTemplate() {
    return Request.get("/teams").expect("teams").build();
  }

  private static Page direct(
      Transport transport, String bodyJson, Request template) throws Exception {
    return directPage(transport, bodyJson, "teams", template);
  }

  private static Page fetchNext(Page page, boolean async) throws Exception {
    if (!async) {
      return page.nextPage();
    }
    return page.nextPageAsync().get(5, TimeUnit.SECONDS);
  }

  private static Page teamsList(GistClient client, boolean async) throws Exception {
    return async ? client.teams().listAsync().get(5, TimeUnit.SECONDS) : client.teams().list();
  }

  private static List<Integer> ids(List<JsonNode> records) {
    List<Integer> ids = new ArrayList<>();
    for (JsonNode record : records) {
      ids.add(record.get("id").asInt());
    }
    return ids;
  }

  private static List<Integer> collect(Iterable<JsonNode> records) {
    List<Integer> ids = new ArrayList<>();
    for (JsonNode record : records) {
      ids.add(record.get("id").asInt());
    }
    return ids;
  }

  private static String pageWithNext(String link) {
    String escaped = link.replace("\\", "\\\\").replace("\"", "\\\"");
    return "{\"teams\":[{\"id\":1}],\"pages\":{\"next\":\"" + escaped + "\"}}";
  }

  private static Throwable asyncFailure(CompletableFuture<?> future) throws Exception {
    try {
      future.get(5, TimeUnit.SECONDS);
      throw new AssertionError("Expected async failure");
    } catch (ExecutionException e) {
      return e.getCause();
    }
  }

  private static GistClient client(String baseUrl, int maxRetries) {
    return TestSupport.clientBuilder(baseUrl, maxRetries, new TestSupport.RecordingPause()).build();
  }

  @Test
  @Tag("CORE-061")
  void directPageWrapsRecordsAndBehavesLikeCollection() throws Exception {
    TestSupport.RecordingPause pause = new TestSupport.RecordingPause();
    try (Transport transport = TestSupport.transport(
        TestSupport.config(server.baseUrl(), 0), pause)) {
      Page page = direct(transport,
          "{\"teams\":[{\"id\":1,\"name\":\"Support\"},{\"id\":2,\"name\":\"Sales\"}]}",
          getTemplate());
      assertEquals(2, page.size());
      assertFalse(page.isEmpty());
      assertEquals(1, page.get(0).get("id").asInt());
      assertEquals("Support", page.get(0).get("name").asText());
      assertEquals(2, page.records().size());
      assertEquals(List.of(1, 2), collect(page));
      assertEquals(List.of(1, 2), collect(page.records()));
      Iterator<JsonNode> iterator = page.iterator();
      assertEquals(1, iterator.next().get("id").asInt());
      assertEquals(2, iterator.next().get("id").asInt());
      assertFalse(iterator.hasNext());
    }
  }

  @Test
  @Tag("CORE-062")
  void recordsReturnsACopy() throws Exception {
    TestSupport.RecordingPause pause = new TestSupport.RecordingPause();
    try (Transport transport = TestSupport.transport(
        TestSupport.config(server.baseUrl(), 0), pause)) {
      Page page = direct(transport, "{\"teams\":[{\"id\":1}]}", getTemplate());
      List<JsonNode> copy = page.records();
      copy.add(Json.parse("{\"id\":2}"));
      assertEquals(1, page.size());
      assertEquals(1, page.records().size());
      assertEquals(1, page.records().get(0).get("id").asInt());
    }
  }

  @Test
  @Tag("CORE-063")
  void nonArrayRecordsIsEmpty() throws Exception {
    TestSupport.RecordingPause pause = new TestSupport.RecordingPause();
    try (Transport transport = TestSupport.transport(
        TestSupport.config(server.baseUrl(), 0), pause)) {
      Page page = direct(transport, "{\"teams\":{}}", getTemplate());
      assertTrue(page.isEmpty());
      assertEquals(0, page.size());
      assertEquals(0, page.records().size());
      assertNull(page.get(0));
    }
  }

  @Test
  @Tag("CORE-064")
  void nonObjectBodyIsEmpty() throws Exception {
    TestSupport.RecordingPause pause = new TestSupport.RecordingPause();
    try (Transport transport = TestSupport.transport(
        TestSupport.config(server.baseUrl(), 0), pause)) {
      for (String body : List.of("null", "[]")) {
        Page page = direct(transport, body, getTemplate());
        assertTrue(page.isEmpty());
        assertEquals(0, page.size());
        assertNull(page.get(0));
      }
      Page nullBody = directPage(transport, null, "teams", getTemplate());
      assertTrue(nullBody.isEmpty());
    }
  }

  @Test
  @Tag("CORE-065")
  void readsPaginationMetadataFromPages() throws Exception {
    TestSupport.RecordingPause pause = new TestSupport.RecordingPause();
    try (Transport transport = TestSupport.transport(
        TestSupport.config(server.baseUrl(), 0), pause)) {
      Page page = direct(transport,
          "{\"teams\":[],\"pages\":{\"next\":\"https://api.getgist.com/teams?page=2\"}}",
          getTemplate());
      assertEquals(
          "https://api.getgist.com/teams?page=2", page.pages().get("next").asText());
      assertTrue(page.hasNextPage());
    }
  }

  @Test
  @Tag("CORE-066")
  void fallsBackToPageMetadata() throws Exception {
    TestSupport.RecordingPause pause = new TestSupport.RecordingPause();
    try (Transport transport = TestSupport.transport(
        TestSupport.config(server.baseUrl(), 0), pause)) {
      Page page = direct(transport,
          "{\"teams\":[],\"pages\":null,\"page\":{\"next\":\"https://api.getgist.com/teams?page=2\"}}",
          getTemplate());
      assertEquals(
          "https://api.getgist.com/teams?page=2", page.pages().get("next").asText());
      assertTrue(page.hasNextPage());
    }
  }

  @Test
  @Tag("CORE-067")
  void absentMetadataGivesEmptyPagesAndNoNextPage() throws Exception {
    TestSupport.RecordingPause pause = new TestSupport.RecordingPause();
    try (Transport transport = TestSupport.transport(
        TestSupport.config(server.baseUrl(), 0), pause)) {
      Page page = direct(transport, "{\"teams\":[]}", getTemplate());
      assertEquals(0, page.pages().size());
      assertFalse(page.hasNextPage());
      assertNull(page.nextPage());
      assertNull(page.nextPageAsync().get(5, TimeUnit.SECONDS));
    }
    server.verify(0, getRequestedFor(urlMatching(".*")));
  }

  @Test
  @Tag("CORE-068")
  void nextMustBeNonEmptyString() throws Exception {
    TestSupport.RecordingPause pause = new TestSupport.RecordingPause();
    try (Transport transport = TestSupport.transport(
        TestSupport.config(server.baseUrl(), 0), pause)) {
      String[] bodies = {
          "{\"teams\":[],\"pages\":{\"next\":\"\"}}",
          "{\"teams\":[],\"pages\":{\"next\":123}}",
          "{\"teams\":[],\"pages\":{\"next\":\"https://api.getgist.com/teams?page=2\"}}"
      };
      boolean[] expected = {false, false, true};
      for (int i = 0; i < bodies.length; i++) {
        Page page = direct(transport, bodies[i], getTemplate());
        assertEquals(expected[i], page.hasNextPage(), bodies[i]);
      }
    }
  }

  @Test
  @Tag("CORE-069")
  void nextPageFetchesThroughPageRequestAndKeepsRecordsKey() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      server.resetAll();
      server.stubFor(get(urlEqualTo("/teams?page=2"))
          .willReturn(aResponse().withStatus(200)
              .withBody("{\"teams\":[{\"id\":2}],\"pages\":{}}")));
      TestSupport.RecordingPause pause = new TestSupport.RecordingPause();
      try (Transport transport = TestSupport.transport(
          TestSupport.config(server.baseUrl(), 0), pause)) {
        Page page = direct(transport,
            "{\"teams\":[{\"id\":1}],\"pages\":{\"next\":\"/teams?page=2\"}}",
            getTemplate());
        Page next = fetchNext(page, async);
        assertEquals(List.of(2), ids(next.records()));
        assertFalse(next.hasNextPage());
      }
      LoggedRequest request =
          server.findAll(getRequestedFor(urlEqualTo("/teams?page=2"))).get(0);
      assertTrue(request.getBodyAsString().isEmpty());
      assertFalse(request.containsHeader("Content-Type"));
    }
  }

  @Test
  @Tag("CORE-070")
  void nextPagePassesMethodAndRequestBody() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      server.resetAll();
      server.stubFor(post(urlEqualTo("/teams?page=2"))
          .willReturn(aResponse().withStatus(200)
              .withBody("{\"teams\":[{\"id\":2}],\"pages\":{}}")));
      TestSupport.RecordingPause pause = new TestSupport.RecordingPause();
      try (Transport transport = TestSupport.transport(
          TestSupport.config(server.baseUrl(), 0), pause)) {
        Request template = Request.post("/teams", TestSupport.map("a", 1))
            .expect("teams")
            .build();
        Page page = direct(transport,
            "{\"teams\":[{\"id\":1}],\"pages\":{\"next\":\"/teams?page=2\"}}",
            template);
        Page next = fetchNext(page, async);
        assertEquals(List.of(2), ids(next.records()));
      }
      server.verify(1, postRequestedFor(urlEqualTo("/teams?page=2"))
          .withRequestBody(equalTo("{\"a\":1}"))
          .withHeader("Content-Type", equalTo("application/json")));
      server.verify(0, getRequestedFor(urlMatching(".*")));
    }
  }

  @Test
  @Tag("CORE-071")
  void representationReportsOnlySizeAndNextPage() throws Exception {
    TestSupport.RecordingPause pause = new TestSupport.RecordingPause();
    try (Transport transport = TestSupport.transport(
        TestSupport.config(server.baseUrl(), 0), pause)) {
      Page page = direct(transport,
          "{\"teams\":[{\"name\":\"Ada\"}],\"pages\":{\"next\":\"https://api.getgist.com/teams?page=2\"}}",
          getTemplate());
      String text = page.toString();
      assertTrue(text.contains("size=1"), text);
      assertTrue(text.contains("next_page=true"), text);
      assertFalse(text.contains("Ada"), text);
    }
  }

  @Test
  @Tag("CORE-072")
  void automaticIterationYieldsAllPagesInOrderForSyncAndAsyncDemand() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      server.resetAll();
      server.stubFor(get(urlEqualTo("/teams?page=2"))
          .willReturn(aResponse().withStatus(200)
              .withBody("{\"teams\":[{\"id\":3}],\"pages\":{\"next\":\"/teams?page=3\"}}")));
      server.stubFor(get(urlEqualTo("/teams?page=3"))
          .willReturn(aResponse().withStatus(200)
              .withBody("{\"teams\":[{\"id\":4}],\"pages\":{}}")));
      TestSupport.RecordingPause pause = new TestSupport.RecordingPause();
      try (Transport transport = TestSupport.transport(
          TestSupport.config(server.baseUrl(), 0), pause)) {
        Page page = direct(transport,
            "{\"teams\":[{\"id\":1},{\"id\":2}],\"pages\":{\"next\":\"/teams?page=2\"}}",
            getTemplate());
        List<Integer> seen = new ArrayList<>();
        if (!async) {
          seen.addAll(collect(page.autoPagingIterable()));
        } else {
          Page current = page;
          while (current != null) {
            seen.addAll(ids(current.records()));
            current = current.hasNextPage()
                ? current.nextPageAsync().get(5, TimeUnit.SECONDS)
                : null;
          }
        }
        assertEquals(List.of(1, 2, 3, 4), seen);
      }
      server.verify(1, getRequestedFor(urlEqualTo("/teams?page=2")));
      server.verify(1, getRequestedFor(urlEqualTo("/teams?page=3")));
    }
  }

  @Test
  @Tag("CORE-073")
  void automaticIterationIsLazy() throws Exception {
    server.stubFor(get(urlEqualTo("/teams?page=2"))
        .willReturn(aResponse().withStatus(200)
            .withBody("{\"teams\":[{\"id\":2}],\"pages\":{}}")));
    TestSupport.RecordingPause pause = new TestSupport.RecordingPause();
    try (Transport transport = TestSupport.transport(
        TestSupport.config(server.baseUrl(), 0), pause)) {
      Page page = direct(transport,
          "{\"teams\":[{\"id\":1}],\"pages\":{\"next\":\"/teams?page=2\"}}",
          getTemplate());
      Iterable<JsonNode> iterable = page.autoPagingIterable();
      Iterator<JsonNode> iterator = iterable.iterator();
      server.verify(0, getRequestedFor(urlMatching(".*")));
      assertTrue(iterator.hasNext());
      server.verify(0, getRequestedFor(urlMatching(".*")));
      assertEquals(1, iterator.next().get("id").asInt());
      server.verify(0, getRequestedFor(urlMatching(".*")));
      assertEquals(2, iterator.next().get("id").asInt());
      assertFalse(iterator.hasNext());
    }
    server.verify(1, getRequestedFor(urlEqualTo("/teams?page=2")));
  }

  @Test
  void failedPageDoesNotBecomeEndOfIterationOrReplayTheRequest() throws Exception {
    server.stubFor(get(urlEqualTo("/teams?page=2")).willReturn(aResponse().withStatus(500)));
    try (Transport transport = TestSupport.transport(
        TestSupport.config(server.baseUrl(), 0), new TestSupport.RecordingPause())) {
      Page page = direct(transport,
          "{\"teams\":[],\"pages\":{\"next\":\"/teams?page=2\"}}", getTemplate());
      Iterator<JsonNode> iterator = page.autoPagingIterable().iterator();
      ServerError failure = assertThrows(ServerError.class, iterator::hasNext);
      org.junit.jupiter.api.Assertions.assertSame(failure, assertThrows(ServerError.class, iterator::next));
    }
    server.verify(1, getRequestedFor(urlEqualTo("/teams?page=2")));
  }

  @Test
  @Tag("CORE-074")
  void automaticIterationStopsWhenNextLinkRepeats() throws Exception {
    server.stubFor(get(urlEqualTo("/teams?page=2"))
        .willReturn(aResponse().withStatus(200)
            .withBody("{\"teams\":[{\"id\":2}],\"pages\":{\"next\":\"/teams?page=2\"}}")));
    TestSupport.RecordingPause pause = new TestSupport.RecordingPause();
    try (Transport transport = TestSupport.transport(
        TestSupport.config(server.baseUrl(), 0), pause)) {
      Page page = direct(transport,
          "{\"teams\":[{\"id\":1}],\"pages\":{\"next\":\"/teams?page=2\"}}",
          getTemplate());
      assertEquals(List.of(1, 2), collect(page.autoPagingIterable()));
    }
    server.verify(1, getRequestedFor(urlEqualTo("/teams?page=2")));
  }

  @Test
  @Tag("CORE-075")
  void teamsListReturnsPageWithMetadata() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      server.resetAll();
      server.stubFor(get(urlEqualTo("/teams"))
          .willReturn(aResponse().withStatus(200).withBody(
              "{\"teams\":[{\"id\":1,\"name\":\"Support\"}],\"pages\":{\"next\":\"https://api.getgist.com/teams?page=2\"}}")));
      try (GistClient client = client(server.baseUrl(), 0)) {
        Page page = teamsList(client, async);
        assertEquals(1, page.size());
        assertEquals("Support", page.get(0).get("name").asText());
        assertTrue(page.hasNextPage());
      }
      server.verify(1, getRequestedFor(urlEqualTo("/teams")));
    }
  }

  @Test
  @Tag("CORE-076")
  void teamsListHandlesEmptyTeamsObject() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      server.resetAll();
      server.stubFor(get(urlEqualTo("/teams"))
          .willReturn(aResponse().withStatus(200).withBody("{\"teams\":{}}")));
      try (GistClient client = client(server.baseUrl(), 0)) {
        Page page = teamsList(client, async);
        assertTrue(page.isEmpty());
        assertEquals(0, page.records().size());
        assertFalse(page.hasNextPage());
      }
      server.verify(1, getRequestedFor(urlEqualTo("/teams")));
    }
  }

  @Test
  @Tag("CORE-077")
  void teamsListFollowsPageModeNextLink() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      server.resetAll();
      server.stubFor(get(urlEqualTo("/teams"))
          .willReturn(aResponse().withStatus(200).withBody(
              "{\"teams\":[{\"id\":1}],\"pages\":{\"next\":\"https://api.getgist.com/teams?page=2\"}}")));
      server.stubFor(get(urlEqualTo("/teams?page=2"))
          .willReturn(aResponse().withStatus(200)
              .withBody("{\"teams\":[{\"id\":2}],\"pages\":{}}")));
      try (GistClient client = client(server.baseUrl(), 0)) {
        Page first = teamsList(client, async);
        Page second = fetchNext(first, async);
        assertEquals(List.of(2), ids(second.records()));
        assertFalse(second.hasNextPage());
        assertNull(fetchNext(second, async));
      }
      server.verify(1, getRequestedFor(urlEqualTo("/teams?page=2")));
    }
  }

  @Test
  @Tag("CORE-078")
  void teamsListFollowsCursorLinkWithQuery() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      server.resetAll();
      String nextUrl = "https://api.getgist.com/teams?starting_after=abc&order_by=updated_at";
      server.stubFor(get(urlEqualTo("/teams"))
          .willReturn(aResponse().withStatus(200).withBody(
              "{\"teams\":[{\"id\":1}],\"page\":{\"next\":\"" + nextUrl + "\"}}")));
      server.stubFor(get(urlEqualTo("/teams?starting_after=abc&order_by=updated_at"))
          .willReturn(aResponse().withStatus(200)
              .withBody("{\"teams\":[{\"id\":2}],\"page\":{}}")));
      try (GistClient client = client(server.baseUrl(), 0)) {
        Page second = fetchNext(teamsList(client, async), async);
        assertEquals(List.of(2), ids(second.records()));
        assertFalse(second.hasNextPage());
      }
      server.verify(1, getRequestedFor(
          urlEqualTo("/teams?starting_after=abc&order_by=updated_at")));
    }
  }

  @Test
  @Tag("CORE-079")
  void teamsListRequestsForeignLinkAgainstBaseUrl() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      server.resetAll();
      server.stubFor(get(urlEqualTo("/teams"))
          .willReturn(aResponse().withStatus(200).withBody(
              "{\"teams\":[{\"id\":1}],\"pages\":{\"next\":\"https://evil.example/teams?page=2\"}}")));
      server.stubFor(get(urlEqualTo("/teams?page=2"))
          .willReturn(aResponse().withStatus(200)
              .withBody("{\"teams\":[{\"id\":2}],\"pages\":{}}")));
      try (GistClient client = client(server.baseUrl(), 0)) {
        Page second = fetchNext(teamsList(client, async), async);
        assertEquals(List.of(2), ids(second.records()));
      }
      server.verify(1, getRequestedFor(urlEqualTo("/teams?page=2")));
    }
  }

  @Test
  @Tag("CORE-080")
  void teamsListAutoPagesThroughThreePages() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      server.resetAll();
      server.stubFor(get(urlEqualTo("/teams"))
          .willReturn(aResponse().withStatus(200).withBody(
              "{\"teams\":[{\"id\":1}],\"pages\":{\"next\":\"https://api.getgist.com/teams?page=2\"}}")));
      server.stubFor(get(urlEqualTo("/teams?page=2"))
          .willReturn(aResponse().withStatus(200).withBody(
              "{\"teams\":[{\"id\":2}],\"pages\":{\"next\":\"https://api.getgist.com/teams?page=3\"}}")));
      server.stubFor(get(urlEqualTo("/teams?page=3"))
          .willReturn(aResponse().withStatus(200)
              .withBody("{\"teams\":[{\"id\":3}],\"pages\":{}}")));
      try (GistClient client = client(server.baseUrl(), 0)) {
        Page page = teamsList(client, async);
        List<Integer> seen = new ArrayList<>();
        if (!async) {
          seen.addAll(collect(page.autoPagingIterable()));
        } else {
          Page current = page;
          while (current != null) {
            seen.addAll(ids(current.records()));
            current = current.hasNextPage()
                ? current.nextPageAsync().get(5, TimeUnit.SECONDS)
                : null;
          }
        }
        assertEquals(List.of(1, 2, 3), seen);
      }
      server.verify(1, getRequestedFor(urlEqualTo("/teams?page=2")));
      server.verify(1, getRequestedFor(urlEqualTo("/teams?page=3")));
    }
  }

  @Test
  @Tag("CORE-081")
  void teamsListAutoPagingStopsOnRepeatedLinkInChain() throws Exception {
    server.stubFor(get(urlEqualTo("/teams"))
        .willReturn(aResponse().withStatus(200).withBody(
            "{\"teams\":[{\"id\":1}],\"pages\":{\"next\":\"https://api.getgist.com/teams?page=2\"}}")));
    server.stubFor(get(urlEqualTo("/teams?page=2"))
        .willReturn(aResponse().withStatus(200).withBody(
            "{\"teams\":[{\"id\":2}],\"pages\":{\"next\":\"https://api.getgist.com/teams?page=3\"}}")));
    server.stubFor(get(urlEqualTo("/teams?page=3"))
        .willReturn(aResponse().withStatus(200).withBody(
            "{\"teams\":[{\"id\":3}],\"pages\":{\"next\":\"https://api.getgist.com/teams?page=2\"}}")));
    try (GistClient client = client(server.baseUrl(), 0)) {
      Page page = client.teams().list();
      assertEquals(List.of(1, 2, 3), collect(page.autoPagingIterable()));
    }
    server.verify(1, getRequestedFor(urlEqualTo("/teams?page=2")));
    server.verify(1, getRequestedFor(urlEqualTo("/teams?page=3")));
  }

  @Test
  void nextPageAsyncCancellationPropagatesToOperation() throws Exception {
    TestSupport.RecordingPause pause = new TestSupport.RecordingPause();
    try (ScriptedHttpFixture fixture = new ScriptedHttpFixture(
        ScriptedHttpFixture.respond(200, pageWithNext("/teams?page=2")),
        ScriptedHttpFixture.stall())) {
      try (GistClient client = TestSupport.clientBuilder(
          fixture.baseUrl(), 2, pause).build()) {
        Page page = client.teams().list();
        CompletableFuture<Page> pending = page.nextPageAsync();
        assertTrue(fixture.awaitRequestCount(2, 2, TimeUnit.SECONDS));
        assertTrue(pending.cancel(true));
        assertTrue(pending.isCancelled());
        Thread.sleep(150);
        assertEquals(2, fixture.connectionCount());
        assertTrue(pause.delays.isEmpty());
      }
    }
  }

  private void assertHostileLinkUsesConfiguredOriginOnly(String link, String expectedPath)
      throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      try (ScriptedHttpFixture fixture = new ScriptedHttpFixture(
          ScriptedHttpFixture.respond(200, pageWithNext(link)),
          ScriptedHttpFixture.respond(200, "{\"teams\":[{\"id\":2}],\"pages\":{}}"))) {
        try (GistClient client = client(fixture.baseUrl(), 0)) {
          Page second = fetchNext(teamsList(client, async), async);
          assertEquals(List.of(2), ids(second.records()));
        }
        List<String> requests = fixture.requests();
        assertEquals(2, requests.size(), link);
        assertEquals("GET /teams HTTP/1.1", requests.get(0).split("\r\n")[0]);
        assertEquals("GET " + expectedPath + " HTTP/1.1", requests.get(1).split("\r\n")[0]);
      }
    }
  }

  @Test
  @Tag("CORE-082")
  void hostileAtEvilLinkUsesConfiguredOrigin() throws Exception {
    assertHostileLinkUsesConfiguredOriginOnly("@evil.com/x", "/@evil.com/x");
  }

  @Test
  @Tag("CORE-083")
  void hostileDotEvilLinkUsesConfiguredOrigin() throws Exception {
    assertHostileLinkUsesConfiguredOriginOnly(".evil.com/x", "/.evil.com/x");
  }

  @Test
  @Tag("CORE-084")
  void relativeEvilLinkUsesConfiguredOrigin() throws Exception {
    assertHostileLinkUsesConfiguredOriginOnly("evil", "/evil");
  }

  @Test
  @Tag("CORE-085")
  void dotSegmentHostileLinkIsRequestedLiterallyAgainstBaseUrl() throws Exception {
    assertHostileLinkUsesConfiguredOriginOnly("x/../@evil.com", "/x/../@evil.com");
  }

  @Test
  @Tag("CORE-086")
  void foreignHostLinkUsesConfiguredOrigin() throws Exception {
    assertHostileLinkUsesConfiguredOriginOnly(
        "https://evil.com/teams?page=2", "/teams?page=2");
  }

  @Test
  @Tag("CORE-087")
  void protocolRelativeLinkUsesConfiguredOrigin() throws Exception {
    assertHostileLinkUsesConfiguredOriginOnly("//evil.com/x", "/x");
  }

  private void assertInvalidLinkRejectedAfterInitialRequest(String link, boolean checkTokenLeak)
      throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      server.resetAll();
      server.stubFor(get(urlEqualTo("/teams"))
          .willReturn(aResponse().withStatus(200).withBody(pageWithNext(link))));
      try (GistClient client = TestSupport.clientBuilder(
          server.baseUrl(), 0, new TestSupport.RecordingPause()).build()) {
        Page page = teamsList(client, async);
        if (!async) {
          Error error = assertThrows(Error.class, page::nextPage);
          assertEquals(Error.class, error.getClass());
          assertTrue(error.getMessage().contains("Invalid pagination link"), error.getMessage());
          if (checkTokenLeak) {
            assertFalse(error.getMessage().contains("tok"), error.getMessage());
          }
        } else {
          Throwable failure = asyncFailure(page.nextPageAsync());
          assertEquals(Error.class, failure.getClass());
          assertTrue(
              failure.getMessage().contains("Invalid pagination link"), failure.getMessage());
          if (checkTokenLeak) {
            assertFalse(failure.getMessage().contains("tok"), failure.getMessage());
          }
        }
      }
      server.verify(1, getRequestedFor(urlMatching(".*")));
      server.verify(1, getRequestedFor(urlEqualTo("/teams")));
    }
  }

  @Test
  @Tag("CORE-088")
  void mailtoLinkRaisesErrorOnlyAfterInitialRequest() throws Exception {
    assertInvalidLinkRejectedAfterInitialRequest("mailto:x", false);
  }

  @Test
  @Tag("CORE-089")
  void evilPortSchemeLinkRaisesErrorOnlyAfterInitialRequest() throws Exception {
    assertInvalidLinkRejectedAfterInitialRequest("evil.com:80/x", false);
  }

  @Test
  @Tag("CORE-090")
  void ftpLinkRaisesErrorOnlyAfterInitialRequest() throws Exception {
    assertInvalidLinkRejectedAfterInitialRequest("ftp://api.getgist.com/teams", false);
  }

  @Test
  @Tag("CORE-091")
  void unparseableLinkRaisesErrorWithoutLeakingToken() throws Exception {
    assertInvalidLinkRejectedAfterInitialRequest("http://exa mple.com/teams", true);
  }
}
