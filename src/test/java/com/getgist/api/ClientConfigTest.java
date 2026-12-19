package com.getgist.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Method;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

/** Client configuration, token normalisation, redaction and request encoding helpers. */
@ExtendWith(ExecutedCaseTracker.class)
class ClientConfigTest {

  @Test
  void tokenNormalisationAndValidationMatchContract() throws Exception {
    List<String[]> valid = List.of(
        new String[] {"tok", "Bearer tok"},
        new String[] {"Bearer tok", "Bearer tok"},
        new String[] {"bearer  tok", "Bearer tok"},
        new String[] {"  Bearer \t tok  ", "Bearer tok"},
        new String[] {"abcBearer", "Bearer abcBearer"},
        new String[] {"BearerBearer", "Bearer BearerBearer"});
    try (LocalHttpFixture fixture = LocalHttpFixture.respondAfterDelay(0, "{}")) {
      int index = 0;
      for (String[] item : valid) {
        TestSupport.RecordingPause pause = new TestSupport.RecordingPause();
        ClientConfig config = TestSupport.config(item[0], fixture.baseUrl(), 0);
        try (Transport transport = TestSupport.transport(config, pause)) {
          assertTrue(transport.request(Request.get("/teams").build()).isObject());
        }
        String raw = fixture.requests().get(index++);
        String headers = raw.substring(0, raw.indexOf("\r\n\r\n"));
        List<String> lines = Arrays.asList(headers.split("\r\n"));
        assertTrue(lines.contains("Authorization: " + item[1]), "token " + item[0] + " -> " + raw);
      }
    }

    List<String> blank = Arrays.asList(null, "", "   ", "\t\n");
    for (String token : blank) {
      IllegalArgumentException error = assertThrows(
          IllegalArgumentException.class,
          () -> TestSupport.config(token, "https://api.getgist.com", 2));
      assertEquals("access_token is required", error.getMessage());
    }

    String badToken = "secret-value\r\nX-Injected: evil";
    IllegalArgumentException control = assertThrows(
        IllegalArgumentException.class,
        () -> TestSupport.config(badToken, "https://api.getgist.com", 2));
    assertEquals("access_token contains invalid characters", control.getMessage());
    assertFalse(control.getMessage().contains("secret-value"));
    assertFalse(control.getMessage().contains("Injected"));

    for (String token : List.of("tök", "tok\nx", "Bearer  tok extra", "token with spaces")) {
      IllegalArgumentException invalid = assertThrows(
          IllegalArgumentException.class,
          () -> TestSupport.config(token, "https://api.getgist.com", 2));
      assertEquals("access_token contains invalid characters", invalid.getMessage());
    }
  }

  @Test
  void baseUrlDefaultsTrailingSlashesAndInvalidFormsMatchContract() {
    ClientConfig defaults = new ClientConfig("tok");
    assertEquals("https://api.getgist.com", defaults.baseUrl());
    assertEquals(Duration.ofSeconds(5), defaults.openTimeout());
    assertEquals(Duration.ofSeconds(30), defaults.readTimeout());
    assertEquals(2, defaults.maxRetries());
    assertEquals("#<ClientConfig base_url=\"https://api.getgist.com\">", defaults.toString());

    ClientConfig noSlash = new ClientConfig(
        "tok", "https://example.test///", Duration.ofSeconds(1), Duration.ofSeconds(2), 0);
    assertEquals("https://example.test", noSlash.baseUrl());
    assertEquals("https://example.test", noSlash.origin());
    assertEquals("", noSlash.basePath());

    ClientConfig prefix = new ClientConfig(
        "tok", "https://example.test/api/", Duration.ofSeconds(1), Duration.ofSeconds(2), 0);
    assertEquals("https://example.test/api", prefix.baseUrl());
    assertEquals("/api", prefix.basePath());
    assertEquals(
        "https://example.test/api/teams?page=2",
        prefix.buildUri("/teams?page=2").toString());

    String unsafeMessage = "base_url must be an http(s) URL without credentials, query or fragment";
    for (String unsafe : List.of(
        "https://u:p@x.test", "https://u@x.test", "https://x.test?a=1", "https://x.test#f")) {
      IllegalArgumentException error = assertThrows(
          IllegalArgumentException.class,
          () -> new ClientConfig(
              "tok", unsafe, Duration.ofSeconds(1), Duration.ofSeconds(1), 0));
      assertEquals(unsafeMessage, error.getMessage());
      assertFalse(error.getMessage().contains("u:p"));
    }

    for (String invalid : Arrays.asList(
        null,
        "",
        "nope",
        "ftp://x",
        "https://",
        "http:///path",
        "http://exa mple.com",
        "https://x.test:0",
        "https://x.test:65536",
        "//x.test")) {
      IllegalArgumentException error = assertThrows(
          IllegalArgumentException.class,
          () -> new ClientConfig(
              "tok", invalid, Duration.ofSeconds(1), Duration.ofSeconds(1), 0));
      assertEquals("base_url must be an http(s) URL", error.getMessage());
    }
  }

