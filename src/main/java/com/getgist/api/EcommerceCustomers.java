package com.getgist.api;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/** Ecommerce customers resource nested under /ecommerce/stores/:store_id/customers. */
public final class EcommerceCustomers extends Resource {
  EcommerceCustomers(Transport transport) {
    super(transport);
  }

  public JsonNode find(Object storeId, Object id) {
    return httpGet(recordPath(storeId, "customers", id), "ecommerce_customer");
  }

  public CompletableFuture<JsonNode> findAsync(Object storeId, Object id) {
    return asyncCall(
        () -> httpGetAsync(recordPath(storeId, "customers", id), "ecommerce_customer"));
  }

  public JsonNode create(Object storeId, Map<String, ?> attrs) {
    return httpPost(storePath(storeId, "customers"), attributes(attrs), "ecommerce_customer");
  }

  public CompletableFuture<JsonNode> createAsync(Object storeId, Map<String, ?> attrs) {
    return asyncCall(
        () -> httpPostAsync(storePath(storeId, "customers"), attributes(attrs), "ecommerce_customer"));
  }

  public JsonNode update(Object storeId, Object id, Map<String, ?> attrs) {
    return httpPatch(
        recordPath(storeId, "customers", id), attributes(attrs), "ecommerce_customer");
  }

  public CompletableFuture<JsonNode> updateAsync(
      Object storeId, Object id, Map<String, ?> attrs) {
    return asyncCall(
        () -> httpPatchAsync(
            recordPath(storeId, "customers", id), attributes(attrs), "ecommerce_customer"));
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
