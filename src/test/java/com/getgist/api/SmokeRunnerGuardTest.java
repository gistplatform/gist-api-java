package com.getgist.api;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.anyRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.anyUrl;
import static com.github.tomakehurst.wiremock.client.WireMock.deleteRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.patchRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.putRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.github.tomakehurst.wiremock.WireMockServer;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Offline fixture tests for the live smoke runner identity guard and environment contract. */
class SmokeRunnerGuardTest {
  private static final String FAKE_TOKEN = "test-token-not-live";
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
  void missingApiKeyExitsUsageWithNoRequests() throws Exception {
    FixtureFactory factory = new FixtureFactory(server.baseUrl(), 0);
    Result result = run(factory, env(), new String[0]);
    assertEquals(2, result.code);
    assertTrue(result.err.contains("usage: GIST_API_KEY="));
    assertTrue(result.out.isEmpty());
    assertTrue(factory.baseUrls.isEmpty());
    server.verify(0, anyRequestedFor(anyUrl()));
  }

  @Test
  void blankApiKeyExitsUsageWithNoRequests() throws Exception {
    FixtureFactory factory = new FixtureFactory(server.baseUrl(), 0);
    Result result = run(factory, env("GIST_API_KEY", "   "), new String[0]);
    assertEquals(2, result.code);
    assertTrue(result.err.contains("usage: GIST_API_KEY="));
    assertTrue(result.out.isEmpty());
    assertTrue(factory.baseUrls.isEmpty());
    server.verify(0, anyRequestedFor(anyUrl()));
  }

  @Test
  void endpointArgumentsAreRejectedWithNoRequests() throws Exception {
    FixtureFactory factory = new FixtureFactory(server.baseUrl(), 0);
    Result result = run(
        factory,
        env("GIST_API_KEY", FAKE_TOKEN),
        new String[] {"--base-url", "https://evil.example"});
    assertEquals(2, result.code);
    assertTrue(result.err.contains("usage: GIST_API_KEY="));
    assertTrue(result.out.isEmpty());
    assertTrue(factory.baseUrls.isEmpty());
    server.verify(0, anyRequestedFor(anyUrl()));
  }

  @Test
  void malformedApiKeyFailsLocallyWithoutRequestsOrLeak() throws Exception {
    FixtureFactory factory = new FixtureFactory(server.baseUrl(), 0);
    String badToken = "secret-token\r\nX-Injected: 1";
    Result result = run(factory, env("GIST_API_KEY", badToken), new String[0]);
    assertEquals(2, result.code);
    assertTrue(result.err.contains("abort: invalid configuration"));
    assertFalse(result.out.contains(badToken));
    assertFalse(result.err.contains(badToken));
    assertFalse(result.err.contains("X-Injected"));
    assertFalse(result.err.contains("secret-token"));
    server.verify(0, anyRequestedFor(anyUrl()));
  }

  @Test
  void malformedIdentityResponsesAbortWithZeroWritesAndNoLeak() throws Exception {
    assertAbortWithoutWrites("{}", 200, "abort: workspace identity mismatch", null);
    assertAbortWithoutWrites(
        "{\"workspace_id\":\"other\",\"secret\":\"secret-payload\"}",
        200,
        "abort: workspace identity mismatch",
        "secret-payload");
    assertAbortWithoutWrites(
        "{\"workspace_id\":\"4uowcpnl \",\"secret\":\"secret-payload\"}",
        200,
        "abort: workspace identity mismatch",
        "secret-payload");
    assertAbortWithoutWrites(
        "{\"workspace_id\":\"4UOWCPNL\"}",
        200,
        "abort: workspace identity mismatch",
        null);
    assertAbortWithoutWrites(
        "{\"workspace_id\":123}", 200, "abort: workspace identity mismatch", null);
    assertAbortWithoutWrites(
        "{\"workspace_id\":null}", 200, "abort: workspace identity mismatch", null);
    assertAbortWithoutWrites("[]", 200, "abort: workspace identity mismatch", null);
    assertAbortWithoutWrites("null", 200, "abort: workspace identity mismatch", null);
    assertAbortWithoutWrites("", 200, "abort: workspace identity mismatch", null);
    assertAbortWithoutWrites(
        "not-json secret-payload", 200, "abort: token_info failed", "secret-payload");
    assertAbortWithoutWrites(
        "{\"errors\":[{\"message\":\"broken\"}]}",
        200,
        "abort: token_info failed",
        null);
  }

