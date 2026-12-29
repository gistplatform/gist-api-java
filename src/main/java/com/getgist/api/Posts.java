package com.getgist.api;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/**
 * Private Feedback posts listing, retrieval and draft editing with synchronous and
 * CompletableFuture operations. Lists wrap {@code posts} records and find, create and update
 * unwrap the {@code post} envelope preserving separate draft and live payloads.
 */
public final class Posts extends Resource {
  Posts(Transport transport) {
    super(transport);
  }

  public Page list() {
    return list(null);
  }

  public Page list(Map<String, ?> query) {
    return listAt("/posts", query, "posts");
  }

  public CompletableFuture<Page> listAsync() {
    return listAsync(null);
  }

  public CompletableFuture<Page> listAsync(Map<String, ?> query) {
    return listAtAsync("/posts", query, "posts");
  }

  public JsonNode find(Object id) {
    return httpGet(path("posts", requireId(id)), "post");
  }

  public CompletableFuture<JsonNode> findAsync(Object id) {
    return asyncCall(() -> httpGetAsync(path("posts", requireId(id)), "post"));
  }

  public JsonNode create(Map<String, ?> attrs) {
    return httpPost("/posts", attributes(attrs), "post");
  }

  public CompletableFuture<JsonNode> createAsync(Map<String, ?> attrs) {
    return asyncCall(() -> httpPostAsync("/posts", attributes(attrs), "post"));
  }

  public JsonNode update(Object id, Map<String, ?> attrs) {
    return httpPatch(path("posts", requireId(id)), attributes(attrs), "post");
  }

  public CompletableFuture<JsonNode> updateAsync(Object id, Map<String, ?> attrs) {
    return asyncCall(() -> httpPatchAsync(
        path("posts", requireId(id)), attributes(attrs), "post"));
  }
}
