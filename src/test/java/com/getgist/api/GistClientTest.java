package com.getgist.api;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.verification.LoggedRequest;
import java.lang.reflect.Method;
import java.lang.reflect.Parameter;
import java.time.Duration;
import java.util.Arrays;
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

/** Public GistClient configuration, readers, token info, headers, lifecycle and async seams. */
@ExtendWith(ExecutedCaseTracker.class)
class GistClientTest {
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

  private static JsonNode await(CompletableFuture<JsonNode> future) throws Exception {
    return future.get(5, TimeUnit.SECONDS);
  }

  private static Page awaitPage(CompletableFuture<Page> future) throws Exception {
    return future.get(5, TimeUnit.SECONDS);
  }

  private static Page teamsList(GistClient client, boolean async) throws Exception {
    return async ? awaitPage(client.teams().listAsync()) : client.teams().list();
  }

  private static JsonNode tokenInfo(GistClient client, boolean async) throws Exception {
    return async ? await(client.tokenInfoAsync()) : client.tokenInfo();
  }

  private static Throwable asyncFailure(CompletableFuture<?> future) throws Exception {
    try {
      future.get(5, TimeUnit.SECONDS);
      throw new AssertionError("Expected async failure");
    } catch (ExecutionException e) {
      return e.getCause();
    }
  }

  private static GistClient.Builder builder(String baseUrl, int maxRetries) {
    return TestSupport.clientBuilder(baseUrl, maxRetries, new TestSupport.RecordingPause());
  }

  @Test
  @Tag("CORE-001")
  void defaultsToPublicApiBaseUrl() {
    assertEquals("https://api.getgist.com", GistClient.DEFAULT_BASE_URL);
    try (GistClient client = GistClient.builder().accessToken("tok").build()) {
      assertEquals(GistClient.DEFAULT_BASE_URL, client.baseUrl());
    }
  }

  @Test
  @Tag("CORE-002")
  void rejectsNullToken() {
    IllegalArgumentException error = assertThrows(
        IllegalArgumentException.class,
        () -> GistClient.builder().build());
    assertEquals("access_token is required", error.getMessage());
    assertEquals(
        "access_token is required",
        assertThrows(
            IllegalArgumentException.class,
            () -> GistClient.builder().accessToken(null).build()).getMessage());
  }

  @Test
  @Tag("CORE-003")
  void rejectsBlankToken() {
    for (String token : List.of("", "   ")) {
      IllegalArgumentException error = assertThrows(
          IllegalArgumentException.class,
          () -> GistClient.builder().accessToken(token).build());
      assertEquals("access_token is required", error.getMessage());
    }
  }

  @Test
  @Tag("CORE-004")
  void normalizesTokensWithOrWithoutBearerPrefix() throws Exception {
    server.stubFor(get(urlEqualTo("/teams"))
        .willReturn(aResponse().withStatus(200).withBody("{\"teams\":[]}")));
    for (String token : List.of("tok", "Bearer tok", "bearer  tok")) {
      for (boolean async : new boolean[] {false, true}) {
        try (GistClient client = GistClient.builder()
            .accessToken(token)
            .baseUrl(server.baseUrl())
            .maxRetries(0)
            .hooks(TestSupport.hooks(new TestSupport.RecordingPause()))
            .build()) {
          assertEquals(0, teamsList(client, async).size());
        }
      }
    }
    List<LoggedRequest> requests =
        server.findAll(getRequestedFor(urlEqualTo("/teams")));
    assertEquals(6, requests.size());
    for (LoggedRequest request : requests) {
      assertEquals("Bearer tok", request.getHeader("Authorization"));
    }
  }

  @Test
  @Tag("CORE-005")
  void rejectsControlCharactersWithoutEchoingToken() {
    IllegalArgumentException error = assertThrows(
        IllegalArgumentException.class,
        () -> GistClient.builder().accessToken("secret-value\r\nX-Injected: evil").build());
    assertEquals("access_token contains invalid characters", error.getMessage());
    assertFalse(error.getMessage().contains("secret-value"));
    assertFalse(error.getMessage().contains("Injected"));
  }

