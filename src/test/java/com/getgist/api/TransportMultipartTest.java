package com.getgist.api;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static com.github.tomakehurst.wiremock.stubbing.Scenario.STARTED;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.verification.LoggedRequest;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

/** Multipart upload encoding, defaults and retry boundaries. */
@ExtendWith(ExecutedCaseTracker.class)
class TransportMultipartTest {
  private static final Pattern BOUNDARY =
      Pattern.compile("^multipart/form-data; boundary=(GistAPI-[0-9a-f]{32})$");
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
  void multipartBodyMatchesExactContractForSyncAndAsync() throws Exception {
    server.stubFor(post(urlEqualTo("/assets"))
        .willReturn(aResponse().withStatus(201).withBody("{\"asset\":{\"url\":\"x\"}}")));
    byte[] data = new byte[] {0x00, (byte) 0xFF, 0x0A, 0x7F};
    String filename = "a\"b\nc\\d\r";
    String contentType = "image/png\r\nX-Injected: 1";
    Request request = Request.upload("/assets", MultipartFile.of(data, filename, contentType))
        .expect("asset")
        .build();

    try (Transport transport = TestSupport.transport(TestSupport.config(server.baseUrl(), 0),
        new TestSupport.RecordingPause())) {
      JsonNode syncResult = transport.request(request);
      JsonNode asyncResult = transport.requestAsync(request).get(5, TimeUnit.SECONDS);
      assertEquals(syncResult, asyncResult);
      assertEquals("x", syncResult.get("asset").get("url").asText());
    }

    List<LoggedRequest> requests = server.findAll(postRequestedFor(urlEqualTo("/assets")));
    assertEquals(2, requests.size());
    for (LoggedRequest logged : requests) {
      String header = logged.getHeader("Content-Type");
      assertNotNull(header);
      assertTrue(header.startsWith("multipart/form-data; boundary="), header);
      Matcher matcher = BOUNDARY.matcher(header);
      assertTrue(matcher.matches(), "Unexpected multipart content type: " + header);
      String boundary = matcher.group(1);
      String sanitizedContentType = "image/pngX-Injected: 1";
      byte[] prefix = ("--" + boundary + "\r\n"
          + "Content-Disposition: form-data; name=\"file\"; filename=\"a%22bc%5Cd\"\r\n"
          + "Content-Type: " + sanitizedContentType + "\r\n\r\n")
          .getBytes(StandardCharsets.UTF_8);
      byte[] suffix = ("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8);
      byte[] expected = new byte[prefix.length + data.length + suffix.length];
      System.arraycopy(prefix, 0, expected, 0, prefix.length);
      System.arraycopy(data, 0, expected, prefix.length, data.length);
      System.arraycopy(suffix, 0, expected, prefix.length + data.length, suffix.length);

      assertArrayEquals(expected, logged.getBody());
      assertEquals(String.valueOf(expected.length), logged.getHeader("Content-Length"));
      assertFalse(logged.containsHeader("X-Injected"));
      String bodyText = new String(logged.getBody(), StandardCharsets.ISO_8859_1);
      assertFalse(bodyText.contains("\r\nX-Injected"));
      assertFalse(logged.getHeader("Content-Type").contains("application/json"));
    }
  }

  @Test
  void uploadSourcesDefaultsAndErrorsMatchContract() throws Exception {
    byte[] bytes = new byte[] {1, 2, 3};
    final boolean[] closed = new boolean[] {false};
    InputStream stream = new InputStream() {
      private int index;
      private final ByteArrayInputStream delegate = new ByteArrayInputStream(bytes);

      @Override
      public int read() {
        index++;
        return delegate.read();
      }

      @Override
      public void close() {
        closed[0] = true;
      }
    };
    MultipartFile fromStream = MultipartFile.fromUploadSource(stream, null, null);
    assertFalse(closed[0], "Caller streams must stay open");
    assertArrayEquals(bytes, fromStream.data());
    assertEquals("upload", fromStream.filename());
    assertEquals("application/octet-stream", fromStream.contentType());

    Path temp = Files.createTempFile("gist-upload-", ".txt");
    try {
      Files.write(temp, bytes);
      MultipartFile fromPath = MultipartFile.fromUploadSource(temp, null, null);
      assertArrayEquals(bytes, fromPath.data());
      assertEquals(temp.getFileName().toString(), fromPath.filename());
      assertEquals("application/octet-stream", fromPath.contentType());

      MultipartFile explicit = MultipartFile.fromUploadSource(
          temp.toString(), "report.pdf", "application/pdf");
      assertEquals("report.pdf", explicit.filename());
      assertEquals("application/pdf", explicit.contentType());
    } finally {
      Files.deleteIfExists(temp);
    }

    IllegalArgumentException invalid = assertThrows(
        IllegalArgumentException.class,
        () -> MultipartFile.fromUploadSource(42, null, null));
    assertEquals("file must be an InputStream or a path", invalid.getMessage());
    assertEquals("upload", MultipartFile.of(bytes).filename());
    assertEquals("application/octet-stream", MultipartFile.of(bytes).contentType());
  }

  @Test
  void multipart503IsNotRetriedBut429IsRetriedWithTheSameBody() throws Exception {
    server.stubFor(post(urlEqualTo("/assets-503"))
        .willReturn(aResponse().withStatus(503)
            .withBody("{\"status\":\"error\",\"errors\":\"Unavailable\"}")));
    TestSupport.RecordingPause pause503 = new TestSupport.RecordingPause();
    try (Transport transport = TestSupport.transport(
        TestSupport.config(server.baseUrl(), 2), pause503)) {
      ServerError error = assertThrows(
          ServerError.class,
          () -> transport.request(
              Request.upload("/assets-503", MultipartFile.of(new byte[] {1})).build()));
      assertEquals(Integer.valueOf(503), error.getStatus());
      assertEquals("Unavailable", error.getMessage());
      assertTrue(pause503.delays.isEmpty());
    }
    server.verify(1, postRequestedFor(urlEqualTo("/assets-503")));

    server.stubFor(post(urlEqualTo("/assets-429"))
        .inScenario("multipart-retry")
        .whenScenarioStateIs(STARTED)
        .willSetStateTo("done")
        .willReturn(aResponse().withStatus(429).withBody("{\"message\":\"Slow down\"}")));
    server.stubFor(post(urlEqualTo("/assets-429"))
        .inScenario("multipart-retry")
        .whenScenarioStateIs("done")
        .willReturn(aResponse().withStatus(201).withBody("{\"asset\":{\"id\":1}}")));
    TestSupport.RecordingPause pause429 = new TestSupport.RecordingPause();
    try (Transport transport = TestSupport.transport(
        TestSupport.config(server.baseUrl(), 2), pause429)) {
      JsonNode result = transport.request(
          Request.upload("/assets-429", MultipartFile.of(new byte[] {9, 8}, "a.bin", "application/x-test"))
              .expect("asset")
              .build());
      assertEquals(1, result.get("asset").get("id").asInt());
    }
    List<Duration> delays = pause429.delays;
    assertEquals(List.of(Duration.ofSeconds(1)), delays);
    List<LoggedRequest> retried = server.findAll(postRequestedFor(urlEqualTo("/assets-429")));
    assertEquals(2, retried.size());
    assertArrayEquals(retried.get(0).getBody(), retried.get(1).getBody());
    assertEquals(retried.get(0).getHeader("Content-Type"), retried.get(1).getHeader("Content-Type"));
  }
}