  @Test
  void failedIdentityResponsesAbortWithZeroWritesAndNoLeak() throws Exception {
    assertAbortWithoutWrites(
        "{\"errors\":[{\"message\":\"bad test-token-not-live secret-payload\"}]}",
        401,
        "abort: token_info failed",
        "secret-payload");
    assertAbortWithoutWrites(
        "{\"message\":\"server error secret-payload\"}",
        500,
        "abort: token_info failed",
        "secret-payload");
    assertAbortWithoutWrites(
        "{\"workspace_id\":\"4uowcpnl\",\"secret\":\"secret-payload\"}",
        503,
        "abort: token_info failed",
        "secret-payload");
  }

  @Test
  void redirectOnIdentityCheckAbortsWithoutFollowingOrLeaking() throws Exception {
    server.stubFor(get(urlEqualTo("/token/info"))
        .willReturn(aResponse()
            .withStatus(302)
            .withHeader("Location", server.baseUrl() + "/redirected")
            .withBody("{\"workspace_id\":\"4uowcpnl\",\"secret\":\"secret-payload\"}")));
    server.stubFor(get(urlEqualTo("/redirected"))
        .willReturn(aResponse().withStatus(200)
            .withBody("{\"workspace_id\":\"4uowcpnl\"}")));
    FixtureFactory factory = new FixtureFactory(server.baseUrl(), 0);
    Result result = run(factory, env("GIST_API_KEY", FAKE_TOKEN), new String[0]);
    assertEquals(1, result.code);
    assertTrue(result.err.contains("abort: token_info failed"));
    assertTrue(result.out.isEmpty());
    assertFalse(result.out.contains("secret-payload"));
    assertFalse(result.err.contains("secret-payload"));
    assertFalse(result.err.contains(FAKE_TOKEN));
    assertFalse(result.err.contains("Authorization"));
    assertFalse(result.err.contains("Bearer"));
    assertEquals(List.of(SmokeRunner.BASE_URL), factory.baseUrls);
    assertOnlyIdentityGet(1);
    server.verify(0, getRequestedFor(urlEqualTo("/redirected")));
  }

  @Test
  void connectionFailureAbortsWithZeroWritesAndNoLeak() throws Exception {
    try (LocalHttpFixture fixture = LocalHttpFixture.closeWithoutResponse()) {
      FixtureFactory factory = new FixtureFactory(fixture.baseUrl(), 0);
      Result result = run(factory, env("GIST_API_KEY", FAKE_TOKEN), new String[0]);
      assertEquals(1, result.code);
      assertTrue(result.err.contains("abort: token_info failed"));
      assertTrue(result.out.isEmpty());
      assertFalse(result.err.contains(FAKE_TOKEN));
      assertFalse(result.err.contains("Authorization"));
      assertFalse(result.err.contains("Bearer"));
      assertEquals(List.of(SmokeRunner.BASE_URL), factory.baseUrls);
      assertEquals(1, fixture.requests().size());
      assertTrue(fixture.requests().get(0).startsWith("GET /token/info "));
    }
  }

  @Test
  void baseUrlIsFixedAndOtherEnvironmentVariablesAreIgnored() throws Exception {
    server.stubFor(get(urlEqualTo("/token/info"))
        .willReturn(aResponse().withStatus(200).withBody("{\"workspace_id\":\"other\"}")));
    FixtureFactory factory = new FixtureFactory(server.baseUrl(), 0);
    Map<String, String> env = env("GIST_API_KEY", FAKE_TOKEN);
    env.put("GIST_API_BASE_URL", "https://evil.example");
    Result result = run(factory, env, new String[0]);
    assertEquals(1, result.code);
    assertEquals(List.of("https://api.getgist.com"), factory.baseUrls);
    assertEquals(List.of(FAKE_TOKEN), factory.tokens);
    assertTrue(result.err.contains("abort: workspace identity mismatch"));
    assertOnlyIdentityGet(1);
  }

