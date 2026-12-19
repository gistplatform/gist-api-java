package com.getgist.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

@ExtendWith(ExecutedCaseTracker.class)
class EcommerceCartsTest extends EcommerceBaseTest {
  private static Map<String, Object> lineItemAttributes() {
    List<Object> lineItems = new ArrayList<>();
    lineItems.add(TestSupport.map("sku", "SKU-1", "quantity", 1));
    Map<String, Object> attrs = new LinkedHashMap<>();
    attrs.put("line_items", lineItems);
    return attrs;
  }

  @Test
  @Tag("RES-197")
  void createPostsAttributesAndUnwrapsEnvelope() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      try (ScriptedHttpFixture fixture = new ScriptedHttpFixture(
          ScriptedHttpFixture.respond(201,
              "{\"ecommerce_cart\":{\"customer_id\":2,"
                  + "\"line_items\":[{\"sku\":\"SKU-1\",\"quantity\":1}]}}"))) {
        Map<String, Object> attrs = lineItemAttributes();
        JsonNode cart;
        try (GistClient client = client(fixture.baseUrl())) {
          EcommerceCarts carts = client.ecommerce().carts();
          cart = call(async, () -> carts.create(1, 2, attrs),
              () -> carts.createAsync(1, 2, attrs));
        }
        assertJsonEquals(
            "{\"customer_id\":2,\"line_items\":[{\"sku\":\"SKU-1\",\"quantity\":1}]}", cart);
        assertRequest(fixture, "POST /ecommerce/stores/1/customers/2/cart HTTP/1.1",
            "{\"line_items\":[{\"sku\":\"SKU-1\",\"quantity\":1}]}", true);
      }
    }
  }

  @Test
  @Tag("RES-198")
  void createRejectsNullAndDotStoreIdOrCustomerIdBeforeIo() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      try (ScriptedHttpFixture fixture = new ScriptedHttpFixture(
          ScriptedHttpFixture.respond(201, "{\"ecommerce_cart\":{\"customer_id\":2}}"))) {
        Map<String, Object> attrs = TestSupport.map("line_items", new ArrayList<>());
        try (GistClient client = client(fixture.baseUrl())) {
          EcommerceCarts carts = client.ecommerce().carts();
          assertLocalFailure(async, "store_id is required",
              () -> carts.create(null, 2, attrs),
              () -> carts.createAsync(null, 2, attrs));
          assertLocalFailure(async, "store_id is invalid",
              () -> carts.create(".", 2, attrs),
              () -> carts.createAsync(".", 2, attrs));
          assertLocalFailure(async, "customer_id is required",
              () -> carts.create(1, null, attrs),
              () -> carts.createAsync(1, null, attrs));
          assertLocalFailure(async, "customer_id is invalid",
              () -> carts.create(1, ".", attrs),
              () -> carts.createAsync(1, ".", attrs));
          assertNoRequests(fixture);
        }
      }
    }
  }

  @Test
  @Tag("RES-199")
  void createPercentEncodesSlashesInStoreIdAndCustomerId() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      try (ScriptedHttpFixture fixture = new ScriptedHttpFixture(
          ScriptedHttpFixture.respond(201,
              "{\"ecommerce_cart\":{\"customer_id\":\"c/2\"}}"))) {
        Map<String, Object> attrs = TestSupport.map("line_items", new ArrayList<>());
        JsonNode cart;
        try (GistClient client = client(fixture.baseUrl())) {
          EcommerceCarts carts = client.ecommerce().carts();
          cart = call(async, () -> carts.create("s/1", "c/2", attrs),
              () -> carts.createAsync("s/1", "c/2", attrs));
        }
        assertJsonEquals("{\"customer_id\":\"c/2\"}", cart);
        assertRequest(fixture,
            "POST /ecommerce/stores/s%2F1/customers/c%2F2/cart HTTP/1.1",
            "{\"line_items\":[]}", true);
      }
    }
  }

  @Test
  @Tag("RES-200")
  void deleteDeletesCustomerCartWithBodylessRequest() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      try (ScriptedHttpFixture fixture = new ScriptedHttpFixture(
          ScriptedHttpFixture.respond(200,
              "{\"ecommerce_cart\":{\"customer_id\":2,\"deleted\":true}}"))) {
        JsonNode cart;
        try (GistClient client = client(fixture.baseUrl())) {
          EcommerceCarts carts = client.ecommerce().carts();
          cart = call(async, () -> carts.delete(1, 2), () -> carts.deleteAsync(1, 2));
        }
        assertJsonEquals("{\"customer_id\":2,\"deleted\":true}", cart);
        assertRequest(fixture,
            "DELETE /ecommerce/stores/1/customers/2/cart HTTP/1.1", "", false);
      }
    }
  }

  @Test
  @Tag("RES-201")
  void deleteRejectsNullAndDotStoreIdOrCustomerIdBeforeIo() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      try (ScriptedHttpFixture fixture = new ScriptedHttpFixture(
          ScriptedHttpFixture.respond(200, "{\"ecommerce_cart\":{\"customer_id\":2}}"))) {
        try (GistClient client = client(fixture.baseUrl())) {
          EcommerceCarts carts = client.ecommerce().carts();
          assertLocalFailure(async, "store_id is required",
              () -> carts.delete(null, 2), () -> carts.deleteAsync(null, 2));
          assertLocalFailure(async, "store_id is invalid",
              () -> carts.delete(".", 2), () -> carts.deleteAsync(".", 2));
          assertLocalFailure(async, "customer_id is required",
              () -> carts.delete(1, null), () -> carts.deleteAsync(1, null));
          assertLocalFailure(async, "customer_id is invalid",
              () -> carts.delete(1, "."), () -> carts.deleteAsync(1, "."));
          assertNoRequests(fixture);
        }
      }
    }
  }

  @Test
  @Tag("RES-202")
  void deleteRaisesOnHttp200ErrorsBody() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      try (ScriptedHttpFixture fixture = new ScriptedHttpFixture(
          ScriptedHttpFixture.respond(200, "{\"errors\":[\"x\"]}"))) {
        try (GistClient client = client(fixture.baseUrl())) {
          EcommerceCarts carts = client.ecommerce().carts();
          assertUnprocessable(async, () -> carts.delete(1, 2), () -> carts.deleteAsync(1, 2));
        }
        assertRequest(fixture, "DELETE /ecommerce/stores/1/customers/2/cart HTTP/1.1",
            "", false);
      }
    }
  }

  @Test
  void createPreservesNestedLineItemsAndLiteralFieldsWithoutMutatingInput() throws Exception {
    String expectedBody = "{\"line_items\":[{\"sku\":\"SKU-1\",\"quantity\":2}],"
        + "\"order_total\":50.0,\"currency_code\":\"USD\",\"unknown_field\":{\"a\":1},"
        + "\"explicit_null\":null}";
    for (boolean async : new boolean[] {false, true}) {
      Map<String, Object> lineItem = new LinkedHashMap<>();
      lineItem.put("sku", "SKU-1");
      lineItem.put("quantity", 2);
      List<Object> lineItems = new ArrayList<>();
      lineItems.add(lineItem);
      Map<String, Object> unknown = new LinkedHashMap<>();
      unknown.put("a", 1);
      Map<String, Object> attrs = new LinkedHashMap<>();
      attrs.put("line_items", lineItems);
      attrs.put("order_total", 50.0);
      attrs.put("currency_code", "USD");
      attrs.put("unknown_field", unknown);
      attrs.put("explicit_null", null);
      JsonNode before = snapshot(attrs);
      try (ScriptedHttpFixture fixture = new ScriptedHttpFixture(
          ScriptedHttpFixture.respond(201, "{\"ecommerce_cart\":{\"customer_id\":2}}"))) {
        JsonNode result;
        try (GistClient client = client(fixture.baseUrl())) {
          EcommerceCarts carts = client.ecommerce().carts();
          result = call(async, () -> carts.create(1, 2, attrs),
              () -> carts.createAsync(1, 2, attrs));
        }
        assertJsonEquals("{\"customer_id\":2}", result);
        assertRequest(fixture, "POST /ecommerce/stores/1/customers/2/cart HTTP/1.1",
            expectedBody, true);
        assertEquals(before, snapshot(attrs));
      }
    }
  }

  @Test
  void deleteEncodesNestedIds() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      try (ScriptedHttpFixture fixture = new ScriptedHttpFixture(
          ScriptedHttpFixture.respond(200,
              "{\"ecommerce_cart\":{\"customer_id\":\"c/2\",\"deleted\":true}}"))) {
        JsonNode result;
        try (GistClient client = client(fixture.baseUrl())) {
          EcommerceCarts carts = client.ecommerce().carts();
          result = call(async, () -> carts.delete("s/1", "c/2"),
              () -> carts.deleteAsync("s/1", "c/2"));
        }
        assertJsonEquals("{\"customer_id\":\"c/2\",\"deleted\":true}", result);
        assertTrue(fixture.requests().get(0).startsWith(
            "DELETE /ecommerce/stores/s%2F1/customers/c%2F2/cart HTTP/1.1"));
      }
    }
  }
}
