package com.getgist.api;

import java.io.UnsupportedEncodingException;
import java.lang.reflect.Array;
import java.math.BigInteger;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

final class HttpEncoding {
  private HttpEncoding() {
  }

  static String encodePathSegment(Object segment) {
    String value = String.valueOf(segment);
    return formEncode(value).replace("+", "%20").replace(".", "%2E");
  }

  static String path(Object... segments) {
    StringBuilder result = new StringBuilder();
    for (Object segment : segments) {
      result.append('/').append(encodePathSegment(segment));
    }
    return result.length() == 0 ? "/" : result.toString();
  }

  static String encodeQuery(Map<String, ?> query) {
    if (query == null || query.isEmpty()) {
      return null;
    }
    List<String> pairs = new ArrayList<>();
    for (Map.Entry<String, ?> entry : query.entrySet()) {
      Object value = entry.getValue();
      if (value == null) {
        continue;
      }
      String key = entry.getKey() == null ? "" : entry.getKey();
      if (value instanceof Iterable<?>) {
        for (Object item : (Iterable<?>) value) {
          pairs.add(formPair(key, item));
        }
      } else if (value.getClass().isArray()) {
        int length = Array.getLength(value);
        for (int i = 0; i < length; i++) {
          pairs.add(formPair(key, Array.get(value, i)));
        }
      } else {
        pairs.add(formPair(key, value));
      }
    }
    if (pairs.isEmpty()) {
      return null;
    }
    return String.join("&", pairs);
  }

  private static String formPair(String key, Object value) {
    String text = value == null ? "" : String.valueOf(value);
    return formEncode(key) + "=" + formEncode(text);
  }

  static Object requireId(Object value, String name) {
    if (value == null) {
      throw new IllegalArgumentException(name + " is required");
    }
    if (value instanceof String) {
      String text = (String) value;
      if (TextScrubber.isUsableString(text) == false) {
        throw new IllegalArgumentException(name + " is required");
      }
      if (".".equals(text) || "..".equals(text) || !text.equals(TextScrubber.scrub(text))) {
        throw new IllegalArgumentException(name + " is invalid");
      }
      return value;
    }
    if (value instanceof Byte
        || value instanceof Short
        || value instanceof Integer
        || value instanceof Long
        || value instanceof BigInteger) {
      return value;
    }
    throw new IllegalArgumentException(name + " is invalid");
  }

  private static String formEncode(String value) {
    try {
      return URLEncoder.encode(value, StandardCharsets.UTF_8.name());
    } catch (UnsupportedEncodingException e) {
      throw new AssertionError(e);
    }
  }
}
