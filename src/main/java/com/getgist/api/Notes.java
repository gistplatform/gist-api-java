package com.getgist.api;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/** Shared notes resource bound to the contacts or companies parent path. */
public final class Notes extends Resource {
  private final String parent;

  Notes(Transport transport, String parent) {
    super(transport);
    if (!"contacts".equals(parent) && !"companies".equals(parent)) {
      throw new IllegalArgumentException("parent must be contacts or companies");
    }
    this.parent = parent;
  }

  String parent() {
    return parent;
  }

  String parentName() {
    return "contacts".equals(parent) ? "contact_id" : "company_id";
  }

  public Page list(Object parentId) {
    return list(parentId, null);
  }

  public Page list(Object parentId, Map<String, ?> query) {
    return listAt(collectionPath(parentId), query, "notes");
  }

  public CompletableFuture<Page> listAsync(Object parentId) {
    return listAsync(parentId, null);
  }

  public CompletableFuture<Page> listAsync(Object parentId, Map<String, ?> query) {
    return asyncCall(() -> listAtAsync(collectionPath(parentId), query, "notes"));
  }

  public JsonNode find(Object parentId, Object id) {
    return httpGet(notePath(parentId, id), "note");
  }

  public CompletableFuture<JsonNode> findAsync(Object parentId, Object id) {
    return asyncCall(() -> httpGetAsync(notePath(parentId, id), "note"));
  }

  public JsonNode create(Object parentId, Map<String, ?> attrs) {
    return httpPost(collectionPath(parentId), attributes(attrs), "note");
  }

  public CompletableFuture<JsonNode> createAsync(Object parentId, Map<String, ?> attrs) {
    return asyncCall(() -> httpPostAsync(
        collectionPath(parentId), attributes(attrs), "note"));
  }

  public JsonNode update(Object parentId, Object id, Map<String, ?> attrs) {
    return httpPatch(notePath(parentId, id), attributes(attrs), "note");
  }

  public CompletableFuture<JsonNode> updateAsync(
      Object parentId, Object id, Map<String, ?> attrs) {
    return asyncCall(() -> httpPatchAsync(
        notePath(parentId, id), attributes(attrs), "note"));
  }

  public JsonNode delete(Object parentId, Object id) {
    return httpDelete(notePath(parentId, id), "note");
  }

  public CompletableFuture<JsonNode> deleteAsync(Object parentId, Object id) {
    return asyncCall(() -> httpDeleteAsync(notePath(parentId, id), "note"));
  }

  private String collectionPath(Object parentId) {
    return path(parent(), requireId(parentId, parentName()), "notes");
  }

  private String notePath(Object parentId, Object id) {
    return path(parent(), requireId(parentId, parentName()), "notes", requireId(id));
  }
}
