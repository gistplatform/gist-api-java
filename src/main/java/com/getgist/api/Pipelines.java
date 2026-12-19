package com.getgist.api;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/** Pipelines resource: list, CRUD and async parity. */
public final class Pipelines extends Resource {
  Pipelines(Transport transport) {
    super(transport);
  }

  public Page list() {
    return listAt("/pipelines", null, "pipelines");
  }

  public CompletableFuture<Page> listAsync() {
    return listAtAsync("/pipelines", null, "pipelines");
  }

  public JsonNode find(Object id) {
    return httpGet(path("pipelines", requireId(id)), "pipeline");
  }

  public CompletableFuture<JsonNode> findAsync(Object id) {
    return asyncCall(() -> httpGetAsync(path("pipelines", requireId(id)), "pipeline"));
  }

  public JsonNode create(Map<String, ?> attrs) {
    return httpPost("/pipelines", attributes(attrs), "pipeline");
  }

  public CompletableFuture<JsonNode> createAsync(Map<String, ?> attrs) {
    return asyncCall(() -> httpPostAsync("/pipelines", attributes(attrs), "pipeline"));
  }

  public JsonNode update(Object id, Map<String, ?> attrs) {
    return httpPatch(path("pipelines", requireId(id)), attributes(attrs), "pipeline");
  }

  public CompletableFuture<JsonNode> updateAsync(Object id, Map<String, ?> attrs) {
    return asyncCall(() -> httpPatchAsync(
        path("pipelines", requireId(id)), attributes(attrs), "pipeline"));
  }

  public JsonNode delete(Object id) {
    return httpDelete(path("pipelines", requireId(id)), "pipeline");
  }

  public CompletableFuture<JsonNode> deleteAsync(Object id) {
    return asyncCall(() -> httpDeleteAsync(path("pipelines", requireId(id)), "pipeline"));
  }
}