  @Test
  @Tag("CORE-006")
  void stripsTrailingSlashFromBaseUrl() {
    try (GistClient client = GistClient.builder()
        .accessToken("tok")
        .baseUrl("https://example.test/")
        .build()) {
      assertEquals("https://example.test", client.baseUrl());
    }
  }

  @Test
  @Tag("CORE-007")
  void requestsUseBaseUrlWithOrWithoutTrailingSlash() throws Exception {
    server.stubFor(get(urlEqualTo("/teams"))
        .willReturn(aResponse().withStatus(200).withBody("{\"teams\":[]}")));
    for (String baseUrl : List.of("https://example.test/", "https://example.test")) {
      try (GistClient client = GistClient.builder()
          .accessToken("tok")
          .baseUrl(baseUrl)
          .maxRetries(0)
          .build()) {
        assertEquals("https://example.test", client.baseUrl());
      }
    }
    for (String suffix : List.of("/", "")) {
      for (boolean async : new boolean[] {false, true}) {
        try (GistClient client = TestSupport.clientBuilder(
                server.baseUrl() + suffix, 0, new TestSupport.RecordingPause()).build()) {
          assertEquals(0, teamsList(client, async).size());
        }
      }
    }
    server.verify(4, getRequestedFor(urlEqualTo("/teams")));
  }

  @Test
  @Tag("CORE-008")
  void rejectsInvalidBaseUrl() {
    for (String baseUrl : List.of("ftp://x", "nope")) {
      IllegalArgumentException error = assertThrows(
          IllegalArgumentException.class,
          () -> GistClient.builder().accessToken("tok").baseUrl(baseUrl).build());
      assertEquals("base_url must be an http(s) URL", error.getMessage());
    }
  }

  @Test
  @Tag("CORE-009")
  void rejectsBaseUrlWithCredentialsQueryOrFragment() {
    String message = "base_url must be an http(s) URL without credentials, query or fragment";
    for (String baseUrl : List.of("https://u:p@x.test", "https://x.test?a=1", "https://x.test#f")) {
      IllegalArgumentException error = assertThrows(
          IllegalArgumentException.class,
          () -> GistClient.builder().accessToken("tok").baseUrl(baseUrl).build());
      assertEquals(message, error.getMessage());
      assertFalse(error.getMessage().contains("u:p"));
    }
  }

  @Test
  @Tag("CORE-010")
  void rejectsNegativeMaxRetries() {
    assertThrows(
        IllegalArgumentException.class,
        () -> GistClient.builder().accessToken("tok").maxRetries(-1).build());
  }

  @Test
  @Tag("CORE-011")
  void exposesOnlyIntegerMaxRetriesSignature() {
    int count = 0;
    for (Method method : GistClient.Builder.class.getMethods()) {
      if (!method.getName().equals("maxRetries")) {
        continue;
      }
      count++;
      assertEquals(1, method.getParameterCount());
      assertEquals(int.class, method.getParameterTypes()[0]);
    }
    assertEquals(1, count);
    assertThrows(
        IllegalArgumentException.class,
        () -> GistClient.builder().accessToken("tok").maxRetries(-1).build());
  }

  @Test
  @Tag("CORE-012")
  void acceptsZeroMaxRetries() {
    try (GistClient client = GistClient.builder()
        .accessToken("tok")
        .maxRetries(0)
        .build()) {
      assertEquals("https://api.getgist.com", client.baseUrl());
    }
  }

  @Test
  @Tag("CORE-013")
  void rejectsNonPositiveTimeoutsAndKeepsDurationSignatures() {
    for (Duration value : Arrays.asList(Duration.ZERO, Duration.ofMillis(-1), null)) {
      IllegalArgumentException open = assertThrows(
          IllegalArgumentException.class,
          () -> GistClient.builder().accessToken("tok").openTimeout(value).build());
      assertEquals("open_timeout must be a positive number", open.getMessage());
      IllegalArgumentException read = assertThrows(
          IllegalArgumentException.class,
          () -> GistClient.builder().accessToken("tok").readTimeout(value).build());
      assertEquals("read_timeout must be a positive number", read.getMessage());
    }
    for (String name : List.of("openTimeout", "readTimeout")) {
      int count = 0;
      for (Method method : GistClient.Builder.class.getMethods()) {
        if (method.getName().equals(name)) {
          count++;
          assertEquals(1, method.getParameterCount());
          Parameter parameter = method.getParameters()[0];
          assertEquals(Duration.class, parameter.getType());
        }
      }
      assertEquals(1, count);
    }
  }

