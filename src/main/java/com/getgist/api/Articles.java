package com.getgist.api;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/** Articles resource with literal wire attributes, sync and CompletableFuture operations. */
public final class Articles extends Resource {
  Articles(Transport transport) {
    super(transport);
  }

  public Page list() {
    return listAt("/articles", null, "articles");
  }

  public Page list(Map<String, ?> query) {
    return listAt("/articles", query, "articles");
  }

  public CompletableFuture<Page> listAsync() {
    return listAtAsync("/articles", null, "articles");
  }

  public CompletableFuture<Page> listAsync(Map<String, ?> query) {
    return listAtAsync("/articles", query, "articles");
  }

  public JsonNode find(Object id) {
    return httpGet(path("articles", requireId(id)), "article");
  }

  public CompletableFuture<JsonNode> findAsync(Object id) {
    return asyncCall(() -> httpGetAsync(path("articles", requireId(id)), "article"));
  }

  public JsonNode create(Map<String, ?> attrs) {
    return httpPost("/articles", attributes(attrs), "article");
  }

  public CompletableFuture<JsonNode> createAsync(Map<String, ?> attrs) {
    return asyncCall(() -> httpPostAsync("/articles", attributes(attrs), "article"));
  }

  public JsonNode update(Object id, Map<String, ?> attrs) {
    Object checked = requireId(id);
    return httpPatch(path("articles", checked), attributes(attrs), "article");
  }

  public CompletableFuture<JsonNode> updateAsync(Object id, Map<String, ?> attrs) {
    return asyncCall(() -> {
      Object checked = requireId(id);
      return httpPatchAsync(path("articles", checked), attributes(attrs), "article");
    });
  }

  public JsonNode delete(Object id) {
    Object checked = requireId(id);
    return httpDelete(path("articles", checked), null, null, null, "message");
  }

  public CompletableFuture<JsonNode> deleteAsync(Object id) {
    return asyncCall(() -> {
      Object checked = requireId(id);
      return httpDeleteAsync(path("articles", checked), null, null, null, "message");
    });
  }

  public Page search() {
    return search(null);
  }

  public Page search(Map<String, ?> query) {
    return listAt("/articles/search", query, "articles");
  }

  public CompletableFuture<Page> searchAsync() {
    return listAtAsync("/articles/search", null, "articles");
  }

  public CompletableFuture<Page> searchAsync(Map<String, ?> query) {
    return listAtAsync("/articles/search", query, "articles");
  }

  public JsonNode settings() {
    return httpGet("/articles/settings", "knowledgebase_setting");
  }

  public CompletableFuture<JsonNode> settingsAsync() {
    return httpGetAsync("/articles/settings", "knowledgebase_setting");
  }
}