  @Test
  void validIdentityProceedsToSmokeWritesAndReportsWithoutLeaks() throws Exception {
    server.stubFor(get(urlEqualTo("/token/info"))
        .willReturn(aResponse().withStatus(200)
            .withBody("{\"workspace_id\":\"4uowcpnl\",\"secret\":\"secret-payload\"}")));
    FixtureFactory factory = new FixtureFactory(server.baseUrl(), 0);
    Result result = run(factory, env("GIST_API_KEY", FAKE_TOKEN), new String[0]);
    assertEquals(1, result.code);
    assertTrue(result.err.isEmpty(), result.err);
    assertTrue(result.out.contains("counts: passed="));
    assertTrue(result.out.contains("failed="));
    assertTrue(result.out.contains(
        "skip: collections.update: the API returns 500 until convertfox-external-api#97 is fixed"));
    assertFalse(result.out.contains(FAKE_TOKEN));
    assertFalse(result.out.contains("secret-payload"));
    assertFalse(result.out.contains("Authorization"));
    assertFalse(result.out.contains("Bearer"));
    assertTrue(server.findAll(postRequestedFor(anyUrl())).size() > 0);
    assertEquals(List.of(SmokeRunner.BASE_URL), factory.baseUrls);
  }

  private static void assertAbortWithoutWrites(
      String body, int status, String expectedAbort, String forbidden) throws Exception {
    server.resetAll();
    server.stubFor(get(urlEqualTo("/token/info"))
        .willReturn(aResponse().withStatus(status).withBody(body)));
    FixtureFactory factory = new FixtureFactory(server.baseUrl(), 0);
    Result result = run(
        factory,
        env("GIST_API_KEY", FAKE_TOKEN, "GIST_API_BASE_URL", "https://evil.example"),
        new String[0]);
    assertEquals(1, result.code, "exit code for " + expectedAbort);
    assertTrue(result.err.contains(expectedAbort), result.err);
    assertTrue(result.out.isEmpty(), result.out);
    assertFalse(result.err.contains(FAKE_TOKEN), result.err);
    assertFalse(result.out.contains(FAKE_TOKEN));
    assertFalse(result.err.contains("Authorization"), result.err);
    assertFalse(result.err.contains("Bearer"), result.err);
    if (forbidden != null) {
      assertFalse(result.err.contains(forbidden), result.err);
      assertFalse(result.out.contains(forbidden));
    }
    assertEquals(List.of("https://api.getgist.com"), factory.baseUrls);
    assertOnlyIdentityGet(1);
  }

  private static void assertOnlyIdentityGet(int expectedCount) {
    server.verify(expectedCount, getRequestedFor(urlEqualTo("/token/info")));
    server.verify(0, postRequestedFor(anyUrl()));
    server.verify(0, patchRequestedFor(anyUrl()));
    server.verify(0, deleteRequestedFor(anyUrl()));
    server.verify(0, putRequestedFor(anyUrl()));
    assertEquals(expectedCount, server.findAll(anyRequestedFor(anyUrl())).size());
  }

  private static Map<String, String> env(String... keyValues) {
    Map<String, String> result = new LinkedHashMap<>();
    for (int i = 0; i < keyValues.length; i += 2) {
      result.put(keyValues[i], keyValues[i + 1]);
    }
    return result;
  }

  private static Result run(
      FixtureFactory factory, Map<String, String> env, String[] args) throws Exception {
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    ByteArrayOutputStream err = new ByteArrayOutputStream();
    int code;
    try (PrintStream outStream = new PrintStream(out, true, StandardCharsets.UTF_8.name());
        PrintStream errStream = new PrintStream(err, true, StandardCharsets.UTF_8.name())) {
      code = SmokeRunner.runCli(env, args, outStream, errStream, factory);
    }
    return new Result(
        code,
        new String(out.toByteArray(), StandardCharsets.UTF_8),
        new String(err.toByteArray(), StandardCharsets.UTF_8));
  }

  private static final class Result {
    final int code;
    final String out;
    final String err;

    Result(int code, String out, String err) {
      this.code = code;
      this.out = out;
      this.err = err;
    }
  }

  private static final class FixtureFactory implements SmokeRunner.ClientFactory {
    private final String fixtureBaseUrl;
    private final int maxRetries;
    final List<String> baseUrls = new ArrayList<>();
    final List<String> tokens = new ArrayList<>();

    FixtureFactory(String fixtureBaseUrl, int maxRetries) {
      this.fixtureBaseUrl = fixtureBaseUrl;
      this.maxRetries = maxRetries;
    }

    @Override
    public GistClient create(String accessToken, String baseUrl) {
      baseUrls.add(baseUrl);
      tokens.add(accessToken);
      return GistClient.builder()
          .accessToken(accessToken)
          .baseUrl(fixtureBaseUrl)
          .openTimeout(Duration.ofSeconds(2))
          .readTimeout(Duration.ofSeconds(2))
          .maxRetries(maxRetries)
          .build();
    }
  }
}
