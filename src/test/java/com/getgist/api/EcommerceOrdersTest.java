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
class EcommerceOrdersTest extends EcommerceBaseTest {
  @Test
  @Tag("RES-167")
  void createPostsAttributesAndUnwrapsEnvelope() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      try (ScriptedHttpFixture fixture = new ScriptedHttpFixture(
          ScriptedHttpFixture.respond(201,
              "{\"ecommerce_order\":{\"id\":10,\"number\":\"1001\"}}"))) {
        Map<String, Object> attrs = TestSupport.map("number", "1001");
        JsonNode order;
        try (GistClient client = client(fixture.baseUrl())) {
          EcommerceOrders orders = client.ecommerce().orders();
          order = call(async, () -> orders.create(1, attrs), () -> orders.createAsync(1, attrs));
        }
        assertJsonEquals("{\"id\":10,\"number\":\"1001\"}", order);
        assertRequest(fixture, "POST /ecommerce/stores/1/orders HTTP/1.1",
            "{\"number\":\"1001\"}", true);
      }
    }
  }

  @Test
  @Tag("RES-168")
  void createRejectsNullAndDotStoreIdBeforeIo() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      try (ScriptedHttpFixture fixture = new ScriptedHttpFixture(
          ScriptedHttpFixture.respond(201, "{\"ecommerce_order\":{\"id\":10}}"))) {
        Map<String, Object> attrs = TestSupport.map("number", "1001");
        try (GistClient client = client(fixture.baseUrl())) {
          EcommerceOrders orders = client.ecommerce().orders();
          assertLocalFailure(async, "store_id is required",
              () -> orders.create(null, attrs), () -> orders.createAsync(null, attrs));
          assertLocalFailure(async, "store_id is invalid",
              () -> orders.create(".", attrs), () -> orders.createAsync(".", attrs));
          assertNoRequests(fixture);
        }
      }
    }
  }

  @Test
  @Tag("RES-169")
  void createRaisesOnHttp200ErrorsBody() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      try (ScriptedHttpFixture fixture = new ScriptedHttpFixture(
          ScriptedHttpFixture.respond(200, "{\"errors\":[\"x\"]}"))) {
        Map<String, Object> attrs = TestSupport.map("number", "1001");
        try (GistClient client = client(fixture.baseUrl())) {
          EcommerceOrders orders = client.ecommerce().orders();
          assertUnprocessable(async,
              () -> orders.create(1, attrs), () -> orders.createAsync(1, attrs));
        }
        assertRequest(fixture, "POST /ecommerce/stores/1/orders HTTP/1.1",
            "{\"number\":\"1001\"}", true);
      }
    }
  }

  @Test
  @Tag("RES-170")
  void updatePatchesAttributesAndUnwrapsEnvelope() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      try (ScriptedHttpFixture fixture = new ScriptedHttpFixture(
          ScriptedHttpFixture.respond(200,
              "{\"ecommerce_order\":{\"id\":10,\"status\":\"shipped\"}}"))) {
        Map<String, Object> attrs = TestSupport.map("status", "shipped");
        JsonNode order;
        try (GistClient client = client(fixture.baseUrl())) {
          EcommerceOrders orders = client.ecommerce().orders();
          order = call(async, () -> orders.update(1, 10, attrs),
              () -> orders.updateAsync(1, 10, attrs));
        }
        assertJsonEquals("{\"id\":10,\"status\":\"shipped\"}", order);
        assertRequest(fixture, "PATCH /ecommerce/stores/1/orders/10 HTTP/1.1",
            "{\"status\":\"shipped\"}", true);
      }
    }
  }

  @Test
  @Tag("RES-171")
  void updateRejectsNullAndDotStoreIdOrIdBeforeIo() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      try (ScriptedHttpFixture fixture = new ScriptedHttpFixture(
          ScriptedHttpFixture.respond(200, "{\"ecommerce_order\":{\"id\":10}}"))) {
        Map<String, Object> attrs = TestSupport.map("status", "shipped");
        try (GistClient client = client(fixture.baseUrl())) {
          EcommerceOrders orders = client.ecommerce().orders();
          assertLocalFailure(async, "store_id is required",
              () -> orders.update(null, 10, attrs),
              () -> orders.updateAsync(null, 10, attrs));
          assertLocalFailure(async, "store_id is invalid",
              () -> orders.update(".", 10, attrs),
              () -> orders.updateAsync(".", 10, attrs));
          assertLocalFailure(async, "id is required",
              () -> orders.update(1, null, attrs),
              () -> orders.updateAsync(1, null, attrs));
          assertLocalFailure(async, "id is invalid",
              () -> orders.update(1, ".", attrs),
              () -> orders.updateAsync(1, ".", attrs));
          assertNoRequests(fixture);
        }
      }
    }
  }

  @Test
  @Tag("RES-172")
  void updatePercentEncodesSlashesInStoreIdAndId() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      try (ScriptedHttpFixture fixture = new ScriptedHttpFixture(
          ScriptedHttpFixture.respond(200,
              "{\"ecommerce_order\":{\"id\":\"o/2\",\"status\":\"shipped\"}}"))) {
        Map<String, Object> attrs = TestSupport.map("status", "shipped");
        JsonNode order;
        try (GistClient client = client(fixture.baseUrl())) {
          EcommerceOrders orders = client.ecommerce().orders();
          order = call(async, () -> orders.update("s/1", "o/2", attrs),
              () -> orders.updateAsync("s/1", "o/2", attrs));
        }
        assertJsonEquals("{\"id\":\"o/2\",\"status\":\"shipped\"}", order);
        assertRequest(fixture, "PATCH /ecommerce/stores/s%2F1/orders/o%2F2 HTTP/1.1",
            "{\"status\":\"shipped\"}", true);
      }
    }
  }

  @Test
  void createPreservesLineItemsAndLiteralFieldsWithoutMutatingInput() throws Exception {
    String expectedBody = "{\"order_id\":\"o-1\",\"customer_id\":\"c-1\",\"order_total\":42.5,"
        + "\"line_items\":[{\"sku\":\"SKU-1\",\"quantity\":1,\"price\":\"10.00\"}],"
        + "\"billing_address\":{\"city\":\"Paris\"},\"explicit_null\":null}";
    for (boolean async : new boolean[] {false, true}) {
      Map<String, Object> lineItem = new LinkedHashMap<>();
      lineItem.put("sku", "SKU-1");
      lineItem.put("quantity", 1);
      lineItem.put("price", "10.00");
      List<Object> lineItems = new ArrayList<>();
      lineItems.add(lineItem);
      Map<String, Object> billing = new LinkedHashMap<>();
      billing.put("city", "Paris");
      Map<String, Object> attrs = new LinkedHashMap<>();
      attrs.put("order_id", "o-1");
      attrs.put("customer_id", "c-1");
      attrs.put("order_total", 42.5);
      attrs.put("line_items", lineItems);
      attrs.put("billing_address", billing);
      attrs.put("explicit_null", null);
      JsonNode before = snapshot(attrs);
      try (ScriptedHttpFixture fixture = new ScriptedHttpFixture(
          ScriptedHttpFixture.respond(201, "{\"ecommerce_order\":{\"id\":10}}"))) {
        JsonNode result;
        try (GistClient client = client(fixture.baseUrl())) {
          EcommerceOrders orders = client.ecommerce().orders();
          result = call(async, () -> orders.create(1, attrs),
              () -> orders.createAsync(1, attrs));
        }
        assertJsonEquals("{\"id\":10}", result);
        assertRequest(fixture, "POST /ecommerce/stores/1/orders HTTP/1.1", expectedBody, true);
        assertEquals(before, snapshot(attrs));
      }
    }
  }

  @Test
  void createEncodesStoreIdInPath() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      Map<String, Object> attrs = TestSupport.map("number", "1001");
      try (ScriptedHttpFixture fixture = new ScriptedHttpFixture(
          ScriptedHttpFixture.respond(201, "{\"ecommerce_order\":{\"id\":10}}"))) {
        JsonNode order;
        try (GistClient client = client(fixture.baseUrl())) {
          EcommerceOrders orders = client.ecommerce().orders();
          order = call(async, () -> orders.create("s/1", attrs),
              () -> orders.createAsync("s/1", attrs));
        }
        assertJsonEquals("{\"id\":10}", order);
        String raw = fixture.requests().get(0);
        assertTrue(raw.startsWith("POST /ecommerce/stores/s%2F1/orders HTTP/1.1"));
      }
    }
  }
}
