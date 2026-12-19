package com.getgist.api;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/** Segments resource operations for the Gist API. */
public final class Segments extends Resource {
  Segments(Transport transport) {
    super(transport);
  }

  public Page list() {
    return list(null);
  }

  public Page list(Map<String, ?> query) {
    return listAt("/segments", query, "segments");
  }

  public CompletableFuture<Page> listAsync() {
    return listAsync(null);
  }

  public CompletableFuture<Page> listAsync(Map<String, ?> query) {
    return asyncCall(() -> listAtAsync("/segments", query, "segments"));
  }

  public JsonNode find(Object id) {
    return find(id, null);
  }

  public JsonNode find(Object id, Map<String, ?> query) {
    Object segmentId = requireId(id);
    return httpGet(path("segments", segmentId), query, "segment");
  }

  public CompletableFuture<JsonNode> findAsync(Object id) {
    return findAsync(id, null);
  }

  public CompletableFuture<JsonNode> findAsync(Object id, Map<String, ?> query) {
    return asyncCall(() -> httpGetAsync(
        path("segments", requireId(id)), query, "segment"));
  }
}
