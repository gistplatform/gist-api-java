package com.getgist.api;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/**
 * Ideas resource with literal wire attributes, sync and CompletableFuture operations, including
 * caller-reviewed status previews and changes.
 */
public final class Ideas extends Resource {
  Ideas(Transport transport) {
    super(transport);
  }

  public Page list() {
    return list(null);
  }

  public Page list(Map<String, ?> query) {
    return listAt("/ideas", query, "ideas");
  }

  public CompletableFuture<Page> listAsync() {
    return listAsync(null);
  }

  public CompletableFuture<Page> listAsync(Map<String, ?> query) {
    return listAtAsync("/ideas", query, "ideas");
  }

  public JsonNode find(Object id) {
    return httpGet(path("ideas", requireId(id)), "idea");
  }

  public CompletableFuture<JsonNode> findAsync(Object id) {
    return asyncCall(() -> httpGetAsync(path("ideas", requireId(id)), "idea"));
  }

  public JsonNode create(Map<String, ?> attrs) {
    return httpPost("/ideas", attributes(attrs), "idea");
  }

  public CompletableFuture<JsonNode> createAsync(Map<String, ?> attrs) {
    return asyncCall(() -> httpPostAsync("/ideas", attributes(attrs), "idea"));
  }

  public JsonNode update(Object id, Map<String, ?> attrs) {
    return httpPatch(path("ideas", requireId(id)), attributes(attrs), "idea");
  }

  public CompletableFuture<JsonNode> updateAsync(Object id, Map<String, ?> attrs) {
    return asyncCall(() -> httpPatchAsync(
        path("ideas", requireId(id)), attributes(attrs), "idea"));
  }

  public JsonNode statusPreview(Object id, Map<String, ?> attrs) {
    return httpPost(
        path("ideas", requireId(id), "status_preview"), attributes(attrs), "preview");
  }

  public CompletableFuture<JsonNode> statusPreviewAsync(Object id, Map<String, ?> attrs) {
    return asyncCall(() -> httpPostAsync(
        path("ideas", requireId(id), "status_preview"), attributes(attrs), "preview"));
  }

  public JsonNode changeStatus(Object id, Map<String, ?> attrs) {
    return httpPost(
        path("ideas", requireId(id), "change_status"), attributes(attrs), "idea");
  }

  public CompletableFuture<JsonNode> changeStatusAsync(Object id, Map<String, ?> attrs) {
    return asyncCall(() -> httpPostAsync(
        path("ideas", requireId(id), "change_status"), attributes(attrs), "idea"));
  }
}
