package com.getgist.api;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/**
 * Public roadmap listing and live post lookup with synchronous and CompletableFuture operations.
 * Lists wrap {@code roadmap} records and find unwraps the {@code post} envelope by public post ID.
 */
public final class Roadmap extends Resource {
  Roadmap(Transport transport) {
    super(transport);
  }

  public Page list() {
    return list(null);
  }

  public Page list(Map<String, ?> query) {
    return listAt("/roadmap", query, "roadmap");
  }

  public CompletableFuture<Page> listAsync() {
    return listAsync(null);
  }

  public CompletableFuture<Page> listAsync(Map<String, ?> query) {
    return listAtAsync("/roadmap", query, "roadmap");
  }

  public JsonNode find(Object postId) {
    return httpGet(path("roadmap", requireId(postId, "post_id")), "post");
  }

  public CompletableFuture<JsonNode> findAsync(Object postId) {
    return asyncCall(
        () -> httpGetAsync(path("roadmap", requireId(postId, "post_id")), "post"));
  }
}
