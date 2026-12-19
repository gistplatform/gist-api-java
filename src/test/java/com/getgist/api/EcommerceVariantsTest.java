package com.getgist.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

@ExtendWith(ExecutedCaseTracker.class)
class EcommerceVariantsTest extends EcommerceBaseTest {
  @Test
  @Tag("RES-181")
  void findFetchesVariantAndUnwrapsEnvelope() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      try (ScriptedHttpFixture fixture = new ScriptedHttpFixture(
          ScriptedHttpFixture.respond(200,
              "{\"ecommerce_product_variant\":{\"id\":3,\"sku\":\"SKU-1\"}}"))) {
        JsonNode variant;
        try (GistClient client = client(fixture.baseUrl())) {
          EcommerceVariants variants = client.ecommerce().variants();
          variant = call(async, () -> variants.find(1, 2, 3), () -> variants.findAsync(1, 2, 3));
        }
        assertJsonEquals("{\"id\":3,\"sku\":\"SKU-1\"}", variant);
        assertRequest(fixture,
            "GET /ecommerce/stores/1/products/2/variants/3 HTTP/1.1", "", false);
      }
    }
  }

  @Test
  @Tag("RES-182")
  void findRejectsNullAndDotStoreIdProductIdOrIdBeforeIo() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      try (ScriptedHttpFixture fixture = new ScriptedHttpFixture(
          ScriptedHttpFixture.respond(200, "{\"ecommerce_product_variant\":{\"id\":3}}"))) {
        try (GistClient client = client(fixture.baseUrl())) {
          EcommerceVariants variants = client.ecommerce().variants();
          assertLocalFailure(async, "store_id is required",
              () -> variants.find(null, 2, 3), () -> variants.findAsync(null, 2, 3));
          assertLocalFailure(async, "store_id is invalid",
              () -> variants.find(".", 2, 3), () -> variants.findAsync(".", 2, 3));
          assertLocalFailure(async, "product_id is required",
              () -> variants.find(1, null, 3), () -> variants.findAsync(1, null, 3));
          assertLocalFailure(async, "product_id is invalid",
              () -> variants.find(1, ".", 3), () -> variants.findAsync(1, ".", 3));
          assertLocalFailure(async, "id is required",
              () -> variants.find(1, 2, null), () -> variants.findAsync(1, 2, null));
          assertLocalFailure(async, "id is invalid",
              () -> variants.find(1, 2, "."), () -> variants.findAsync(1, 2, "."));
          assertNoRequests(fixture);
        }
      }
    }
  }

  @Test
  @Tag("RES-183")
  void findPercentEncodesSlashesInAllThreeIds() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      try (ScriptedHttpFixture fixture = new ScriptedHttpFixture(
          ScriptedHttpFixture.respond(200,
              "{\"ecommerce_product_variant\":{\"id\":\"v/3\"}}"))) {
        JsonNode variant;
        try (GistClient client = client(fixture.baseUrl())) {
          EcommerceVariants variants = client.ecommerce().variants();
          variant = call(async, () -> variants.find("s/1", "p/2", "v/3"),
              () -> variants.findAsync("s/1", "p/2", "v/3"));
        }
        assertJsonEquals("{\"id\":\"v/3\"}", variant);
        assertRequest(fixture,
            "GET /ecommerce/stores/s%2F1/products/p%2F2/variants/v%2F3 HTTP/1.1", "", false);
      }
    }
  }

  @Test
  @Tag("RES-184")
  void createPostsAttributesAndUnwrapsEnvelope() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      try (ScriptedHttpFixture fixture = new ScriptedHttpFixture(
          ScriptedHttpFixture.respond(201,
              "{\"ecommerce_product_variant\":{\"id\":3,\"sku\":\"SKU-1\"}}"))) {
        Map<String, Object> attrs = TestSupport.map("sku", "SKU-1");
        JsonNode variant;
        try (GistClient client = client(fixture.baseUrl())) {
          EcommerceVariants variants = client.ecommerce().variants();
          variant = call(async, () -> variants.create(1, 2, attrs),
              () -> variants.createAsync(1, 2, attrs));
        }
        assertJsonEquals("{\"id\":3,\"sku\":\"SKU-1\"}", variant);
        assertRequest(fixture, "POST /ecommerce/stores/1/products/2/variants HTTP/1.1",
            "{\"sku\":\"SKU-1\"}", true);
      }
    }
  }

  @Test
  @Tag("RES-185")
  void createRejectsNullAndDotStoreIdOrProductIdBeforeIo() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      try (ScriptedHttpFixture fixture = new ScriptedHttpFixture(
          ScriptedHttpFixture.respond(201, "{\"ecommerce_product_variant\":{\"id\":3}}"))) {
        Map<String, Object> attrs = TestSupport.map("sku", "SKU-1");
        try (GistClient client = client(fixture.baseUrl())) {
          EcommerceVariants variants = client.ecommerce().variants();
          assertLocalFailure(async, "store_id is required",
              () -> variants.create(null, 2, attrs),
              () -> variants.createAsync(null, 2, attrs));
          assertLocalFailure(async, "store_id is invalid",
              () -> variants.create(".", 2, attrs),
              () -> variants.createAsync(".", 2, attrs));
          assertLocalFailure(async, "product_id is required",
              () -> variants.create(1, null, attrs),
              () -> variants.createAsync(1, null, attrs));
          assertLocalFailure(async, "product_id is invalid",
              () -> variants.create(1, ".", attrs),
              () -> variants.createAsync(1, ".", attrs));
          assertNoRequests(fixture);
        }
      }
    }
  }

  @Test
  @Tag("RES-186")
  void createRaisesOnHttp200ErrorsBody() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      try (ScriptedHttpFixture fixture = new ScriptedHttpFixture(
          ScriptedHttpFixture.respond(200, "{\"errors\":[\"x\"]}"))) {
        Map<String, Object> attrs = TestSupport.map("sku", "SKU-1");
        try (GistClient client = client(fixture.baseUrl())) {
          EcommerceVariants variants = client.ecommerce().variants();
          assertUnprocessable(async,
              () -> variants.create(1, 2, attrs), () -> variants.createAsync(1, 2, attrs));
        }
        assertRequest(fixture, "POST /ecommerce/stores/1/products/2/variants HTTP/1.1",
            "{\"sku\":\"SKU-1\"}", true);
      }
    }
  }

  @Test
  @Tag("RES-187")
  void updatePatchesAttributesAndUnwrapsEnvelope() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      try (ScriptedHttpFixture fixture = new ScriptedHttpFixture(
          ScriptedHttpFixture.respond(200,
              "{\"ecommerce_product_variant\":{\"id\":3,\"price\":\"19.99\"}}"))) {
        Map<String, Object> attrs = TestSupport.map("price", "19.99");
        JsonNode variant;
        try (GistClient client = client(fixture.baseUrl())) {
          EcommerceVariants variants = client.ecommerce().variants();
          variant = call(async, () -> variants.update(1, 2, 3, attrs),
              () -> variants.updateAsync(1, 2, 3, attrs));
        }
        assertJsonEquals("{\"id\":3,\"price\":\"19.99\"}", variant);
        assertRequest(fixture,
            "PATCH /ecommerce/stores/1/products/2/variants/3 HTTP/1.1",
            "{\"price\":\"19.99\"}", true);
      }
    }
  }

  @Test
  @Tag("RES-188")
  void updateRejectsNullAndDotStoreIdProductIdOrIdBeforeIo() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      try (ScriptedHttpFixture fixture = new ScriptedHttpFixture(
          ScriptedHttpFixture.respond(200, "{\"ecommerce_product_variant\":{\"id\":3}}"))) {
        Map<String, Object> attrs = TestSupport.map("price", "19.99");
        try (GistClient client = client(fixture.baseUrl())) {
          EcommerceVariants variants = client.ecommerce().variants();
          assertLocalFailure(async, "store_id is required",
              () -> variants.update(null, 2, 3, attrs),
              () -> variants.updateAsync(null, 2, 3, attrs));
          assertLocalFailure(async, "store_id is invalid",
              () -> variants.update(".", 2, 3, attrs),
              () -> variants.updateAsync(".", 2, 3, attrs));
          assertLocalFailure(async, "product_id is required",
              () -> variants.update(1, null, 3, attrs),
              () -> variants.updateAsync(1, null, 3, attrs));
          assertLocalFailure(async, "product_id is invalid",
              () -> variants.update(1, ".", 3, attrs),
              () -> variants.updateAsync(1, ".", 3, attrs));
          assertLocalFailure(async, "id is required",
              () -> variants.update(1, 2, null, attrs),
              () -> variants.updateAsync(1, 2, null, attrs));
          assertLocalFailure(async, "id is invalid",
              () -> variants.update(1, 2, ".", attrs),
              () -> variants.updateAsync(1, 2, ".", attrs));
          assertNoRequests(fixture);
        }
      }
    }
  }

  @Test
  void createPreservesNestedValuesAndLiteralFieldsWithoutMutatingInput() throws Exception {
    String expectedBody = "{\"product_variant_id\":\"v-1\",\"title\":\"Small\",\"price\":19.99,"
        + "\"inventory_quantity\":7,\"unknown_field\":{\"nested\":[\"x\"]},"
        + "\"explicit_null\":null}";
    for (boolean async : new boolean[] {false, true}) {
      Map<String, Object> unknown = new LinkedHashMap<>();
      unknown.put("nested", java.util.List.of("x"));
      Map<String, Object> attrs = new LinkedHashMap<>();
      attrs.put("product_variant_id", "v-1");
      attrs.put("title", "Small");
      attrs.put("price", 19.99);
      attrs.put("inventory_quantity", 7);
      attrs.put("unknown_field", unknown);
      attrs.put("explicit_null", null);
      JsonNode before = snapshot(attrs);
      try (ScriptedHttpFixture fixture = new ScriptedHttpFixture(
          ScriptedHttpFixture.respond(201, "{\"ecommerce_product_variant\":{\"id\":3}}"))) {
        JsonNode result;
        try (GistClient client = client(fixture.baseUrl())) {
          EcommerceVariants variants = client.ecommerce().variants();
          result = call(async, () -> variants.create(1, 2, attrs),
              () -> variants.createAsync(1, 2, attrs));
        }
        assertJsonEquals("{\"id\":3}", result);
        assertRequest(fixture, "POST /ecommerce/stores/1/products/2/variants HTTP/1.1",
            expectedBody, true);
        assertEquals(before, snapshot(attrs));
      }
    }
  }

  @Test
  void createAndUpdateEncodeNestedIds() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      Map<String, Object> attrs = TestSupport.map("sku", "SKU-1");
      try (ScriptedHttpFixture fixture = new ScriptedHttpFixture(
          ScriptedHttpFixture.respond(201, "{\"ecommerce_product_variant\":{\"id\":3}}"),
          ScriptedHttpFixture.respond(200, "{\"ecommerce_product_variant\":{\"id\":\"v/3\"}}"))) {
        try (GistClient client = client(fixture.baseUrl())) {
          EcommerceVariants variants = client.ecommerce().variants();
          assertJsonEquals("{\"id\":3}",
              call(async, () -> variants.create("s/1", "p/2", attrs),
                  () -> variants.createAsync("s/1", "p/2", attrs)));
          assertJsonEquals("{\"id\":\"v/3\"}",
              call(async, () -> variants.update("s/1", "p/2", "v/3", attrs),
                  () -> variants.updateAsync("s/1", "p/2", "v/3", attrs)));
        }
        assertEquals(2, fixture.requests().size());
        assertTrue(fixture.requests().get(0).startsWith(
            "POST /ecommerce/stores/s%2F1/products/p%2F2/variants HTTP/1.1"));
        assertTrue(fixture.requests().get(1).startsWith(
            "PATCH /ecommerce/stores/s%2F1/products/p%2F2/variants/v%2F3 HTTP/1.1"));
      }
    }
  }
}
