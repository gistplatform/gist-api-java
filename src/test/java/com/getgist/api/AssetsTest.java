package com.getgist.api;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.anyRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.anyUrl;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.verification.LoggedRequest;
import java.io.ByteArrayInputStream;
import java.io.FileInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.api.io.TempDir;

/** Assets upload contract cases RES-015 through RES-026, sync and async through GistClient. */
@ExtendWith(ExecutedCaseTracker.class)
class AssetsTest {
  private static final String ASSET_BODY =
      "{\"asset\":{\"url\":\"https://cdn.getgist.com/a.png\","
          + "\"content_type\":\"image/png\",\"size\":3}}";
  private static final Pattern BOUNDARY =
      Pattern.compile("^multipart/form-data; boundary=(GistAPI-[0-9a-f]{32})$");
  private static WireMockServer server;

  @TempDir
  Path tempDir;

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

  private static GistClient client(int maxRetries, TestSupport.RecordingPause pause) {
    return TestSupport.clientBuilder(server.baseUrl(), maxRetries, pause).build();
  }

  private static GistClient client() {
    return client(0, new TestSupport.RecordingPause());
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

  private static void stubUpload() {
    server.stubFor(post(urlEqualTo("/assets"))
        .willReturn(aResponse().withStatus(201).withBody(ASSET_BODY)));
  }

  private static LoggedRequest singlePost() {
    List<LoggedRequest> requests =
        server.findAll(postRequestedFor(urlEqualTo("/assets")));
    assertEquals(1, requests.size());
    return requests.get(0);
  }

  private static String bodyText(LoggedRequest request) {
    return new String(request.getBody(), StandardCharsets.ISO_8859_1);
  }

  private static String boundary(LoggedRequest request) {
    String header = request.getHeader("Content-Type");
    assertNotNull(header);
    Matcher matcher = BOUNDARY.matcher(header);
    assertTrue(matcher.matches(), "Unexpected multipart content type: " + header);
    return matcher.group(1);
  }

  private static void assertAsset(JsonNode result) {
    assertEquals("https://cdn.getgist.com/a.png", result.get("url").asText());
    assertEquals("image/png", result.get("content_type").asText());
    assertEquals(3, result.get("size").asInt());
  }

  private static TrackingInputStream stream(String text) {
    return new TrackingInputStream(text.getBytes(StandardCharsets.UTF_8));
  }

  private static final class TrackingInputStream extends ByteArrayInputStream {
    boolean closed;

    TrackingInputStream(byte[] data) {
      super(data);
    }

    int position() {
      return pos;
    }

    @Override
    public void close() throws IOException {
      closed = true;
      super.close();
    }
  }

  @Test
  @Tag("RES-015")
  void uploadPathStringUsesBasenameAsFilename() throws Exception {
    Path file = tempDir.resolve("avatar-test.png");
    Files.write(file, "abc".getBytes(StandardCharsets.UTF_8));
    for (boolean async : new boolean[] {false, true}) {
      server.resetAll();
      stubUpload();
      try (GistClient client = client()) {
        JsonNode result = async
            ? await(client.assets().uploadAsync(file.toString()))
            : client.assets().upload(file.toString());
        assertAsset(result);
      }
      LoggedRequest request = singlePost();
      boundary(request);
      String body = bodyText(request);
      assertTrue(body.contains("filename=\"" + file.getFileName() + "\""), body);
      assertTrue(body.contains("\r\n\r\nabc\r\n"), body);
    }
  }

  @Test
  @Tag("RES-016")
  void uploadAcceptsPathObject() throws Exception {
    Path file = tempDir.resolve("avatar-object.png");
    Files.write(file, "abc".getBytes(StandardCharsets.UTF_8));
    for (boolean async : new boolean[] {false, true}) {
      server.resetAll();
      stubUpload();
      try (GistClient client = client()) {
        JsonNode result = async
            ? await(client.assets().uploadAsync(file))
            : client.assets().upload(file);
        assertAsset(result);
      }
      LoggedRequest request = singlePost();
      boundary(request);
      assertTrue(bodyText(request).contains("filename=\"" + file.getFileName() + "\""));
    }
  }

  @Test
  @Tag("RES-017")
  void uploadStreamDefaultsToUploadFilenameAndLeavesStreamOpenAtEnd() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      server.resetAll();
      stubUpload();
      TrackingInputStream stream = stream("hello");
      try (GistClient client = client()) {
        JsonNode result = async
            ? await(client.assets().uploadAsync(stream))
            : client.assets().upload(stream);
        assertAsset(result);
      }
      LoggedRequest request = singlePost();
      boundary(request);
      String body = bodyText(request);
      assertTrue(body.contains(
          "Content-Disposition: form-data; name=\"file\"; filename=\"upload\""), body);
      assertTrue(body.contains("Content-Type: application/octet-stream\r\n\r\nhello\r\n"), body);
      assertFalse(stream.closed);
      assertEquals(5, stream.position());
      assertEquals(-1, stream.read());
    }
  }

  @Test
  @Tag("RES-018")
  void uploadLeavesOpenFileAtEndAndUsesSuppliedBasename() throws Exception {
    Path file = tempDir.resolve("report-open.txt");
    Files.writeString(file, "abc");
    String name = file.getFileName().toString();
    for (boolean async : new boolean[] {false, true}) {
      server.resetAll();
      stubUpload();
      try (GistClient client = client();
          FileInputStream stream = new FileInputStream(file.toFile())) {
        assertAsset(async
            ? await(client.assets().uploadAsync(stream, name))
            : client.assets().upload(stream, name));
        assertTrue(stream.getChannel().isOpen());
        assertEquals(3L, stream.getChannel().position());
        String body = bodyText(singlePost());
        assertTrue(body.contains("filename=\"" + name + "\""));
        assertTrue(body.contains("\r\n\r\nabc\r\n"));
      }
    }
  }

  @Test
  @Tag("RES-018")
  void uploadFileObjectUsesBasenameWithoutChangingFile() throws Exception {
    Path file = tempDir.resolve("report-test.txt");
    Files.write(file, "abc".getBytes(StandardCharsets.UTF_8));
    for (boolean async : new boolean[] {false, true}) {
      server.resetAll();
      stubUpload();
      try (GistClient client = client()) {
        JsonNode result = async
            ? await(client.assets().uploadAsync(file.toFile()))
            : client.assets().upload(file.toFile());
        assertAsset(result);
      }
      LoggedRequest request = singlePost();
      boundary(request);
      assertTrue(bodyText(request).contains("filename=\"" + file.getFileName() + "\""));
      assertTrue(Files.exists(file));
      assertArrayEquals("abc".getBytes(StandardCharsets.UTF_8), Files.readAllBytes(file));
    }
  }

  @Test
  @Tag("RES-019")
  void uploadUsesExplicitFilenameAndContentType() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      server.resetAll();
      stubUpload();
      TrackingInputStream stream = stream("pdf-bytes");
      try (GistClient client = client()) {
        JsonNode result = async
            ? await(client.assets().uploadAsync(stream, "report.pdf", "application/pdf"))
            : client.assets().upload(stream, "report.pdf", "application/pdf");
        assertAsset(result);
      }
      LoggedRequest request = singlePost();
      boundary(request);
      assertTrue(bodyText(request).contains(
          "Content-Disposition: form-data; name=\"file\"; filename=\"report.pdf\"\r\n"
              + "Content-Type: application/pdf\r\n\r\npdf-bytes\r\n"));
      assertFalse(stream.closed);
      assertEquals(9, stream.position());
    }
  }

  @Test
  @Tag("RES-020")
  void uploadRemovesLineBreaksFromContentType() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      server.resetAll();
      stubUpload();
      TrackingInputStream stream = stream("x");
      try (GistClient client = client()) {
        JsonNode result = async
            ? await(client.assets().uploadAsync(
                stream, "a.png", "image/png\r\nX-Injected: 1"))
            : client.assets().upload(stream, "a.png", "image/png\r\nX-Injected: 1");
        assertAsset(result);
      }
      LoggedRequest request = singlePost();
      boundary(request);
      String body = bodyText(request);
      assertTrue(body.contains("Content-Type: image/pngX-Injected: 1\r\n\r\nx\r\n"), body);
      assertFalse(body.contains("\r\nX-Injected"), body);
      assertFalse(request.containsHeader("X-Injected"));
    }
  }

  @Test
  @Tag("RES-021")
  void uploadSendsExactBinaryMultipartBodyWithContentTypeAndContentLength() throws Exception {
    byte[] data = new byte[] {(byte) 0xFF, 0x00, 0x01};
    for (boolean async : new boolean[] {false, true}) {
      server.resetAll();
      stubUpload();
      TrackingInputStream stream = new TrackingInputStream(data);
      try (GistClient client = client()) {
        JsonNode result = async
            ? await(client.assets().uploadAsync(stream, "bin.dat"))
            : client.assets().upload(stream, "bin.dat");
        assertAsset(result);
      }
      LoggedRequest request = singlePost();
      String boundary = boundary(request);
      assertEquals("multipart/form-data; boundary=" + boundary, request.getHeader("Content-Type"));
      byte[] prefix = ("--" + boundary + "\r\n"
          + "Content-Disposition: form-data; name=\"file\"; filename=\"bin.dat\"\r\n"
          + "Content-Type: application/octet-stream\r\n\r\n")
          .getBytes(StandardCharsets.UTF_8);
      byte[] suffix = ("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8);
      byte[] expected = new byte[prefix.length + data.length + suffix.length];
      System.arraycopy(prefix, 0, expected, 0, prefix.length);
      System.arraycopy(data, 0, expected, prefix.length, data.length);
      System.arraycopy(suffix, 0, expected, prefix.length + data.length, suffix.length);
      assertArrayEquals(expected, request.getBody());
      assertEquals(String.valueOf(expected.length), request.getHeader("Content-Length"));
      assertFalse(request.getHeader("Content-Type").contains("application/json"));
    }
  }

  @Test
  @Tag("RES-022")
  void uploadSanitisesQuotesNewlinesAndBackslashesInFilename() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      server.resetAll();
      stubUpload();
      TrackingInputStream stream = stream("data");
      try (GistClient client = client()) {
        JsonNode result = async
            ? await(client.assets().uploadAsync(stream, "a\"b\nc\\d\r"))
            : client.assets().upload(stream, "a\"b\nc\\d\r");
        assertAsset(result);
      }
      LoggedRequest request = singlePost();
      boundary(request);
      assertTrue(bodyText(request).contains("filename=\"a%22bc%5Cd\"\r\n"));
    }
  }

  @Test
  @Tag("RES-023")
  void uploadRejectsNonIoNonPathBeforeIo() throws Exception {
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        assertLocalFailure(
            async,
            () -> client.assets().upload(42),
            () -> client.assets().uploadAsync(42),
            "file must be an IO or a path");
      }
    }
    server.verify(0, anyRequestedFor(anyUrl()));
  }

  @Test
  void uploadMapsErrorsAndOnlyReplaysRateLimitedResponses() throws Exception {
    Map<Integer, Class<? extends ApiError>> statuses = Map.of(
        403, PermissionError.class, 413, ApiError.class, 422, UnprocessableEntityError.class,
        429, RateLimitError.class, 502, ServerError.class);
    for (int status : statuses.keySet()) {
      for (boolean async : new boolean[] {false, true}) {
        server.resetAll();
        server.stubFor(post(urlEqualTo("/assets"))
            .willReturn(aResponse().withStatus(status).withBody("{}")));
        TestSupport.RecordingPause pause = new TestSupport.RecordingPause();
        try (GistClient client = client(1, pause)) {
          Throwable failure = async
              ? asyncFailure(client.assets().uploadAsync(stream("abc")))
              : assertThrows(ApiError.class, () -> client.assets().upload(stream("abc")));
          assertEquals(statuses.get(status), failure.getClass());
          assertEquals(status, ((ApiError) failure).getStatus());
        }
        server.verify(status == 429 ? 2 : 1, postRequestedFor(urlEqualTo("/assets")));
        assertEquals(status == 429 ? 1 : 0, pause.delays.size());
      }
    }
  }

  @Test
  void uploadReadFailureIsLocalInBothModes() throws Exception {
    Path missing = Files.createTempDirectory("gist-upload").resolve("missing.png");
    try (GistClient client = client()) {
      assertThrows(java.io.UncheckedIOException.class, () -> client.assets().upload(missing));
      assertInstanceOf(java.io.UncheckedIOException.class,
          asyncFailure(client.assets().uploadAsync(missing)));
      server.verify(0, anyRequestedFor(anyUrl()));
    } finally {
      Files.delete(missing.getParent());
    }
  }

  @Test
  @Tag("RES-024")
  void uploadDoesNotRetry503() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      server.resetAll();
      server.stubFor(post(urlEqualTo("/assets"))
          .willReturn(aResponse().withStatus(503)
              .withBody("{\"status\":\"error\",\"errors\":\"Unavailable\"}")));
      TestSupport.RecordingPause pause = new TestSupport.RecordingPause();
      try (GistClient client = client(2, pause)) {
        if (!async) {
          ServerError error = assertThrows(
              ServerError.class,
              () -> client.assets().upload(stream("abc")));
          assertEquals(Integer.valueOf(503), error.getStatus());
          assertEquals("Unavailable", error.getMessage());
        } else {
          Throwable failure = asyncFailure(client.assets().uploadAsync(stream("abc")));
          ServerError error = assertInstanceOf(ServerError.class, failure);
          assertEquals(Integer.valueOf(503), error.getStatus());
          assertEquals("Unavailable", error.getMessage());
        }
      }
      server.verify(1, postRequestedFor(urlEqualTo("/assets")));
      assertTrue(pause.delays.isEmpty());
    }
  }

  @Test
  @Tag("RES-025")
  void uploadRaisesOnHttp200ErrorsBody() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      server.resetAll();
      server.stubFor(post(urlEqualTo("/assets"))
          .willReturn(aResponse().withStatus(200).withBody("{\"errors\":[\"x\"]}")));
      TestSupport.RecordingPause pause = new TestSupport.RecordingPause();
      try (GistClient client = client(2, pause)) {
        if (!async) {
          UnprocessableEntityError error = assertThrows(
              UnprocessableEntityError.class,
              () -> client.assets().upload(stream("abc")));
          assertEquals("x", error.getMessage());
        } else {
          Throwable failure = asyncFailure(client.assets().uploadAsync(stream("abc")));
          UnprocessableEntityError error =
              assertInstanceOf(UnprocessableEntityError.class, failure);
          assertEquals("x", error.getMessage());
        }
      }
      server.verify(1, postRequestedFor(urlEqualTo("/assets")));
      assertTrue(pause.delays.isEmpty());
    }
  }

  @Test
  @Tag("RES-026")
  void uploadReturnsUnwrappedAssetObject() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      server.resetAll();
      server.stubFor(post(urlEqualTo("/assets"))
          .willReturn(aResponse().withStatus(201).withBody(
              "{\"asset\":{\"url\":\"https://cdn.getgist.com/a.png\","
                  + "\"content_type\":\"image/png\",\"size\":3},\"extra\":\"ignored\"}")));
      try (GistClient client = client()) {
        JsonNode result = async
            ? await(client.assets().uploadAsync(stream("abc")))
            : client.assets().upload(stream("abc"));
        assertEquals(3, result.size());
        assertAsset(result);
        assertFalse(result.has("extra"));
      }
      server.verify(1, postRequestedFor(urlEqualTo("/assets")));
    }
  }

  @Test
  void uploadRejectsNullAndOtherUnsupportedValuesBeforeIo() throws Exception {
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        assertLocalFailure(
            async,
            () -> client.assets().upload(null),
            () -> client.assets().uploadAsync(null),
            "file must be an IO or a path");
        assertLocalFailure(
            async,
            () -> client.assets().upload(new Object()),
            () -> client.assets().uploadAsync(new Object()),
            "file must be an IO or a path");
        assertLocalFailure(
            async,
            () -> client.assets().upload(new byte[] {1}),
            () -> client.assets().uploadAsync(new byte[] {1}),
            "file must be an IO or a path");
      }
    }
    server.verify(0, anyRequestedFor(anyUrl()));
  }
}
