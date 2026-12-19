package com.getgist.api;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/** Ecommerce carts resource bound to stores/:store_id/customers/:customer_id/cart. */
public final class EcommerceCarts extends Resource {
  EcommerceCarts(Transport transport) {
    super(transport);
  }

  public JsonNode create(Object storeId, Object customerId, Map<String, ?> attrs) {
    return httpPost(cartPath(storeId, customerId), attributes(attrs), "ecommerce_cart");
  }

  public CompletableFuture<JsonNode> createAsync(
      Object storeId, Object customerId, Map<String, ?> attrs) {
    return asyncCall(
        () -> httpPostAsync(
            cartPath(storeId, customerId), attributes(attrs), "ecommerce_cart"));
  }

  public JsonNode delete(Object storeId, Object customerId) {
    return httpDelete(cartPath(storeId, customerId), "ecommerce_cart");
  }

  public CompletableFuture<JsonNode> deleteAsync(Object storeId, Object customerId) {
    return asyncCall(() -> httpDeleteAsync(cartPath(storeId, customerId), "ecommerce_cart"));
  }

  private static String cartPath(Object storeId, Object customerId) {
    Object store = requireId(storeId, "store_id");
    Object customer = requireId(customerId, "customer_id");
    return path("ecommerce", "stores", store, "customers", customer, "cart");
  }
}
