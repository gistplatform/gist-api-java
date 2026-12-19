package com.getgist.api;

import java.io.IOException;
import java.io.InputStream;
import java.util.Properties;

final class Version {
  static final String SDK_VERSION = loadVersion();
  static final String USER_AGENT = buildUserAgent();

  private Version() {
  }

  private static String loadVersion() {
    try (InputStream input = Version.class.getResourceAsStream("/com/getgist/api/version.properties")) {
      if (input == null) {
        throw new IllegalStateException("Missing SDK version resource");
      }
      Properties properties = new Properties();
      properties.load(input);
      String version = properties.getProperty("version");
      if (version == null || version.trim().isEmpty()) {
        throw new IllegalStateException("Missing SDK version property");
      }
      return version.trim();
    } catch (IOException e) {
      throw new IllegalStateException("Unable to read SDK version resource", e);
    }
  }

  private static String buildUserAgent() {
    String runtime = System.getProperty("java.version");
    if (runtime == null || runtime.trim().isEmpty()) {
      runtime = Runtime.version().toString();
    }
    return "gist-api-java/" + SDK_VERSION + " java/" + runtime;
  }
}