  @Test
  void positiveSubMillisecondReadTimeoutDoesNotDisableTimeouts() throws Exception {
    try (LocalHttpFixture fixture = LocalHttpFixture.stallHeaders();
         GistClient client = builder(fixture.baseUrl(), 0).readTimeout(Duration.ofNanos(1)).build()) {
      Throwable failure = asyncFailure(client.tokenInfoAsync());
      assertInstanceOf(ConnectionError.class, failure);
      assertEquals(1, fixture.connectionCount());
    }
  }

  @Test
  void veryLargePositiveTimeoutsAllowRequestsWithoutOverflow() throws Exception {
    server.stubFor(get(urlEqualTo("/token/info")).willReturn(aResponse().withStatus(200)
        .withBody("{\"workspace_id\":\"abc\"}")));
    for (Duration timeout : List.of(Duration.ofDays(200_000),
        Duration.ofSeconds(Long.MAX_VALUE), Duration.ofSeconds(Long.MAX_VALUE, 1))) {
      try (GistClient client = builder(server.baseUrl().replace("localhost", "127.0.0.1"), 0)
          .openTimeout(timeout).readTimeout(timeout).build()) {
        assertEquals("abc", client.tokenInfoAsync().get(5, TimeUnit.SECONDS)
            .get("workspace_id").asText());
      }
    }
  }

  @Test
  @Tag("CORE-014")
  void representationHidesAccessToken() {
    try (GistClient client = GistClient.builder().accessToken("tok").build()) {
      String text = client.toString();
      assertTrue(text.contains("https://api.getgist.com"), text);
      assertTrue(text.startsWith("#<GistClient "), text);
      assertFalse(text.contains("tok"), text);
    }
  }

  @Test
  @Tag("CORE-015")
  void representationShowsCustomBaseUrl() {
    try (GistClient client = GistClient.builder()
        .accessToken("tok")
        .baseUrl("https://example.test")
        .build()) {
      String text = client.toString();
      assertTrue(text.contains("https://example.test"), text);
      assertFalse(text.contains("tok"), text);
    }
  }

  @Test
  @Tag("CORE-016")
  void exposesNoTokenReader() {
    for (Method method : GistClient.class.getMethods()) {
      assertFalse(method.getName().equals("accessToken"), method.toString());
      assertFalse(method.getName().equals("token"), method.toString());
    }
  }

  @Test
  @Tag("CORE-017")
  void tokenInfoReturnsWholeBody() throws Exception {
    String body = "{\"workspace_id\":\"abc\",\"token_type\":\"api_key\",\"expires_in\":0}";
    server.stubFor(get(urlEqualTo("/token/info"))
        .willReturn(aResponse().withStatus(200).withBody(body)));
    try (GistClient client = builder(server.baseUrl(), 0).build()) {
      for (boolean async : new boolean[] {false, true}) {
        JsonNode result = tokenInfo(client, async);
        assertEquals("abc", result.get("workspace_id").asText());
        assertEquals("api_key", result.get("token_type").asText());
        assertEquals(0, result.get("expires_in").asInt());
      }
    }
    server.verify(2, getRequestedFor(urlEqualTo("/token/info")));
  }

  @Test
  @Tag("CORE-018")
  void tokenInfoRejectsHttp200ErrorsBody() throws Exception {
    server.stubFor(get(urlEqualTo("/token/info"))
        .willReturn(aResponse().withStatus(200).withBody("{\"errors\":[\"x\"]}")));
    try (GistClient client = builder(server.baseUrl(), 0).build()) {
      UnprocessableEntityError syncError = assertThrows(
          UnprocessableEntityError.class, client::tokenInfo);
      UnprocessableEntityError asyncError = assertInstanceOf(
          UnprocessableEntityError.class, asyncFailure(client.tokenInfoAsync()));
      assertEquals(200, syncError.getStatus());
      assertEquals(200, asyncError.getStatus());
    }
    server.verify(2, getRequestedFor(urlEqualTo("/token/info")));
  }

