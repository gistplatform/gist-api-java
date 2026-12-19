package com.getgist.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.time.DateTimeException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** HTTP/API failure from a non-2xx response, invalid 2xx JSON, or a 2xx error body. */
public class ApiError extends Error {
  private final Integer status;
  private final Map<String, List<String>> headers;
  private final String body;
  private final List<JsonNode> errors;
  private final String code;

  public ApiError(String message) {
    this(message, null, null, null, null, null);
  }

  public ApiError(
      String message,
      Integer status,
      Map<String, List<String>> headers,
      String body,
      List<JsonNode> errors,
      String code) {
    super(message == null ? "" : TextScrubber.scrub(message));
    this.status = status;
    this.headers = normalizeHeaders(headers);
    this.body = body;
    this.errors = filterErrors(errors);
    this.code = code;
  }

  static ApiError fromResponse(int status, Map<String, List<String>> headers, String body) {
    ErrorDetails details = ErrorDetails.from(body);
    String message = details.message;
    if (!TextScrubber.isUsableString(message)) {
      message = "HTTP " + status;
    }
    String safeBody = body == null ? "" : body;
    switch (status) {
      case 400:
        return new BadRequestError(message, status, headers, safeBody, details.errors, details.code);
      case 401:
        return new AuthenticationError(message, status, headers, safeBody, details.errors, details.code);
      case 403:
        return new PermissionError(message, status, headers, safeBody, details.errors, details.code);
      case 404:
        return new NotFoundError(message, status, headers, safeBody, details.errors, details.code);
      case 422:
        return new UnprocessableEntityError(
            message, status, headers, safeBody, details.errors, details.code);
      case 429:
        return new RateLimitError(message, status, headers, safeBody, details.errors, details.code);
      default:
        if (status >= 500 && status <= 599) {
          return new ServerError(message, status, headers, safeBody, details.errors, details.code);
        }
        return new ApiError(message, status, headers, safeBody, details.errors, details.code);
    }
  }

  static UnprocessableEntityError fromErrorBody(
      int status, Map<String, List<String>> headers, String body) {
    ErrorDetails details = ErrorDetails.from(body);
    String message = details.message;
    if (!TextScrubber.isUsableString(message)) {
      message = "The API returned errors with HTTP " + status;
    }
    String safeBody = body == null ? "" : body;
    return new UnprocessableEntityError(
        message, status, headers, safeBody, details.errors, details.code);
  }

  public Integer getStatus() {
    return status;
  }

  public Map<String, List<String>> getHeaders() {
    return headers;
  }

  public String getBody() {
    return body;
  }

  public List<JsonNode> getErrors() {
    return errors;
  }

  public String getCode() {
    return code;
  }

  static Map<String, List<String>> normalizeHeaders(Map<String, List<String>> values) {
    if (values == null || values.isEmpty()) {
      return Collections.emptyMap();
    }
    Map<String, List<String>> result = new LinkedHashMap<>();
    for (Map.Entry<String, List<String>> entry : values.entrySet()) {
      if (entry.getKey() == null) {
        continue;
      }
      String key = entry.getKey().toLowerCase(Locale.ROOT);
      List<String> target = result.computeIfAbsent(key, ignored -> new ArrayList<>());
      if (entry.getValue() != null) {
        for (String value : entry.getValue()) {
          if (value != null) {
            target.add(value);
          }
        }
      }
      if (target.isEmpty()) {
        result.put(key, target);
      }
    }
    Map<String, List<String>> immutable = new LinkedHashMap<>();
    for (Map.Entry<String, List<String>> entry : result.entrySet()) {
      immutable.put(entry.getKey(), Collections.unmodifiableList(new ArrayList<>(entry.getValue())));
    }
    return Collections.unmodifiableMap(immutable);
  }

  private static List<JsonNode> filterErrors(List<JsonNode> values) {
    if (values == null || values.isEmpty()) {
      return Collections.emptyList();
    }
    List<JsonNode> result = new ArrayList<>();
    for (JsonNode value : values) {
      if (value != null && value.isObject()) {
        result.add(value);
      }
    }
    return Collections.unmodifiableList(result);
  }

