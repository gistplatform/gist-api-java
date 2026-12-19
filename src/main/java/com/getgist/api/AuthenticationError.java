package com.getgist.api;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.List;
import java.util.Map;

public class AuthenticationError extends ApiError {
  public AuthenticationError(String message) {
    super(message);
  }

  AuthenticationError(
      String message,
      int status,
      Map<String, List<String>> headers,
      String body,
      List<JsonNode> errors,
      String code) {
    super(message, status, headers, body, errors, code);
  }
}
