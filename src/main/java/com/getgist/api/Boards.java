package com.getgist.api;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/**
 * Feedback boards listing and lookup with synchronous and CompletableFuture operations. The list
 * sends paging parameters only and the find unwraps the {@code board} envelope.
 */
public final class Boards extends Resource {
  Boards(Transport transport) {
    super(transport);
  }

  public Page list() {
    return list(null);
  }

  public Page list(Map<String, ?> query) {
    return listAt("/boards", query, "boards");
  }

  public CompletableFuture<Page> listAsync() {
    return listAsync(null);
  }

  public CompletableFuture<Page> listAsync(Map<String, ?> query) {
    return listAtAsync("/boards", query, "boards");
  }

  public JsonNode find(Object id) {
    return httpGet(path("boards", requireId(id)), "board");
  }

  public CompletableFuture<JsonNode> findAsync(Object id) {
    return asyncCall(() -> httpGetAsync(path("boards", requireId(id)), "board"));
  }
}
