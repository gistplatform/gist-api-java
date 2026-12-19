package com.getgist.api;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Collections;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/** Teammates resource: list active teammates, fetch one, and look up by email. */
public final class Teammates extends Resource {
  Teammates(Transport transport) {
    super(transport);
  }

  public Page list() {
    return listAt("/teammates", null, "teammates");
  }

  public CompletableFuture<Page> listAsync() {
    return listAtAsync("/teammates", null, "teammates");
  }

  public JsonNode find(Object id) {
    return httpGet(path("teammates", requireId(id)), "teammate");
  }

  public CompletableFuture<JsonNode> findAsync(Object id) {
    return asyncCall(() -> httpGetAsync(path("teammates", requireId(id)), "teammate"));
  }

  public JsonNode findBy(Map<String, ?> lookup) {
    return httpGet("/teammates", emailQuery(lookup), "teammate");
  }

  public CompletableFuture<JsonNode> findByAsync(Map<String, ?> lookup) {
    return asyncCall(() -> httpGetAsync("/teammates", emailQuery(lookup), "teammate"));
  }

  private static Map<String, Object> emailQuery(Map<String, ?> lookup) {
    Object email = lookup == null ? null : lookup.get("email");
    return Collections.singletonMap("email", requireLookup("email", email, false));
  }
}
