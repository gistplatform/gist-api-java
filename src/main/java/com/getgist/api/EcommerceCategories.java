package com.getgist.api;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/** Ecommerce categories resource nested under /ecommerce/stores/:store_id/categories. */
public final class EcommerceCategories extends Resource {
  EcommerceCategories(Transport transport) {
    super(transport);
  }

  public JsonNode find(Object storeId, Object id) {
    return httpGet(recordPath(storeId, "categories", id), "ecommerce_category");
  }

  public CompletableFuture<JsonNode> findAsync(Object storeId, Object id) {
    return asyncCall(
        () -> httpGetAsync(recordPath(storeId, "categories", id), "ecommerce_category"));
  }

  public JsonNode create(Object storeId, Map<String, ?> attrs) {
    return httpPost(storePath(storeId, "categories"), attributes(attrs), "ecommerce_category");
  }

  public CompletableFuture<JsonNode> createAsync(Object storeId, Map<String, ?> attrs) {
    return asyncCall(
        () -> httpPostAsync(
            storePath(storeId, "categories"), attributes(attrs), "ecommerce_category"));
  }

  public JsonNode update(Object storeId, Object id, Map<String, ?> attrs) {
    return httpPatch(
        recordPath(storeId, "categories", id), attributes(attrs), "ecommerce_category");
  }

  public CompletableFuture<JsonNode> updateAsync(
      Object storeId, Object id, Map<String, ?> attrs) {
    return asyncCall(
        () -> httpPatchAsync(
            recordPath(storeId, "categories", id), attributes(attrs), "ecommerce_category"));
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
