package com.getgist.api;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/** Ecommerce products resource nested under /ecommerce/stores/:store_id/products. */
public final class EcommerceProducts extends Resource {
  EcommerceProducts(Transport transport) {
    super(transport);
  }

  public JsonNode find(Object storeId, Object id) {
    return httpGet(recordPath(storeId, "products", id), "ecommerce_product");
  }

  public CompletableFuture<JsonNode> findAsync(Object storeId, Object id) {
    return asyncCall(
        () -> httpGetAsync(recordPath(storeId, "products", id), "ecommerce_product"));
  }

  public JsonNode create(Object storeId, Map<String, ?> attrs) {
    return httpPost(storePath(storeId, "products"), attributes(attrs), "ecommerce_product");
  }

  public CompletableFuture<JsonNode> createAsync(Object storeId, Map<String, ?> attrs) {
    return asyncCall(
        () -> httpPostAsync(storePath(storeId, "products"), attributes(attrs), "ecommerce_product"));
  }

  public JsonNode update(Object storeId, Object id, Map<String, ?> attrs) {
    return httpPatch(
        recordPath(storeId, "products", id), attributes(attrs), "ecommerce_product");
  }

  public CompletableFuture<JsonNode> updateAsync(
      Object storeId, Object id, Map<String, ?> attrs) {
    return asyncCall(
        () -> httpPatchAsync(
            recordPath(storeId, "products", id), attributes(attrs), "ecommerce_product"));
  }

  private static String storePath(Object storeId, String collection) {
    return path("ecommerce", "stores", requireId(storeId, "store_id"), collection);
  }

  private static String recordPath(Object storeId, String collection, Object id) {
    Object store = requireId(storeId, "store_id");
    Object record = requireId(id);
    return path("ecommerce", "stores", store, collection, record);
  }
}
