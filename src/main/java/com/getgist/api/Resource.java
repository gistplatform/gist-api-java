package com.getgist.api;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;

/**
 * Shared resource behaviour: validation helpers, request/response helpers, envelope/marker
 * handling and sync/async/list plumbing. Resource classes add the public operation methods.
 */
public abstract class Resource {
  protected final Transport transport;

  protected Resource(Transport transport) {
    this.transport = transport;
  }

  @Override
  public String toString() {
    return "#<" + getClass().getSimpleName() + ">";
  }

  protected static String expectedKey(String envelope, String marker) {
    return marker != null ? marker : envelope;
  }

  protected static JsonNode unwrap(JsonNode body, String envelope) {
    if (body != null && body.isObject() && envelope != null && body.has(envelope)) {
      return body.get(envelope);
    }
    return body;
  }

  protected static Object requireId(Object value, String name) {
    return Request.requireId(value, name);
  }

  protected static Object requireId(Object value) {
    return requireId(value, "id");
  }

  protected static String path(Object... segments) {
    return Request.path(segments);
  }

  protected static String encodePathSegment(Object segment) {
    return Request.encodePathSegment(segment);
  }

  protected static Object requireNotBlank(String name, Object value) {
    if (value == null) {
      throw new IllegalArgumentException(name + " must not be blank");
    }
    if (value instanceof String) {
      if (!TextScrubber.isUsableString((String) value)) {
        throw new IllegalArgumentException(name + " must not be blank");
      }
    } else if (String.valueOf(value).trim().isEmpty()) {
      throw new IllegalArgumentException(name + " must not be blank");
    }
    return value;
  }

  protected static Map<String, Object> requireExactlyOne(
      Map<String, ?> params, String... names) {
    Map<String, ?> source = params == null ? Collections.emptyMap() : params;
    Map<String, Object> provided = new LinkedHashMap<>();
    for (String name : names) {
      Object value = source.get(name);
      if (value == null) {
        continue;
      }
      if (value instanceof String && !TextScrubber.isUsableString((String) value)) {
        throw new IllegalArgumentException(name + " must not be blank");
      }
      provided.put(name, value);
    }
    if (provided.size() != 1) {
      throw new IllegalArgumentException("pass exactly one of " + String.join(" or ", names));
    }
    return provided;
  }

  protected static void rejectLookupParams(
      Map<String, ?> params, String instead, String... names) {
    if (params == null) {
      return;
    }
    List<String> given = new ArrayList<>();
    for (Object rawKey : params.keySet()) {
      String key = String.valueOf(rawKey);
      for (String name : names) {
        if (name.equals(key)) {
          given.add(key);
          break;
        }
      }
    }
    if (!given.isEmpty()) {
      throw new IllegalArgumentException(
          String.join(" and ", given) + " looks up one record; use " + instead);
    }
  }

  protected static Map<String, Object> attributes(Map<?, ?> attrs) {
    Map<String, Object> result = new LinkedHashMap<>();
    if (attrs == null) {
      return result;
    }
    for (Map.Entry<?, ?> entry : attrs.entrySet()) {
      result.put(String.valueOf(entry.getKey()), entry.getValue());
    }
    return result;
  }

  protected static Map<String, Object> mergeForced(
      Map<String, ?> attrs, Map<String, ?> forced) {
    Map<String, Object> result = attributes(attrs);
    if (forced != null) {
      for (Map.Entry<?, ?> entry : forced.entrySet()) {
        result.put(String.valueOf(entry.getKey()), entry.getValue());
      }
    }
    return result;
  }

  protected static Map<String, Object> mergeForced(
      Map<String, ?> attrs, String key, Object value) {
    Map<String, Object> result = attributes(attrs);
    result.put(key, value);
    return result;
  }

  protected static <T> CompletableFuture<T> asyncCall(
      Supplier<CompletableFuture<T>> action) {
    try {
      return action.get();
    } catch (RuntimeException e) {
      return CompletableFuture.failedFuture(e);
    }
  }

  protected Request request(
      Request.Method method,
      String path,
      Map<String, ?> query,
      Map<String, ?> body,
      String envelope,
      String marker) {
    Request.Builder builder = Request.builder(method, path);
    if (query != null) {
      builder.query(query);
    }
    if (body != null) {
      builder.body(body);
    }
    return builder.expect(expectedKey(envelope, marker)).build();
  }

  protected JsonNode execute(Request request, String envelope) {
    return unwrap(transport.request(request), envelope);
  }

  protected CompletableFuture<JsonNode> executeAsync(
      Request request, String envelope) {
    return asyncCall(() -> Futures.map(
        transport.requestAsync(request), body -> unwrap(body, envelope)));
  }

  protected JsonNode httpGet(String path, String envelope) {
    return httpGet(path, null, envelope, null);
  }

  protected JsonNode httpGet(String path, Map<String, ?> query, String envelope) {
    return httpGet(path, query, envelope, null);
  }

  protected JsonNode httpGet(
      String path, Map<String, ?> query, String envelope, String marker) {
    return execute(request(Request.Method.GET, path, query, null, envelope, marker), envelope);
  }

  protected CompletableFuture<JsonNode> httpGetAsync(String path, String envelope) {
    return httpGetAsync(path, null, envelope, null);
  }

  protected CompletableFuture<JsonNode> httpGetAsync(
      String path, Map<String, ?> query, String envelope) {
    return httpGetAsync(path, query, envelope, null);
  }

