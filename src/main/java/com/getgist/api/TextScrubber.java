package com.getgist.api;

import java.nio.charset.StandardCharsets;

final class TextScrubber {
  private TextScrubber() {
  }

  static String scrub(String value) {
    if (value == null) {
      return null;
    }
    StringBuilder result = new StringBuilder(value.length());
    for (int i = 0; i < value.length(); i++) {
      char c = value.charAt(i);
      if (Character.isHighSurrogate(c)) {
        if (i + 1 < value.length() && Character.isLowSurrogate(value.charAt(i + 1))) {
          result.append(c).append(value.charAt(i + 1));
          i++;
        } else {
          result.append('\uFFFD');
        }
      } else if (Character.isLowSurrogate(c)) {
        result.append('\uFFFD');
      } else {
        result.append(c);
      }
    }
    return result.toString();
  }

  static String decodeUtf8(byte[] bytes) {
    if (bytes == null || bytes.length == 0) {
      return "";
    }
    return scrub(new String(bytes, StandardCharsets.UTF_8));
  }

  static boolean isUsableString(String value) {
    if (value == null) {
      return false;
    }
    String text = scrub(value);
    int start = 0;
    int end = text.length();
    while (start < end && isStripWhitespace(text.charAt(start))) {
      start++;
    }
    while (end > start && isStripWhitespace(text.charAt(end - 1))) {
      end--;
    }
    return start < end;
  }

  static boolean isWhitespaceOnly(String value) {
    if (value == null) {
      return true;
    }
    for (int i = 0; i < value.length(); i++) {
      if (!Character.isWhitespace(value.charAt(i))) {
        return false;
      }
    }
    return true;
  }

  private static boolean isStripWhitespace(char c) {
    return c == ' ' || c == '\t' || c == '\n' || c == '\r' || c == '\f' || c == '\u000B' || c == '\0';
  }
}
