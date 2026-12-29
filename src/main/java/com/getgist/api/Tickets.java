package com.getgist.api;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/** Tickets resource: paginated ticket list, ticket search, lookup, creation and updates. */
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

  public Page search() {
    return search((Object) null, null);
  }

  public CompletableFuture<Page> searchAsync() {
    return searchAsync((Object) null, null);
  }

  public Page search(Object filterQuery) {
    return search(filterQuery, null);
  }

  public CompletableFuture<Page> searchAsync(Object filterQuery) {
    return searchAsync(filterQuery, null);
  }

  public Page search(Map<String, ?> params) {
    return search((Object) null, params);
  }

  public CompletableFuture<Page> searchAsync(Map<String, ?> params) {
    return searchAsync((Object) null, params);
  }

  public Page search(Object filterQuery, Map<String, ?> params) {
    return postListAt("/tickets/search", params, searchBody(filterQuery), "tickets");
  }

  public CompletableFuture<Page> searchAsync(Object filterQuery, Map<String, ?> params) {
    return postListAtAsync(
        "/tickets/search", params, searchBody(filterQuery), "tickets");
  }

  public JsonNode find(Object id) {
    return httpGet(path("tickets", requireId(id)), "ticket");
  }

  public CompletableFuture<JsonNode> findAsync(Object id) {
    return asyncCall(() -> httpGetAsync(path("tickets", requireId(id)), "ticket"));
  }

  public JsonNode create(Map<String, ?> attrs) {
    return httpPost("/tickets", attributes(attrs), "ticket");
  }

  public CompletableFuture<JsonNode> createAsync(Map<String, ?> attrs) {
    return asyncCall(() -> httpPostAsync("/tickets", attributes(attrs), "ticket"));
  }

  public JsonNode update(Object id, Map<String, ?> attrs) {
    return httpPatch(path("tickets", requireId(id)), attributes(attrs), "ticket");
  }

  public CompletableFuture<JsonNode> updateAsync(Object id, Map<String, ?> attrs) {
    return asyncCall(() -> httpPatchAsync(
        path("tickets", requireId(id)), attributes(attrs), "ticket"));
  }

  private static Map<String, Object> searchBody(Object filterQuery) {
    Object filter = filterQuery == null
        || (filterQuery instanceof JsonNode && ((JsonNode) filterQuery).isNull())
        ? Collections.emptyList()
        : filterQuery;
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("filter_query", filter);
    return body;
  }
}
