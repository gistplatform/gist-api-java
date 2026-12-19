package com.getgist.api;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/** Forms resource operations for the Gist API. */
public final class Forms extends Resource {
  Forms(Transport transport) {
    super(transport);
  }

  public Page list() {
    return list(null);
  }

  public Page list(Map<String, ?> query) {
    return listAt("/forms", query, "forms");
  }

  public CompletableFuture<Page> listAsync() {
    return listAsync(null);
  }

  public CompletableFuture<Page> listAsync(Map<String, ?> query) {
    return asyncCall(() -> listAtAsync("/forms", query, "forms"));
  }

  public JsonNode find(Object id) {
    return httpGet("/forms", findQuery(id), "form");
  }

  public CompletableFuture<JsonNode> findAsync(Object id) {
    return asyncCall(() -> httpGetAsync("/forms", findQuery(id), "form"));
  }

  public Page submissions(Object id) {
    return submissions(id, null);
  }

  public Page submissions(Object id, Map<String, ?> query) {
    Object formId = requireId(id);
    return listAt(path("forms", formId, "submissions"), query, "form_subscriptions");
  }

  public CompletableFuture<Page> submissionsAsync(Object id) {
    return submissionsAsync(id, null);
  }

  public CompletableFuture<Page> submissionsAsync(Object id, Map<String, ?> query) {
    return asyncCall(() -> listAtAsync(
        path("forms", requireId(id), "submissions"), query, "form_subscriptions"));
  }

  public JsonNode subscribe(Object id, Map<String, ?> attrs) {
    Object formId = requireId(id);
    return httpPost(path("forms", formId, "subscribe"), attributes(attrs), null);
  }

  public CompletableFuture<JsonNode> subscribeAsync(Object id, Map<String, ?> attrs) {
    return asyncCall(() -> {
      Object formId = requireId(id);
      return httpPostAsync(path("forms", formId, "subscribe"), attributes(attrs), null);
    });
  }

  private static Map<String, Object> findQuery(Object id) {
    Object formId = requireId(id);
    Map<String, Object> query = new LinkedHashMap<>();
    query.put("form_id", formId);
    return query;
  }
}
