package com.getgist.api;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/** Article redirects resource with literal wire attributes, sync and CompletableFuture operations. */
public final class ArticleRedirects extends Resource {
  ArticleRedirects(Transport transport) {
    super(transport);
  }

  public Page list() {
    return listAt("/article_redirects", null, "redirects");
  }

  public Page list(Map<String, ?> query) {
    return listAt("/article_redirects", query, "redirects");
  }

  public CompletableFuture<Page> listAsync() {
    return listAtAsync("/article_redirects", null, "redirects");
  }

  public CompletableFuture<Page> listAsync(Map<String, ?> query) {
    return listAtAsync("/article_redirects", query, "redirects");
  }

  public JsonNode find(Object id) {
    return httpGet(path("article_redirects", requireId(id)), "redirect");
  }

  public CompletableFuture<JsonNode> findAsync(Object id) {
    return asyncCall(() -> httpGetAsync(path("article_redirects", requireId(id)), "redirect"));
  }

  public JsonNode create(Map<String, ?> attrs) {
    return httpPost("/article_redirects", attributes(attrs), "redirect");
  }

  public CompletableFuture<JsonNode> createAsync(Map<String, ?> attrs) {
    return asyncCall(() -> httpPostAsync("/article_redirects", attributes(attrs), "redirect"));
  }

  public JsonNode update(Object id, Map<String, ?> attrs) {
    Object checked = requireId(id);
    return httpPatch(path("article_redirects", checked), attributes(attrs), "redirect");
  }

  public CompletableFuture<JsonNode> updateAsync(Object id, Map<String, ?> attrs) {
    return asyncCall(() -> {
      Object checked = requireId(id);
      return httpPatchAsync(path("article_redirects", checked), attributes(attrs), "redirect");
    });
  }

  public JsonNode delete(Object id) {
    Object checked = requireId(id);
    return httpDelete(path("article_redirects", checked), null, null, null, "deleted");
  }

  public CompletableFuture<JsonNode> deleteAsync(Object id) {
    return asyncCall(() -> {
      Object checked = requireId(id);
      return httpDeleteAsync(path("article_redirects", checked), null, null, null, "deleted");
    });
  }
}
