package com.getgist.api;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/** Ecommerce product variants resource nested under stores/:store_id/products/:product_id. */
public final class EcommerceVariants extends Resource {
  EcommerceVariants(Transport transport) {
    super(transport);
  }

  public JsonNode find(Object storeId, Object productId, Object id) {
    return httpGet(
        variantPath(storeId, productId, id), "ecommerce_product_variant");
  }

  public CompletableFuture<JsonNode> findAsync(Object storeId, Object productId, Object id) {
    return asyncCall(
        () -> httpGetAsync(
            variantPath(storeId, productId, id), "ecommerce_product_variant"));
  }

  public JsonNode create(Object storeId, Object productId, Map<String, ?> attrs) {
    return httpPost(
        variantsPath(storeId, productId), attributes(attrs), "ecommerce_product_variant");
  }

  public CompletableFuture<JsonNode> createAsync(
      Object storeId, Object productId, Map<String, ?> attrs) {
    return asyncCall(
        () -> httpPostAsync(
            variantsPath(storeId, productId), attributes(attrs), "ecommerce_product_variant"));
  }

  public JsonNode update(Object storeId, Object productId, Object id, Map<String, ?> attrs) {
    return httpPatch(
        variantPath(storeId, productId, id), attributes(attrs), "ecommerce_product_variant");
  }

  public CompletableFuture<JsonNode> updateAsync(
      Object storeId, Object productId, Object id, Map<String, ?> attrs) {
    return asyncCall(
        () -> httpPatchAsync(
            variantPath(storeId, productId, id), attributes(attrs), "ecommerce_product_variant"));
  }

  private static String variantsPath(Object storeId, Object productId) {
    Object store = requireId(storeId, "store_id");
    Object product = requireId(productId, "product_id");
    return path("ecommerce", "stores", store, "products", product, "variants");
  }

  private static String variantPath(Object storeId, Object productId, Object id) {
    Object store = requireId(storeId, "store_id");
    Object product = requireId(productId, "product_id");
    Object variant = requireId(id);
    return path("ecommerce", "stores", store, "products", product, "variants", variant);
  }
}