  @Test
  @Tag("CORE-019")
  void requestsSendAcceptUserAgentAndNoContentTypeOnGet() throws Exception {
    server.stubFor(get(urlEqualTo("/teams"))
        .willReturn(aResponse().withStatus(200).withBody("{\"teams\":[]}")));
    try (GistClient client = builder(server.baseUrl(), 0).build()) {
      for (boolean async : new boolean[] {false, true}) {
        teamsList(client, async);
      }
    }
    List<LoggedRequest> requests =
        server.findAll(getRequestedFor(urlEqualTo("/teams")));
    assertEquals(2, requests.size());
    for (LoggedRequest request : requests) {
      assertEquals("application/json", request.getHeader("Accept"));
      assertEquals("Bearer tok", request.getHeader("Authorization"));
      assertTrue(
          request.getHeader("User-Agent").startsWith("gist-api-java/1.0.0 java/"),
          request.getHeader("User-Agent"));
      assertFalse(request.containsHeader("Content-Type"));
    }
  }

  @Test
  @Tag("CORE-020")
  void firstTenResourceReadersAreBuiltOnce() {
    try (GistClient client = GistClient.builder().accessToken("tok").build()) {
      List<Resource> resources = List.of(
          client.contacts(),
          client.conversations(),
          client.events(),
          client.tags(),
          client.subscriptionTypes(),
          client.segments(),
          client.forms(),
          client.campaigns(),
          client.teams(),
          client.teammates());
      List<Resource> again = List.of(
          client.contacts(),
          client.conversations(),
          client.events(),
          client.tags(),
          client.subscriptionTypes(),
          client.segments(),
          client.forms(),
          client.campaigns(),
          client.teams(),
          client.teammates());
      for (int i = 0; i < resources.size(); i++) {
        assertSame(resources.get(i), again.get(i));
      }
      assertInstanceOf(Contacts.class, client.contacts());
      assertInstanceOf(Conversations.class, client.conversations());
      assertInstanceOf(Events.class, client.events());
      assertInstanceOf(Tags.class, client.tags());
      assertInstanceOf(SubscriptionTypes.class, client.subscriptionTypes());
      assertInstanceOf(Segments.class, client.segments());
      assertInstanceOf(Forms.class, client.forms());
      assertInstanceOf(Campaigns.class, client.campaigns());
      assertInstanceOf(Teams.class, client.teams());
      assertInstanceOf(Teammates.class, client.teammates());
    }
  }

  @Test
  @Tag("CORE-021")
  void remainingResourceReadersAreBuiltOnce() {
    try (GistClient client = GistClient.builder().accessToken("tok").build()) {
      assertSame(client.companies(), client.companies());
      assertSame(client.companyProperties(), client.companyProperties());
      assertSame(client.contactNotes(), client.contactNotes());
      assertSame(client.companyNotes(), client.companyNotes());
      assertSame(client.pipelines(), client.pipelines());
      assertSame(client.stages(), client.stages());
      assertSame(client.deals(), client.deals());
      assertSame(client.articles(), client.articles());
      assertSame(client.collections(), client.collections());
      assertSame(client.helpCenter(), client.helpCenter());
      assertSame(client.articleRedirects(), client.articleRedirects());
      assertSame(client.ticketTypes(), client.ticketTypes());
      assertSame(client.ticketStates(), client.ticketStates());
      assertSame(client.tickets(), client.tickets());
      assertSame(client.ideas(), client.ideas());
      assertSame(client.ideaIssues(), client.ideaIssues());
      assertSame(client.insights(), client.insights());
      assertSame(client.boards(), client.boards());
      assertSame(client.roadmap(), client.roadmap());
      assertSame(client.posts(), client.posts());
      assertSame(client.assets(), client.assets());
      assertSame(client.newsCenters(), client.newsCenters());
      assertSame(client.newsItems(), client.newsItems());
      assertSame(client.ecommerce(), client.ecommerce());
      assertInstanceOf(Companies.class, client.companies());
      assertInstanceOf(CompanyProperties.class, client.companyProperties());
      assertInstanceOf(Notes.class, client.contactNotes());
      assertInstanceOf(Notes.class, client.companyNotes());
      assertNotSame(client.contactNotes(), client.companyNotes());
      assertInstanceOf(Pipelines.class, client.pipelines());
      assertInstanceOf(Stages.class, client.stages());
      assertInstanceOf(Deals.class, client.deals());
      assertInstanceOf(Articles.class, client.articles());
      assertInstanceOf(Collections.class, client.collections());
      assertInstanceOf(HelpCenter.class, client.helpCenter());
      assertInstanceOf(ArticleRedirects.class, client.articleRedirects());
      assertInstanceOf(TicketTypes.class, client.ticketTypes());
      assertInstanceOf(TicketStates.class, client.ticketStates());
      assertInstanceOf(Tickets.class, client.tickets());
      assertInstanceOf(Ideas.class, client.ideas());
      assertInstanceOf(IdeaIssues.class, client.ideaIssues());
      assertInstanceOf(Insights.class, client.insights());
      assertInstanceOf(Boards.class, client.boards());
      assertInstanceOf(Roadmap.class, client.roadmap());
      assertInstanceOf(Posts.class, client.posts());
      assertInstanceOf(Assets.class, client.assets());
      assertInstanceOf(NewsCenters.class, client.newsCenters());
      assertInstanceOf(NewsItems.class, client.newsItems());
      assertInstanceOf(Ecommerce.class, client.ecommerce());
    }
  }

