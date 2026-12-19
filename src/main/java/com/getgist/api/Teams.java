package com.getgist.api;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.concurrent.CompletableFuture;

/** Teams resource: list active teams and fetch one team by id. */
public final class Teams extends Resource {
  Teams(Transport transport) {
    super(transport);
  }

  public Page list() {
    return listAt("/teams", null, "teams");
  }

  public CompletableFuture<Page> listAsync() {
    return listAtAsync("/teams", null, "teams");
  }

  public JsonNode find(Object id) {
    return httpGet(path("teams", requireId(id)), "team");
  }

  public CompletableFuture<JsonNode> findAsync(Object id) {
    return asyncCall(() -> httpGetAsync(path("teams", requireId(id)), "team"));
  }
}
