package com.getgist.api;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/** Conversations resource; search is the core public POST paging seam. */
public final class Conversations extends Resource {
  Conversations(Transport transport) {
    super(transport);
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
    return postListAt(
        "/conversations/search", params, searchBody(filterQuery), "conversations");
  }

  public CompletableFuture<Page> searchAsync(Object filterQuery, Map<String, ?> params) {
    return postListAtAsync(
        "/conversations/search", params, searchBody(filterQuery), "conversations");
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
