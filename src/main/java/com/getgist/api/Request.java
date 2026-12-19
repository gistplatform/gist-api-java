package com.getgist.api;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Map;

/** Immutable request description shared by the sync and async transport paths. */
final class Request {
  enum Method {
    GET,
    POST,
    PATCH,
    DELETE
  }

  private static final SecureRandom RANDOM = new SecureRandom();
  private static final char[] HEX = "0123456789abcdef".toCharArray();

  private final Method method;
  private final String pathAndQuery;
  private final byte[] bodyBytes;
  private final String contentType;
  private final String expectedKey;
  private final boolean multipart;

  private Request(
      Method method,
      String pathAndQuery,
      byte[] bodyBytes,
      String contentType,
      String expectedKey,
      boolean multipart) {
    this.method = method;
    this.pathAndQuery = pathAndQuery;
    this.bodyBytes = bodyBytes;
    this.contentType = contentType;
    this.expectedKey = expectedKey;
    this.multipart = multipart;
  }

  static Builder builder(Method method, String path) {
    return new Builder(method, path);
  }

  static Builder get(String path) {
    return new Builder(Method.GET, path);
  }

  static Builder post(String path, Map<String, ?> body) {
    return new Builder(Method.POST, path).body(body);
  }

  static Builder patch(String path, Map<String, ?> body) {
    return new Builder(Method.PATCH, path).body(body);
  }

  static Builder delete(String path) {
    return new Builder(Method.DELETE, path);
  }

  static Builder delete(String path, Map<String, ?> body) {
    return new Builder(Method.DELETE, path).body(body);
  }

  static Builder upload(String path, MultipartFile file) {
    return new Builder(Method.POST, path).multipart(file);
  }

  static String encodePathSegment(Object segment) {
    return HttpEncoding.encodePathSegment(segment);
  }

  static String path(Object... segments) {
    return HttpEncoding.path(segments);
  }

  static String encodeQuery(Map<String, ?> query) {
    return HttpEncoding.encodeQuery(query);
  }

  static Object requireId(Object value, String name) {
    return HttpEncoding.requireId(value, name);
  }

  Method method() {
    return method;
  }

  String pathAndQuery() {
    return pathAndQuery;
  }

  byte[] bodyBytes() {
    return bodyBytes;
  }

  boolean hasBody() {
    return bodyBytes != null;
  }

  String contentType() {
    return contentType;
  }

  String expectedKey() {
    return expectedKey;
  }

  boolean isMultipart() {
    return multipart;
  }

  Request withPathAndQuery(String newPathAndQuery) {
    if (newPathAndQuery == null || !newPathAndQuery.startsWith("/")) {
      throw new IllegalArgumentException("path must start with /");
    }
    return new Request(
        method, newPathAndQuery, bodyBytes, contentType, expectedKey, multipart);
  }

  static final class Builder {
    private final Method method;
    private final String path;
    private Map<String, ?> query;
    private Map<String, ?> jsonBody;
    private boolean jsonBodySet;
    private MultipartFile multipartFile;
    private String expectedKey;

    private Builder(Method method, String path) {
      this.method = method;
      this.path = path;
    }

    Builder query(Map<String, ?> query) {
      this.query = query;
      return this;
    }

    Builder body(Map<String, ?> body) {
      this.jsonBody = body;
      this.jsonBodySet = body != null;
      return this;
    }

    Builder multipart(MultipartFile file) {
      this.multipartFile = file;
      return this;
    }

    Builder expect(String expectedKey) {
      this.expectedKey = expectedKey;
      return this;
    }

    Request build() {
      if (method == null) {
        throw new IllegalArgumentException("method is required");
      }
      if (path == null || !path.startsWith("/")) {
        throw new IllegalArgumentException("path must start with /");
      }
      String pathAndQuery = path;
      String encodedQuery = HttpEncoding.encodeQuery(query);
      if (encodedQuery != null && !encodedQuery.isEmpty()) {
        pathAndQuery = path + (path.indexOf('?') >= 0 ? "&" : "?") + encodedQuery;
      }
      if (jsonBodySet) {
        if (jsonBody == null) {
          throw new IllegalArgumentException("body must not be null");
        }
        if (multipartFile != null) {
          throw new IllegalArgumentException("body must be null when multipart is given");
        }
        byte[] body = Json.serialize(jsonBody);
        return new Request(method, pathAndQuery, body, "application/json", expectedKey, false);
      }
      if (multipartFile != null) {
        String boundary = "GistAPI-" + randomHex(16);
        byte[] body = multipartBody(multipartFile, boundary);
        String contentType = "multipart/form-data; boundary=" + boundary;
        return new Request(method, pathAndQuery, body, contentType, expectedKey, true);
      }
      return new Request(method, pathAndQuery, null, null, expectedKey, false);
    }
  }

  private static byte[] multipartBody(MultipartFile file, String boundary) {
    String filename = sanitizeFilename(file.filename());
    String contentType = sanitizeContentType(file.contentType());
    String prefix =
        "--"
            + boundary
            + "\r\nContent-Disposition: form-data; name=\"file\"; filename=\""
            + filename
            + "\"\r\nContent-Type: "
            + contentType
            + "\r\n\r\n";
    String suffix = "\r\n--" + boundary + "--\r\n";
    byte[] prefixBytes = prefix.getBytes(StandardCharsets.UTF_8);
    byte[] suffixBytes = suffix.getBytes(StandardCharsets.UTF_8);
    byte[] data = file.copyData();
    ByteArrayOutputStream out = new ByteArrayOutputStream(prefixBytes.length + data.length + suffixBytes.length);
    out.write(prefixBytes, 0, prefixBytes.length);
    out.write(data, 0, data.length);
    out.write(suffixBytes, 0, suffixBytes.length);
    return out.toByteArray();
  }

  private static String sanitizeFilename(String filename) {
    return filename
        .replace("\r", "")
        .replace("\n", "")
        .replace("\"", "%22")
        .replace("\\", "%5C");
  }

  private static String sanitizeContentType(String contentType) {
    return contentType.replace("\r", "").replace("\n", "");
  }

  private static String randomHex(int byteCount) {
    byte[] bytes = new byte[byteCount];
    RANDOM.nextBytes(bytes);
    char[] chars = new char[byteCount * 2];
    for (int i = 0; i < bytes.length; i++) {
      int value = bytes[i] & 0xFF;
      chars[i * 2] = HEX[value >>> 4];
      chars[i * 2 + 1] = HEX[value & 0x0F];
    }
    return new String(chars);
  }
}