  @Test
  @Tag("CORE-022")
  void ecommerceNamespaceExposesSevenCachedResources() {
    try (GistClient client = GistClient.builder()
        .accessToken("secret-token-value")
        .build()) {
      Ecommerce ecommerce = client.ecommerce();
      assertSame(ecommerce.stores(), ecommerce.stores());
      assertSame(ecommerce.customers(), ecommerce.customers());
      assertSame(ecommerce.orders(), ecommerce.orders());
      assertSame(ecommerce.products(), ecommerce.products());
      assertSame(ecommerce.variants(), ecommerce.variants());
      assertSame(ecommerce.categories(), ecommerce.categories());
      assertSame(ecommerce.carts(), ecommerce.carts());
      assertInstanceOf(EcommerceStores.class, ecommerce.stores());
      assertInstanceOf(EcommerceCustomers.class, ecommerce.customers());
      assertInstanceOf(EcommerceOrders.class, ecommerce.orders());
      assertInstanceOf(EcommerceProducts.class, ecommerce.products());
      assertInstanceOf(EcommerceVariants.class, ecommerce.variants());
      assertInstanceOf(EcommerceCategories.class, ecommerce.categories());
      assertInstanceOf(EcommerceCarts.class, ecommerce.carts());
      assertEquals("#<Ecommerce>", ecommerce.toString());
      assertFalse(ecommerce.toString().contains("secret-token-value"));
      assertFalse(client.toString().contains("secret-token-value"));
    }
  }

  @Test
  void closeIsIdempotentRejectsRequestsAndFailsAsyncFutures() throws Exception {
    server.stubFor(get(urlEqualTo("/teams"))
        .willReturn(aResponse().withStatus(200).withBody("{\"teams\":[]}")));
    GistClient client = builder(server.baseUrl(), 0).build();
    assertEquals(0, client.teams().list().size());
    client.close();
    client.close();
    assertThrows(IllegalStateException.class, client::tokenInfo);
    Throwable asyncError = asyncFailure(client.tokenInfoAsync());
    assertInstanceOf(IllegalStateException.class, asyncError);
    server.verify(1, getRequestedFor(urlEqualTo("/teams")));
  }

  @Test
  void closeCancelsPendingMappedAsyncOperation() throws Exception {
    server.stubFor(get(urlEqualTo("/teams"))
        .willReturn(aResponse().withStatus(503).withBody("")));
    TestSupport.RecordingPause pause = new TestSupport.RecordingPause();
    pause.inline = false;
    GistClient client = TestSupport.clientBuilder(server.baseUrl(), 2, pause).build();
    CompletableFuture<Page> pending = client.teams().listAsync();
    assertTrue(pause.awaitScheduled(2, TimeUnit.SECONDS));
    assertFalse(pending.isDone());
    client.close();
    assertTrue(pending.isCancelled());
    Thread.sleep(100);
    server.verify(1, getRequestedFor(urlEqualTo("/teams")));
  }

