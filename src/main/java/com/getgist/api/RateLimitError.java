package com.getgist.api;

import com.fasterxml.jackson.databind.JsonNode;
import java.time.Instant;
import java.util.List;
import java.util.Map;

public class RateLimitError extends ApiError {
  private final Long limit;
  private final Instant resetAt;

  public RateLimitError(String message) {
    super(message);
    this.limit = null;
    this.resetAt = null;
  }

  RateLimitError(
      String message,
      int status,
      Map<String, List<String>> headers,
      String body,
      List<JsonNode> errors,
      String code) {
    super(message, status, headers, body, errors, code);
    this.limit = parseLongHeader(getHeaders(), "x-ratelimit-limit");
    this.resetAt = parseInstantHeader(getHeaders(), "x-ratelimit-reset");
  }

  public Long getLimit() {
    return limit;
  }

  public Instant getResetAt() {
    return resetAt;
  }
}
