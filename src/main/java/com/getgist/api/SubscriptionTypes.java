package com.getgist.api;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/** SubscriptionTypes resource operations for the Gist API. */
public final class SubscriptionTypes extends Resource {
  SubscriptionTypes(Transport transport) {
    super(transport);
  }

  public Page list() {
    return listAt("/subscription_types", null, "subscription_types");
  }

  public CompletableFuture<Page> listAsync() {
    return asyncCall(() -> listAtAsync("/subscription_types", null, "subscription_types"));
  }

  public JsonNode find(Object id) {
    return httpGet(path("subscription_types", requireId(id)), "subscription_type");
  }

  public CompletableFuture<JsonNode> findAsync(Object id) {
    return asyncCall(() -> httpGetAsync(
        path("subscription_types", requireId(id)), "subscription_type"));
  }

  public JsonNode subscribe(Object id, Map<String, ?> attrs) {
    Object subscriptionTypeId = requireId(id);
    return httpPost(
        path("subscription_types", subscriptionTypeId),
        mergeForced(attrs, "subscribed_status", true),
        null);
  }

  public CompletableFuture<JsonNode> subscribeAsync(Object id, Map<String, ?> attrs) {
    return asyncCall(() -> {
      Object subscriptionTypeId = requireId(id);
      return httpPostAsync(
          path("subscription_types", subscriptionTypeId),
          mergeForced(attrs, "subscribed_status", true),
          null);
    });
  }

  public JsonNode unsubscribe(Object id, Map<String, ?> attrs) {
    Object subscriptionTypeId = requireId(id);
    return httpPost(
        path("subscription_types", subscriptionTypeId),
        mergeForced(attrs, "subscribed_status", false),
        null);
  }

  public CompletableFuture<JsonNode> unsubscribeAsync(Object id, Map<String, ?> attrs) {
    return asyncCall(() -> {
      Object subscriptionTypeId = requireId(id);
      return httpPostAsync(
          path("subscription_types", subscriptionTypeId),
          mergeForced(attrs, "subscribed_status", false),
          null);
    });
  }
}
