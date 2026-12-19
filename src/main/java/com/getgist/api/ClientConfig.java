package com.getgist.api;

import java.net.URI;
import java.net.URISyntaxException;
import java.time.Duration;
import java.util.Locale;

/** Validated, immutable client configuration shared by the transport and public client. */
final class ClientConfig {
  static final String DEFAULT_BASE_URL = "https://api.getgist.com";
  static final Duration DEFAULT_OPEN_TIMEOUT = Duration.ofSeconds(5);
  static final Duration DEFAULT_READ_TIMEOUT = Duration.ofSeconds(30);
  static final int DEFAULT_MAX_RETRIES = 2;

  private final String accessToken;
  private final String baseUrl;
  private final String origin;
  private final String basePath;
  private final Duration openTimeout;
  private final Duration readTimeout;
  private final int maxRetries;

  ClientConfig(String accessToken) {
    this(
        accessToken,
        DEFAULT_BASE_URL,
        DEFAULT_OPEN_TIMEOUT,
        DEFAULT_READ_TIMEOUT,
        DEFAULT_MAX_RETRIES);
  }

  ClientConfig(
      String accessToken,
      String baseUrl,
      Duration openTimeout,
      Duration readTimeout,
      int maxRetries) {
    this.accessToken = normalizeToken(accessToken);
    ParsedBaseUrl parsed = parseBaseUrl(baseUrl);
    this.baseUrl = parsed.normalized;
    this.origin = parsed.origin;
    this.basePath = parsed.path;
    this.openTimeout = validateTimeout("open_timeout", openTimeout);
    this.readTimeout = validateTimeout("read_timeout", readTimeout);
    if (maxRetries < 0) {
      throw new IllegalArgumentException("max_retries must be a non-negative Integer");
    }
    this.maxRetries = maxRetries;
  }

  static ClientConfig fromSeconds(
      String accessToken,
      String baseUrl,
      Double openTimeoutSeconds,
      Double readTimeoutSeconds,
      Integer maxRetries) {
    String resolvedBaseUrl = baseUrl == null ? DEFAULT_BASE_URL : baseUrl;
    Duration open = secondsToDuration("open_timeout", openTimeoutSeconds);
    Duration read = secondsToDuration("read_timeout", readTimeoutSeconds);
    if (maxRetries == null || maxRetries < 0) {
      throw new IllegalArgumentException("max_retries must be a non-negative Integer");
    }
    return new ClientConfig(accessToken, resolvedBaseUrl, open, read, maxRetries);
  }

  private static Duration secondsToDuration(String name, Double seconds) {
    if (seconds == null || !Double.isFinite(seconds) || seconds <= 0) {
      throw new IllegalArgumentException(name + " must be a positive number");
    }
    double nanos = seconds * 1_000_000_000d;
    if (nanos > Long.MAX_VALUE) {
      return Duration.ofSeconds(Long.MAX_VALUE / 1_000_000_000L);
    }
    return Duration.ofNanos(Math.max(1L, Math.round(nanos)));
  }

  private static Duration validateTimeout(String name, Duration value) {
    if (value == null || value.isZero() || value.isNegative()) {
      throw new IllegalArgumentException(name + " must be a positive number");
    }
    return value;
  }

  private static String normalizeToken(String accessToken) {
    if (accessToken == null) {
      throw new IllegalArgumentException("access_token is required");
    }
    String token = accessToken.strip();
    if (token.length() >= 6 && token.regionMatches(true, 0, "Bearer", 0, 6)) {
      int index = 6;
      while (index < token.length() && isAsciiWhitespace(token.charAt(index))) {
        index++;
      }
      if (index > 6) {
        token = token.substring(index).strip();
      }
    }
    if (token.isEmpty()) {
      throw new IllegalArgumentException("access_token is required");
    }
    for (int i = 0; i < token.length(); i++) {
      char c = token.charAt(i);
      if (c < 0x21 || c > 0x7E) {
        throw new IllegalArgumentException("access_token contains invalid characters");
      }
    }
    return token;
  }

  private static boolean isAsciiWhitespace(char c) {
    return c == ' ' || c == '\t' || c == '\n' || c == '\r' || c == '\f' || c == '\u000B';
  }

  private static ParsedBaseUrl parseBaseUrl(String baseUrl) {
    if (baseUrl == null) {
      throw new IllegalArgumentException("base_url must be an http(s) URL");
    }
    String normalized = baseUrl;
    while (normalized.endsWith("/")) {
      normalized = normalized.substring(0, normalized.length() - 1);
    }
    URI uri;
    try {
      uri = new URI(normalized);
    } catch (URISyntaxException e) {
      throw new IllegalArgumentException("base_url must be an http(s) URL");
    }
    String scheme = uri.getScheme();
    if (scheme == null
        || uri.isOpaque()
        || !(scheme.equalsIgnoreCase("http") || scheme.equalsIgnoreCase("https"))) {
      throw new IllegalArgumentException("base_url must be an http(s) URL");
    }
    String rawAuthority = uri.getRawAuthority();
    String host = uri.getHost();
    if (rawAuthority == null || rawAuthority.isEmpty() || host == null || host.isEmpty()) {
      throw new IllegalArgumentException("base_url must be an http(s) URL");
    }
    int port = uri.getPort();
    if (port == 0 || port > 65535) {
      throw new IllegalArgumentException("base_url must be an http(s) URL");
    }
    if (uri.getRawUserInfo() != null || uri.getRawQuery() != null || uri.getRawFragment() != null) {
      throw new IllegalArgumentException(
          "base_url must be an http(s) URL without credentials, query or fragment");
    }
    String rawPath = uri.getRawPath();
    if (rawPath == null) {
      rawPath = "";
    }
    if (!rawPath.isEmpty() && !rawPath.startsWith("/")) {
      throw new IllegalArgumentException("base_url must be an http(s) URL");
    }
    while (rawPath.endsWith("/")) {
      rawPath = rawPath.substring(0, rawPath.length() - 1);
    }
    String lowerScheme = scheme.toLowerCase(Locale.ROOT);
    String origin = lowerScheme + "://" + rawAuthority;
    return new ParsedBaseUrl(normalized, origin, rawPath);
  }

  String accessToken() {
    return accessToken;
  }

  String baseUrl() {
    return baseUrl;
  }

  String origin() {
    return origin;
  }

  String basePath() {
    return basePath;
  }

  Duration openTimeout() {
    return openTimeout;
  }

  Duration readTimeout() {
    return readTimeout;
  }

  int maxRetries() {
    return maxRetries;
  }

  URI buildUri(String relativePathAndQuery) {
    if (relativePathAndQuery == null || !relativePathAndQuery.startsWith("/")) {
      throw new IllegalArgumentException("path must start with /");
    }
    String full = origin + basePath + relativePathAndQuery;
    try {
      return new URI(full);
    } catch (URISyntaxException e) {
      throw new IllegalArgumentException("Invalid request path", e);
    }
  }

  @Override
  public String toString() {
    return "#<ClientConfig base_url=\"" + baseUrl + "\">";
  }

  private static final class ParsedBaseUrl {
    final String normalized;
    final String origin;
    final String path;

    ParsedBaseUrl(String normalized, String origin, String path) {
      this.normalized = normalized;
      this.origin = origin;
      this.path = path;
    }
  }
}
