package com.getgist.api;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.concurrent.CompletableFuture;

/** NewsCenters resource, returning an unpaginated Page for list and unwrapped records for find. */
public final class NewsCenters extends Resource {
  NewsCenters(Transport transport) {
    super(transport);
  }

  public Page list() {
    return listAt("/news_centers", null, "news_centers");
  }

  public CompletableFuture<Page> listAsync() {
    return listAtAsync("/news_centers", null, "news_centers");
  }

  public JsonNode find(Object id) {
    return httpGet(path("news_centers", requireId(id)), "news_center");
  }

  public CompletableFuture<JsonNode> findAsync(Object id) {
    return asyncCall(() -> httpGetAsync(path("news_centers", requireId(id)), "news_center"));
  }
}