  @Test
  void extensionSerializationFailureCompletesAsyncFutureExceptionally() throws Exception {
    try (GistClient client = builder(server.baseUrl(), 0).build()) {
      class Unserializable {
        public String getValue() {
          throw new IllegalStateException("cannot serialize");
        }
      }
      CompletableFuture<Page> future = client.conversations()
          .searchAsync(java.util.Collections.singletonList(new Unserializable()), null);
      Throwable failure = asyncFailure(future);
      assertInstanceOf(IllegalArgumentException.class, failure);
      assertThrows(
          IllegalArgumentException.class,
          () -> client.conversations().search(
              java.util.Collections.singletonList(new Unserializable()), null));
    }
    server.verify(0, postRequestedFor(urlEqualTo("/conversations/search")));
  }

  @Test
  void asyncApiFailureCompletesExceptionallyWithSameError() throws Exception {
    server.stubFor(get(urlEqualTo("/token/info"))
        .willReturn(aResponse().withStatus(404)
            .withHeader("X-Trace", "req-1")
            .withBody("{\"errors\":[{\"code\":\"not_found\",\"message\":\"Team not found\"}]}")));
    try (GistClient client = builder(server.baseUrl(), 0).build()) {
      NotFoundError syncError = assertThrows(NotFoundError.class, client::tokenInfo);
      Throwable failure = asyncFailure(client.tokenInfoAsync());
      NotFoundError asyncError = assertInstanceOf(NotFoundError.class, failure);
      assertEquals(syncError.getClass(), asyncError.getClass());
      assertEquals(syncError.getMessage(), asyncError.getMessage());
      assertEquals(syncError.getStatus(), asyncError.getStatus());
      assertEquals(syncError.getHeaders(), asyncError.getHeaders());
      assertEquals(syncError.getBody(), asyncError.getBody());
      assertEquals(syncError.getErrors(), asyncError.getErrors());
      assertEquals(syncError.getCode(), asyncError.getCode());
    }
    server.verify(2, getRequestedFor(urlEqualTo("/token/info")));
  }

  @Test
  void cancellationPropagatesFromMappedListFutureToOperation() throws Exception {
    TestSupport.RecordingPause pause = new TestSupport.RecordingPause();
    try (LocalHttpFixture fixture = LocalHttpFixture.stallHeaders()) {
      GistClient client = TestSupport.clientBuilder(fixture.baseUrl(), 2, pause).build();
      try {
        CompletableFuture<Page> future = client.teams().listAsync();
        assertTrue(fixture.awaitRequestReceived(2, TimeUnit.SECONDS));
        assertTrue(future.cancel(true));
        assertTrue(future.isCancelled());
        Thread.sleep(150);
        assertEquals(1, fixture.connectionCount());
        assertTrue(pause.delays.isEmpty());
      } finally {
        client.close();
      }
    }
  }

  @Test
  void thenApplyContinuationCallingSyncMethodDoesNotBlockReactor() throws Exception {
    server.stubFor(get(urlEqualTo("/teams"))
        .willReturn(aResponse().withStatus(200).withBody("{\"teams\":[]}")));
    server.stubFor(get(urlEqualTo("/token/info"))
        .willReturn(aResponse().withStatus(200).withBody("{\"workspace_id\":\"abc\"}")));
    try (GistClient client = builder(server.baseUrl(), 0).build()) {
      JsonNode token = client.teams().listAsync()
          .thenApply(page -> {
            assertEquals(0, page.size());
            return client.tokenInfo();
          })
          .get(3, TimeUnit.SECONDS);
      assertEquals("abc", token.get("workspace_id").asText());

      Page page = client.tokenInfoAsync()
          .thenApply(body -> {
            assertEquals("abc", body.get("workspace_id").asText());
            return client.teams().list();
          })
          .get(3, TimeUnit.SECONDS);
      assertEquals(0, page.size());
    }
    server.verify(2, getRequestedFor(urlEqualTo("/teams")));
    server.verify(2, getRequestedFor(urlEqualTo("/token/info")));
  }
}