  static final class ErrorDetails {
    final List<JsonNode> errors;
    final String code;
    final String message;

    private ErrorDetails(List<JsonNode> errors, String code, String message) {
      this.errors = errors;
      this.code = code;
      this.message = message;
    }

    static ErrorDetails from(String body) {
      List<JsonNode> noErrors = Collections.emptyList();
      if (body == null || isBlank(body)) {
        return new ErrorDetails(noErrors, null, null);
      }
      JsonNode root;
      try {
        root = Json.parse(body);
      } catch (Exception e) {
        return new ErrorDetails(noErrors, null, null);
      }
      if (root == null || !root.isObject()) {
        return new ErrorDetails(noErrors, null, null);
      }

      List<JsonNode> structuredErrors = noErrors;
      String code = null;
      String candidate = null;
      JsonNode rawErrors = root.get("errors");
      if (rawErrors != null) {
        if (rawErrors.isArray()) {
          List<JsonNode> objects = new ArrayList<>();
          for (JsonNode item : rawErrors) {
            if (item != null && item.isObject()) {
              objects.add(item);
            }
          }
          if (!objects.isEmpty()) {
            JsonNode first = objects.get(0);
            code = extractCode(first.get("code"));
            JsonNode messageNode = first.get("message");
            if (messageNode != null && messageNode.isTextual()) {
              String text = messageNode.textValue();
              if (TextScrubber.isUsableString(text)) {
                candidate = TextScrubber.scrub(text);
              }
            }
            structuredErrors = Collections.unmodifiableList(objects);
          } else {
            for (JsonNode item : rawErrors) {
              if (item != null && item.isTextual()) {
                String text = item.textValue();
                if (TextScrubber.isUsableString(text)) {
                  candidate = TextScrubber.scrub(text);
                  break;
                }
              }
            }
          }
        } else if (rawErrors.isTextual()) {
          String text = rawErrors.textValue();
          if (TextScrubber.isUsableString(text)) {
            candidate = TextScrubber.scrub(text);
          }
        }
      }

      if (!TextScrubber.isUsableString(candidate)) {
        JsonNode messageNode = root.get("message");
        if (messageNode != null && messageNode.isTextual()) {
          String text = messageNode.textValue();
          if (TextScrubber.isUsableString(text)) {
            candidate = TextScrubber.scrub(text);
          }
        }
      }
      if (!TextScrubber.isUsableString(candidate)) {
        JsonNode errorNode = root.get("error");
        if (errorNode != null && errorNode.isTextual()) {
          String text = errorNode.textValue();
          if (TextScrubber.isUsableString(text)) {
            candidate = TextScrubber.scrub(text);
          }
        }
      }
      return new ErrorDetails(structuredErrors, code, candidate);
    }

    private static String extractCode(JsonNode codeNode) {
      if (codeNode == null || codeNode.isNull() || codeNode.isMissingNode()) {
        return null;
      }
      if (codeNode.isTextual()) {
        return TextScrubber.scrub(codeNode.textValue());
      }
      if (codeNode.isValueNode()) {
        return codeNode.asText();
      }
      return codeNode.toString();
    }

    private static boolean isBlank(String value) {
      for (int i = 0; i < value.length(); i++) {
        if (!Character.isWhitespace(value.charAt(i))) {
          return false;
        }
      }
      return true;
    }
  }

  static Long parseLongHeader(Map<String, List<String>> headers, String name) {
    List<String> values = headers.get(name);
    if (values == null || values.isEmpty()) {
      return null;
    }
    String raw = values.get(0);
    if (raw == null) {
      return null;
    }
    try {
      return Long.parseLong(raw.trim());
    } catch (NumberFormatException e) {
      return null;
    }
  }

  static Instant parseInstantHeader(Map<String, List<String>> headers, String name) {
    Long epochSeconds = parseLongHeader(headers, name);
    if (epochSeconds == null) {
      return null;
    }
    try {
      return Instant.ofEpochSecond(epochSeconds);
    } catch (DateTimeException | ArithmeticException e) {
      return null;
    }
  }
}
