package com.getgist.api;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.List;
import java.util.Map;

public class ServerError extends ApiError {
  public ServerError(String message) {
    super(message);
  }

  ServerError(
      String message,
      int status,
      Map<String, List<String>> headers,
      String body,
      List<JsonNode> errors,
      String code) {
    super(message, status, headers, body, errors, code);
  }
}
