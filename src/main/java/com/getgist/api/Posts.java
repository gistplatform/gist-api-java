package com.getgist.api;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/**
 * Private Feedback posts with synchronous and CompletableFuture operations: listing, retrieval,
 * draft editing, caller-reviewed publishing, unpublishing and status previews and changes. Lists
 * wrap {@code posts} records; post actions unwrap {@code post} and previews unwrap {@code preview},
 * preserving separate draft and live payloads.
 */
public final class Posts extends Resource {
  Posts(Transport transport) {
    super(transport);
  }

  public Page list() {
    return list(null);
  }

  public Page list(Map<String, ?> query) {
    return listAt("/posts", query, "posts");
  }

  public CompletableFuture<Page> listAsync() {
    return listAsync(null);
  }

  public CompletableFuture<Page> listAsync(Map<String, ?> query) {
    return listAtAsync("/posts", query, "posts");
  }

  public JsonNode find(Object id) {
    return httpGet(path("posts", requireId(id)), "post");
  }

  public CompletableFuture<JsonNode> findAsync(Object id) {
    return asyncCall(() -> httpGetAsync(path("posts", requireId(id)), "post"));
  }

  public JsonNode create(Map<String, ?> attrs) {
    return httpPost("/posts", attributes(attrs), "post");
  }

  public CompletableFuture<JsonNode> createAsync(Map<String, ?> attrs) {
    return asyncCall(() -> httpPostAsync("/posts", attributes(attrs), "post"));
  }

  public JsonNode update(Object id, Map<String, ?> attrs) {
    return httpPatch(path("posts", requireId(id)), attributes(attrs), "post");
  }

  public CompletableFuture<JsonNode> updateAsync(Object id, Map<String, ?> attrs) {
    return asyncCall(() -> httpPatchAsync(
        path("posts", requireId(id)), attributes(attrs), "post"));
  }

  public JsonNode preview(Object id, Map<String, ?> attrs) {
    return httpPost(
        path("posts", requireId(id), "preview"), attributes(attrs), "preview");
  }

  public CompletableFuture<JsonNode> previewAsync(Object id, Map<String, ?> attrs) {
    return asyncCall(() -> httpPostAsync(
        path("posts", requireId(id), "preview"), attributes(attrs), "preview"));
  }

  public JsonNode publish(Object id, Map<String, ?> attrs) {
    return httpPost(
        path("posts", requireId(id), "publish"), attributes(attrs), "post");
  }

  public CompletableFuture<JsonNode> publishAsync(Object id, Map<String, ?> attrs) {
    return asyncCall(() -> httpPostAsync(
        path("posts", requireId(id), "publish"), attributes(attrs), "post"));
  }

  public JsonNode unpublish(Object id, Map<String, ?> attrs) {
    return httpPost(
        path("posts", requireId(id), "unpublish"), attributes(attrs), "post");
  }

  public CompletableFuture<JsonNode> unpublishAsync(Object id, Map<String, ?> attrs) {
    return asyncCall(() -> httpPostAsync(
        path("posts", requireId(id), "unpublish"), attributes(attrs), "post"));
  }

  public JsonNode statusPreview(Object id, Map<String, ?> attrs) {
    return httpPost(
        path("posts", requireId(id), "status_preview"), attributes(attrs), "preview");
  }

  public CompletableFuture<JsonNode> statusPreviewAsync(Object id, Map<String, ?> attrs) {
    return asyncCall(() -> httpPostAsync(
        path("posts", requireId(id), "status_preview"), attributes(attrs), "preview"));
  }

  public JsonNode changeStatus(Object id, Map<String, ?> attrs) {
    return httpPost(
        path("posts", requireId(id), "change_status"), attributes(attrs), "post");
  }

  public CompletableFuture<JsonNode> changeStatusAsync(Object id, Map<String, ?> attrs) {
    return asyncCall(() -> httpPostAsync(
        path("posts", requireId(id), "change_status"), attributes(attrs), "post"));
  }
}
