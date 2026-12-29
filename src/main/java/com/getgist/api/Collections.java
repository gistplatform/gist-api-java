package com.getgist.api;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/** Collections resource with literal wire attributes, sync and CompletableFuture operations. */
public final class Collections extends Resource {
  Collections(Transport transport) {
    super(transport);
  }

  public Page list() {
    return listAt("/collections", null, "collections");
  }

  public Page list(Map<String, ?> query) {
    return listAt("/collections", query, "collections");
  }

  public CompletableFuture<Page> listAsync() {
    return listAtAsync("/collections", null, "collections");
  }

  public CompletableFuture<Page> listAsync(Map<String, ?> query) {
    return listAtAsync("/collections", query, "collections");
  }

  public JsonNode find(Object id) {
    return httpGet(path("collections", requireId(id)), "collection");
  }

  public CompletableFuture<JsonNode> findAsync(Object id) {
    return asyncCall(() -> httpGetAsync(path("collections", requireId(id)), "collection"));
  }

  public JsonNode create(Map<String, ?> attrs) {
    return httpPost("/collections", attributes(attrs), "collection");
  }

  public CompletableFuture<JsonNode> createAsync(Map<String, ?> attrs) {
    return asyncCall(() -> httpPostAsync("/collections", attributes(attrs), "collection"));
  }

  public JsonNode update(Object id, Map<String, ?> attrs) {
    Object checked = requireId(id);
    return httpPatch(path("collections", checked), attributes(attrs), "collection");
  }

  public CompletableFuture<JsonNode> updateAsync(Object id, Map<String, ?> attrs) {
    return asyncCall(() -> {
      Object checked = requireId(id);
      return httpPatchAsync(path("collections", checked), attributes(attrs), "collection");
    });
  }

  public JsonNode delete(Object id) {
    Object checked = requireId(id);
    return httpDelete(path("collections", checked), null, null, null, "message");
  }

  public CompletableFuture<JsonNode> deleteAsync(Object id) {
    return asyncCall(() -> {
      Object checked = requireId(id);
      return httpDeleteAsync(path("collections", checked), null, null, null, "message");
    });
  }

  public Page contents(Object collectionId) {
    return listAt(contentsPath(collectionId), null, "items");
  }

  public Page contents(Object collectionId, Map<String, ?> query) {
    return listAt(contentsPath(collectionId), query, "items");
  }

  public CompletableFuture<Page> contentsAsync(Object collectionId) {
    return asyncCall(() -> listAtAsync(contentsPath(collectionId), null, "items"));
  }

  public CompletableFuture<Page> contentsAsync(
      Object collectionId, Map<String, ?> query) {
    return asyncCall(() -> listAtAsync(contentsPath(collectionId), query, "items"));
  }

  public JsonNode updateContents(Object collectionId, Map<String, ?> attrs) {
    Object checked = requireId(collectionId, "collection_id");
    return httpPatch(
        path("collections", checked, "contents"), attributes(attrs), null, "success");
  }

  public CompletableFuture<JsonNode> updateContentsAsync(
      Object collectionId, Map<String, ?> attrs) {
    return asyncCall(() -> {
      Object checked = requireId(collectionId, "collection_id");
      return httpPatchAsync(
          path("collections", checked, "contents"), attributes(attrs), null, "success");
    });
  }

  private static String contentsPath(Object collectionId) {
    return path("collections", requireId(collectionId, "collection_id"), "contents");
  }
}