  @Test
  void timeoutAndRetryValidationMatchesContract() {
    for (Duration invalid : Arrays.asList(null, Duration.ZERO, Duration.ofMillis(-1))) {
      IllegalArgumentException open = assertThrows(
          IllegalArgumentException.class,
          () -> new ClientConfig("tok", "https://x.test", invalid, Duration.ofSeconds(1), 0));
      assertEquals("open_timeout must be a positive number", open.getMessage());
      IllegalArgumentException read = assertThrows(
          IllegalArgumentException.class,
          () -> new ClientConfig("tok", "https://x.test", Duration.ofSeconds(1), invalid, 0));
      assertEquals("read_timeout must be a positive number", read.getMessage());
    }
    IllegalArgumentException retries = assertThrows(
        IllegalArgumentException.class,
        () -> new ClientConfig(
            "tok", "https://x.test", Duration.ofSeconds(1), Duration.ofSeconds(1), -1));
    assertEquals("max_retries must be a non-negative Integer", retries.getMessage());

    for (Double invalid : Arrays.asList(null, 0.0, -1.0, Double.NaN, Double.POSITIVE_INFINITY)) {
      IllegalArgumentException open = assertThrows(
          IllegalArgumentException.class,
          () -> ClientConfig.fromSeconds("tok", "https://x.test", invalid, 1.0, 0));
      assertEquals("open_timeout must be a positive number", open.getMessage());
      IllegalArgumentException read = assertThrows(
          IllegalArgumentException.class,
          () -> ClientConfig.fromSeconds("tok", "https://x.test", 1.0, invalid, 0));
      assertEquals("read_timeout must be a positive number", read.getMessage());
    }
    assertThrows(
        IllegalArgumentException.class,
        () -> ClientConfig.fromSeconds("tok", "https://x.test", 1.0, 1.0, null));
    assertThrows(
        IllegalArgumentException.class,
        () -> ClientConfig.fromSeconds("tok", "https://x.test", 1.0, 1.0, -1));
    ClientConfig seconds = ClientConfig.fromSeconds("tok", null, 0.05, 0.25, 0);
    assertEquals("https://api.getgist.com", seconds.baseUrl());
    assertEquals(Duration.ofMillis(50), seconds.openTimeout());
    assertEquals(Duration.ofMillis(250), seconds.readTimeout());
  }

  @Tag("CORE-092")
  @Test
  void tokenIsRedactedFromRepresentationsAndNoPublicTokenReaderExists() throws Exception {
    String token = "super-secret-token-123";
    ClientConfig config = TestSupport.config(token, "http://127.0.0.1:1", 0);
    try (Transport transport = TestSupport.transport(config, new TestSupport.RecordingPause())) {
      assertEquals("#<Transport base_url=\"http://127.0.0.1:1\">", transport.toString());
      assertFalse(transport.toString().contains(token));
    }
    assertFalse(config.toString().contains(token));
    for (Class<?> type : List.of(ClientConfig.class, Transport.class)) {
      for (Method method : type.getMethods()) {
        String name = method.getName().toLowerCase();
        assertFalse(name.contains("token"), type.getSimpleName() + " exposes " + method);
      }
    }

    String invalidSecret = "secret-bad\r\nX-Evil";
    IllegalArgumentException invalid = assertThrows(
        IllegalArgumentException.class,
        () -> TestSupport.config(invalidSecret, "https://api.getgist.com", 2));
    assertFalse(invalid.getMessage().contains("secret-bad"));

    try (LocalHttpFixture fixture = LocalHttpFixture.closeWithoutResponse()) {
      ClientConfig secretConfig = TestSupport.config(token, fixture.baseUrl(), 0);
      try (Transport transport = TestSupport.transport(
          secretConfig, new TestSupport.RecordingPause())) {
        ConnectionError error = assertThrows(
            ConnectionError.class, () -> transport.request(Request.get("/teams").build()));
        assertFalse(error.getMessage().contains(token));
        assertFalse(String.valueOf(error.getCause()).contains(token));
      }
    }
  }

  @Test
  void pathSegmentQueryAndIdHelpersMatchContract() {
    assertEquals("a%20b%2Bc%2Ed%2Fe%40f%7E*", Request.encodePathSegment("a b+c.d/e@f~*"));
    assertEquals("caf%C3%A9", Request.encodePathSegment("café"));
    assertEquals("/contacts/a%2Eb/42", Request.path("contacts", "a.b", 42));
    assertEquals(
        "page=1&page=2&q=true&z=0",
        Request.encodeQuery(TestSupport.map("page", List.of(1, 2), "q", true, "z", 0)));
    assertNull(Request.encodeQuery(TestSupport.map("q", null)));

    assertEquals(42, Request.requireId(42, "id"));
    assertEquals(" 7 ", Request.requireId(" 7 ", "id"));
    for (Object blank : Arrays.asList(null, "", "   ", "\t\n")) {
      IllegalArgumentException error = assertThrows(
          IllegalArgumentException.class, () -> Request.requireId(blank, "contact_id"));
      assertEquals("contact_id is required", error.getMessage());
    }
    for (Object invalid : List.of(".", "..", new Object(), 1.5)) {
      IllegalArgumentException error = assertThrows(
          IllegalArgumentException.class, () -> Request.requireId(invalid, "company_id"));
      assertEquals("company_id is invalid", error.getMessage());
    }
  }
}