  protected CompletableFuture<JsonNode> httpGetAsync(
      String path, Map<String, ?> query, String envelope, String marker) {
    return asyncCall(() -> executeAsync(
        request(Request.Method.GET, path, query, null, envelope, marker), envelope));
  }

  protected JsonNode httpPost(String path, Map<String, ?> body, String envelope) {
    return httpPost(path, body, envelope, null);
  }

  protected JsonNode httpPost(
      String path, Map<String, ?> body, String envelope, String marker) {
    return execute(request(Request.Method.POST, path, null, body, envelope, marker), envelope);
  }

  protected CompletableFuture<JsonNode> httpPostAsync(
      String path, Map<String, ?> body, String envelope) {
    return httpPostAsync(path, body, envelope, null);
  }

  protected CompletableFuture<JsonNode> httpPostAsync(
      String path, Map<String, ?> body, String envelope, String marker) {
    return asyncCall(() -> executeAsync(
        request(Request.Method.POST, path, null, body, envelope, marker), envelope));
  }

  protected JsonNode httpPatch(String path, Map<String, ?> body, String envelope) {
    return httpPatch(path, body, envelope, null);
  }

  protected JsonNode httpPatch(
      String path, Map<String, ?> body, String envelope, String marker) {
    return execute(request(Request.Method.PATCH, path, null, body, envelope, marker), envelope);
  }

  protected CompletableFuture<JsonNode> httpPatchAsync(
      String path, Map<String, ?> body, String envelope) {
    return httpPatchAsync(path, body, envelope, null);
  }

  protected CompletableFuture<JsonNode> httpPatchAsync(
      String path, Map<String, ?> body, String envelope, String marker) {
    return asyncCall(() -> executeAsync(
        request(Request.Method.PATCH, path, null, body, envelope, marker), envelope));
  }

  protected JsonNode httpDelete(String path, String envelope) {
    return httpDelete(path, null, null, envelope, null);
  }

  protected JsonNode httpDelete(
      String path, Map<String, ?> query, String envelope) {
    return httpDelete(path, query, null, envelope, null);
  }

  protected JsonNode httpDelete(
      String path, Map<String, ?> query, Map<String, ?> body, String envelope) {
    return httpDelete(path, query, body, envelope, null);
  }

  protected JsonNode httpDelete(
      String path, Map<String, ?> query, Map<String, ?> body, String envelope, String marker) {
    return execute(
        request(Request.Method.DELETE, path, query, body, envelope, marker), envelope);
  }

  protected CompletableFuture<JsonNode> httpDeleteAsync(String path, String envelope) {
    return httpDeleteAsync(path, null, null, envelope, null);
  }

  protected CompletableFuture<JsonNode> httpDeleteAsync(
      String path, Map<String, ?> query, String envelope) {
    return httpDeleteAsync(path, query, null, envelope, null);
  }

  protected CompletableFuture<JsonNode> httpDeleteAsync(
      String path, Map<String, ?> query, Map<String, ?> body, String envelope) {
    return httpDeleteAsync(path, query, body, envelope, null);
  }

  protected CompletableFuture<JsonNode> httpDeleteAsync(
      String path, Map<String, ?> query, Map<String, ?> body, String envelope, String marker) {
    return asyncCall(() -> executeAsync(
        request(Request.Method.DELETE, path, query, body, envelope, marker), envelope));
  }

  protected JsonNode httpUpload(String path, MultipartFile file, String envelope) {
    return httpUpload(path, file, envelope, null);
  }

  protected JsonNode httpUpload(
      String path, MultipartFile file, String envelope, String marker) {
    Request request = Request.upload(path, file)
        .expect(expectedKey(envelope, marker))
        .build();
    return execute(request, envelope);
  }

  protected CompletableFuture<JsonNode> httpUploadAsync(
      String path, MultipartFile file, String envelope) {
    return httpUploadAsync(path, file, envelope, null);
  }

  protected CompletableFuture<JsonNode> httpUploadAsync(
      String path, MultipartFile file, String envelope, String marker) {
    return asyncCall(() -> {
      Request request = Request.upload(path, file)
          .expect(expectedKey(envelope, marker))
          .build();
      return executeAsync(request, envelope);
    });
  }

  protected Page listAt(String path, Map<String, ?> query, String recordsKey) {
    Request request = Request.get(path).query(query).expect(recordsKey).build();
    JsonNode body = transport.request(request);
    return new Page(transport, body, recordsKey, request);
  }

  protected CompletableFuture<Page> listAtAsync(
      String path, Map<String, ?> query, String recordsKey) {
    return asyncCall(() -> {
      Request request = Request.get(path).query(query).expect(recordsKey).build();
      return Futures.map(
          transport.requestAsync(request),
          body -> new Page(transport, body, recordsKey, request));
    });
  }

  protected Page postListAt(
      String path, Map<String, ?> query, Map<String, ?> body, String recordsKey) {
    Request request = Request.builder(Request.Method.POST, path)
        .query(query)
        .body(body)
        .expect(recordsKey)
        .build();
    JsonNode response = transport.request(request);
    return new Page(transport, response, recordsKey, request);
  }

  protected CompletableFuture<Page> postListAtAsync(
      String path, Map<String, ?> query, Map<String, ?> body, String recordsKey) {
    return asyncCall(() -> {
      Request request = Request.builder(Request.Method.POST, path)
          .query(query)
          .body(body)
          .expect(recordsKey)
          .build();
      return Futures.map(
          transport.requestAsync(request),
          response -> new Page(transport, response, recordsKey, request));
    });
  }
}
