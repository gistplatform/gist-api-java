package com.getgist.api;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/**
 * Feedback insights listing, retrieval, capture, edits and transcript extraction, with sync
 * and CompletableFuture operations. Single-record methods unwrap the {@code insight} or
 * {@code extraction} envelope and pass attributes through literally.
 */
public final class Insights extends Resource {
  Insights(Transport transport) {
    super(transport);
  }

  public Page list() {
    return list(null);
  }

  public Page list(Map<String, ?> query) {
    return listAt("/insights", query, "insights");
  }

  public CompletableFuture<Page> listAsync() {
    return listAsync(null);
  }

  public CompletableFuture<Page> listAsync(Map<String, ?> query) {
    return listAtAsync("/insights", query, "insights");
  }

  public JsonNode find(Object id) {
    return httpGet(path("insights", requireId(id)), "insight");
  }

  public CompletableFuture<JsonNode> findAsync(Object id) {
    return asyncCall(() -> httpGetAsync(path("insights", requireId(id)), "insight"));
  }

  public JsonNode create(Map<String, ?> attrs) {
    return httpPost("/insights", attributes(attrs), "insight");
  }

  public CompletableFuture<JsonNode> createAsync(Map<String, ?> attrs) {
    return asyncCall(() -> httpPostAsync("/insights", attributes(attrs), "insight"));
  }

  public JsonNode update(Object id, Map<String, ?> attrs) {
    return httpPatch(path("insights", requireId(id)), attributes(attrs), "insight");
  }

  public CompletableFuture<JsonNode> updateAsync(Object id, Map<String, ?> attrs) {
    return asyncCall(() -> httpPatchAsync(
        path("insights", requireId(id)), attributes(attrs), "insight"));
  }

  public JsonNode extract(Map<String, ?> attrs) {
    return httpPost("/insights/extractions", attributes(attrs), "extraction");
  }

  public CompletableFuture<JsonNode> extractAsync(Map<String, ?> attrs) {
    return asyncCall(() -> httpPostAsync(
        "/insights/extractions", attributes(attrs), "extraction"));
  }

  public JsonNode extraction(Object requestId) {
    return httpGet(
        path("insights", "extractions", requireId(requestId, "request_id")), "extraction");
  }

  public CompletableFuture<JsonNode> extractionAsync(Object requestId) {
    return asyncCall(() -> httpGetAsync(
        path("insights", "extractions", requireId(requestId, "request_id")), "extraction"));
  }
}
