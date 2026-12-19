package com.getgist.api;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/** Ecommerce orders resource nested under /ecommerce/stores/:store_id/orders. */
public final class EcommerceOrders extends Resource {
  EcommerceOrders(Transport transport) {
    super(transport);
  }

  public JsonNode create(Object storeId, Map<String, ?> attrs) {
    return httpPost(storePath(storeId, "orders"), attributes(attrs), "ecommerce_order");
  }

  public CompletableFuture<JsonNode> createAsync(Object storeId, Map<String, ?> attrs) {
    return asyncCall(
        () -> httpPostAsync(storePath(storeId, "orders"), attributes(attrs), "ecommerce_order"));
  }

  public JsonNode update(Object storeId, Object id, Map<String, ?> attrs) {
    return httpPatch(recordPath(storeId, "orders", id), attributes(attrs), "ecommerce_order");
  }

  public CompletableFuture<JsonNode> updateAsync(Object storeId, Object id, Map<String, ?> attrs) {
    return asyncCall(
        () -> httpPatchAsync(
            recordPath(storeId, "orders", id), attributes(attrs), "ecommerce_order"));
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
