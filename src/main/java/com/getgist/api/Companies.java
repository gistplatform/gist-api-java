package com.getgist.api;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/** Companies resource: list, lookup, CRUD and company contacts. */
public final class Companies extends Resource {
  private static final String LOOKUP_HINT = "companies.find_by";

  Companies(Transport transport) {
    super(transport);
  }

  public Page list() {
    return list(null);
  }

  public Page list(Map<String, ?> query) {
    rejectLookupParams(query, LOOKUP_HINT, "external_id", "domain");
    return listAt("/companies", query, "companies");
  }

  public CompletableFuture<Page> listAsync() {
    return listAsync(null);
  }

  public CompletableFuture<Page> listAsync(Map<String, ?> query) {
    return asyncCall(() -> {
      rejectLookupParams(query, LOOKUP_HINT, "external_id", "domain");
      return listAtAsync("/companies", query, "companies");
    });
  }

  public JsonNode find(Object id) {
    return httpGet(path("companies", requireId(id)), "company");
  }

  public CompletableFuture<JsonNode> findAsync(Object id) {
    return asyncCall(() -> httpGetAsync(path("companies", requireId(id)), "company"));
  }

  public JsonNode findBy(Map<String, ?> lookup) {
    return httpGet("/companies", requireExactlyOne(lookup, "external_id", "domain"), "company");
  }

  public CompletableFuture<JsonNode> findByAsync(Map<String, ?> lookup) {
    return asyncCall(() -> httpGetAsync(
        "/companies", requireExactlyOne(lookup, "external_id", "domain"), "company"));
  }

  public JsonNode create(Map<String, ?> attrs) {
    return httpPost("/companies", attributes(attrs), "company");
  }

  public CompletableFuture<JsonNode> createAsync(Map<String, ?> attrs) {
    return asyncCall(() -> httpPostAsync("/companies", attributes(attrs), "company"));
  }

  public JsonNode update(Object id, Map<String, ?> attrs) {
    return httpPatch(path("companies", requireId(id)), attributes(attrs), "company");
  }

  public CompletableFuture<JsonNode> updateAsync(Object id, Map<String, ?> attrs) {
    return asyncCall(() -> httpPatchAsync(
        path("companies", requireId(id)), attributes(attrs), "company"));
  }

  public JsonNode delete(Object id) {
    return httpDelete(path("companies", requireId(id)), "company");
  }

  public CompletableFuture<JsonNode> deleteAsync(Object id) {
    return asyncCall(() -> httpDeleteAsync(path("companies", requireId(id)), "company"));
  }

  public Page contacts(Object id) {
    return contacts(id, null);
  }

  public Page contacts(Object id, Map<String, ?> query) {
    return listAt(path("companies", requireId(id), "contacts"), query, "contacts");
  }

  public CompletableFuture<Page> contactsAsync(Object id) {
    return contactsAsync(id, null);
  }

  public CompletableFuture<Page> contactsAsync(Object id, Map<String, ?> query) {
    return asyncCall(() -> listAtAsync(
        path("companies", requireId(id), "contacts"), query, "contacts"));
  }
}
