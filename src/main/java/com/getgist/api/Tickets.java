package com.getgist.api;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/** Tickets resource: paginated ticket list and ticket lookup. */
public final class Tickets extends Resource {
  Tickets(Transport transport) {
    super(transport);
  }

  public Page list() {
    return list(null);
  }

  public Page list(Map<String, ?> query) {
    return listAt("/tickets", query, "tickets");
  }

  public CompletableFuture<Page> listAsync() {
    return listAsync(null);
  }

  public CompletableFuture<Page> listAsync(Map<String, ?> query) {
    return listAtAsync("/tickets", query, "tickets");
  }

  public JsonNode find(Object id) {
    return httpGet(path("tickets", requireId(id)), "ticket");
  }

  public CompletableFuture<JsonNode> findAsync(Object id) {
    return asyncCall(() -> httpGetAsync(path("tickets", requireId(id)), "ticket"));
  }
}
