package com.getgist.api;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/** Ecommerce stores resource bound to the /ecommerce/stores paths. */
public final class EcommerceStores extends Resource {
  EcommerceStores(Transport transport) {
    super(transport);
  }

  public Page list() {
    return listAt("/ecommerce/stores", null, "ecommerce_stores");
  }

  public CompletableFuture<Page> listAsync() {
    return listAtAsync("/ecommerce/stores", null, "ecommerce_stores");
  }

  public JsonNode find(Object storeId) {
    return httpGet(storePath(storeId), "ecommerce_store");
  }

  public CompletableFuture<JsonNode> findAsync(Object storeId) {
    return asyncCall(() -> httpGetAsync(storePath(storeId), "ecommerce_store"));
  }

  public JsonNode create(Map<String, ?> attrs) {
    return httpPost("/ecommerce/stores", attributes(attrs), "ecommerce_store");
  }

  public CompletableFuture<JsonNode> createAsync(Map<String, ?> attrs) {
    return asyncCall(
        () -> httpPostAsync("/ecommerce/stores", attributes(attrs), "ecommerce_store"));
  }

  public JsonNode update(Object storeId, Map<String, ?> attrs) {
    return httpPatch(storePath(storeId), attributes(attrs), "ecommerce_store");
  }

  public CompletableFuture<JsonNode> updateAsync(Object storeId, Map<String, ?> attrs) {
    return asyncCall(
        () -> httpPatchAsync(storePath(storeId), attributes(attrs), "ecommerce_store"));
  }

  private static String storePath(Object storeId) {
    return path("ecommerce", "stores", requireId(storeId, "store_id"));
  }
}
