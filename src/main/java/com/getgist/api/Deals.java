package com.getgist.api;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/** Deals resource: filtered list, lookup, CRUD and async parity. */
public final class Deals extends Resource {
  Deals(Transport transport) {
    super(transport);
  }

  public Page list() {
    return list(null);
  }

  public Page list(Map<String, ?> query) {
    rejectLookupParams(query, "deals.find_by", "external_id");
    return listAt("/deals", query, "deals");
  }

  public CompletableFuture<Page> listAsync() {
    return listAsync(null);
  }

  public CompletableFuture<Page> listAsync(Map<String, ?> query) {
    return asyncCall(() -> {
      rejectLookupParams(query, "deals.find_by", "external_id");
      return listAtAsync("/deals", query, "deals");
    });
  }

  public JsonNode find(Object id) {
    return httpGet(path("deals", requireId(id)), "deal");
  }

  public CompletableFuture<JsonNode> findAsync(Object id) {
    return asyncCall(() -> httpGetAsync(path("deals", requireId(id)), "deal"));
  }

  public JsonNode findBy(Map<String, ?> lookup) {
    return httpGet("/deals", findByQuery(lookup), "deal");
  }

  public CompletableFuture<JsonNode> findByAsync(Map<String, ?> lookup) {
    return asyncCall(() -> httpGetAsync("/deals", findByQuery(lookup), "deal"));
  }

  public JsonNode create(Map<String, ?> attrs) {
    return httpPost("/deals", attributes(attrs), "deal");
  }

  public CompletableFuture<JsonNode> createAsync(Map<String, ?> attrs) {
    return asyncCall(() -> httpPostAsync("/deals", attributes(attrs), "deal"));
  }

  public JsonNode update(Object id, Map<String, ?> attrs) {
    return httpPatch(path("deals", requireId(id)), attributes(attrs), "deal");
  }

  public CompletableFuture<JsonNode> updateAsync(Object id, Map<String, ?> attrs) {
    return asyncCall(() -> httpPatchAsync(
        path("deals", requireId(id)), attributes(attrs), "deal"));
  }

  public JsonNode delete(Object id) {
    return httpDelete(path("deals", requireId(id)), "deal");
  }

  public CompletableFuture<JsonNode> deleteAsync(Object id) {
    return asyncCall(() -> httpDeleteAsync(path("deals", requireId(id)), "deal"));
  }

  private static Map<String, Object> findByQuery(Map<String, ?> lookup) {
    Object externalId = lookup == null ? null : lookup.get("external_id");
    requireLookup("external_id", externalId, true);
    Map<String, Object> query = new LinkedHashMap<>();
    query.put("external_id", externalId);
    return query;
  }
}
