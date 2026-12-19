package com.getgist.api;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/** Campaigns resource operations for the Gist API. */
public final class Campaigns extends Resource {
  Campaigns(Transport transport) {
    super(transport);
  }

  public Page list() {
    return list(null);
  }

  public Page list(Map<String, ?> query) {
    return listAt("/campaigns", query, "campaigns");
  }

  public CompletableFuture<Page> listAsync() {
    return listAsync(null);
  }

  public CompletableFuture<Page> listAsync(Map<String, ?> query) {
    return asyncCall(() -> listAtAsync("/campaigns", query, "campaigns"));
  }

  public JsonNode find(Object id) {
    return httpGet(path("campaigns", requireId(id)), "campaign");
  }

  public CompletableFuture<JsonNode> findAsync(Object id) {
    return asyncCall(() -> httpGetAsync(path("campaigns", requireId(id)), "campaign"));
  }

  public JsonNode subscribe(Object id, Map<String, ?> attrs) {
    Object campaignId = requireId(id);
    return httpPost("/campaigns", mergeForced(attrs, "id", campaignId), null);
  }

  public CompletableFuture<JsonNode> subscribeAsync(Object id, Map<String, ?> attrs) {
    return asyncCall(() -> {
      Object campaignId = requireId(id);
      return httpPostAsync("/campaigns", mergeForced(attrs, "id", campaignId), null);
    });
  }

  public JsonNode unsubscribe(Object id, Map<String, ?> attrs) {
    Object campaignId = requireId(id);
    Map<String, Object> body = mergeForced(attrs, "id", campaignId);
    body.put("unsubscribed", true);
    return httpPost("/campaigns", body, null);
  }

  public CompletableFuture<JsonNode> unsubscribeAsync(Object id, Map<String, ?> attrs) {
    return asyncCall(() -> {
      Object campaignId = requireId(id);
      Map<String, Object> body = mergeForced(attrs, "id", campaignId);
      body.put("unsubscribed", true);
      return httpPostAsync("/campaigns", body, null);
    });
  }
}
