package com.getgist.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

@ExtendWith(ExecutedCaseTracker.class)
class EcommerceProductsTest extends EcommerceBaseTest {
  @Test
  @Tag("RES-173")
  void findFetchesProductAndUnwrapsEnvelope() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      try (ScriptedHttpFixture fixture = new ScriptedHttpFixture(
          ScriptedHttpFixture.respond(200,
              "{\"ecommerce_product\":{\"id\":3,\"title\":\"Widget\"}}"))) {
        JsonNode product;
        try (GistClient client = client(fixture.baseUrl())) {
          EcommerceProducts products = client.ecommerce().products();
          product = call(async, () -> products.find(1, 3), () -> products.findAsync(1, 3));
        }
        assertJsonEquals("{\"id\":3,\"title\":\"Widget\"}", product);
        assertRequest(fixture, "GET /ecommerce/stores/1/products/3 HTTP/1.1", "", false);
      }
    }
  }

  @Test
  @Tag("RES-174")
  void findRejectsNullAndDotStoreIdOrIdBeforeIo() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      try (ScriptedHttpFixture fixture = new ScriptedHttpFixture(
          ScriptedHttpFixture.respond(200, "{\"ecommerce_product\":{\"id\":3}}"))) {
        try (GistClient client = client(fixture.baseUrl())) {
          EcommerceProducts products = client.ecommerce().products();
          assertLocalFailure(async, "store_id is required",
              () -> products.find(null, 3), () -> products.findAsync(null, 3));
          assertLocalFailure(async, "store_id is invalid",
              () -> products.find(".", 3), () -> products.findAsync(".", 3));
          assertLocalFailure(async, "id is required",
              () -> products.find(1, null), () -> products.findAsync(1, null));
          assertLocalFailure(async, "id is invalid",
              () -> products.find(1, "."), () -> products.findAsync(1, "."));
          assertNoRequests(fixture);
        }
      }
    }
  }

  @Test
  @Tag("RES-175")
  void findPercentEncodesSlashesInStoreIdAndId() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      try (ScriptedHttpFixture fixture = new ScriptedHttpFixture(
          ScriptedHttpFixture.respond(200, "{\"ecommerce_product\":{\"id\":\"p/2\"}}"))) {
        JsonNode product;
        try (GistClient client = client(fixture.baseUrl())) {
          EcommerceProducts products = client.ecommerce().products();
          product = call(async, () -> products.find("s/1", "p/2"),
              () -> products.findAsync("s/1", "p/2"));
        }
        assertJsonEquals("{\"id\":\"p/2\"}", product);
        assertRequest(fixture, "GET /ecommerce/stores/s%2F1/products/p%2F2 HTTP/1.1", "", false);
      }
    }
  }

  @Test
  @Tag("RES-176")
  void createPostsAttributesAndUnwrapsEnvelope() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      try (ScriptedHttpFixture fixture = new ScriptedHttpFixture(
          ScriptedHttpFixture.respond(201,
              "{\"ecommerce_product\":{\"id\":3,\"title\":\"Widget\"}}"))) {
        Map<String, Object> attrs = TestSupport.map("title", "Widget");
        JsonNode product;
        try (GistClient client = client(fixture.baseUrl())) {
          EcommerceProducts products = client.ecommerce().products();
          product = call(async, () -> products.create(1, attrs),
              () -> products.createAsync(1, attrs));
        }
        assertJsonEquals("{\"id\":3,\"title\":\"Widget\"}", product);
        assertRequest(fixture, "POST /ecommerce/stores/1/products HTTP/1.1",
            "{\"title\":\"Widget\"}", true);
      }
    }
  }

  @Test
  @Tag("RES-177")
  void createRejectsNullAndDotStoreIdBeforeIo() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      try (ScriptedHttpFixture fixture = new ScriptedHttpFixture(
          ScriptedHttpFixture.respond(201, "{\"ecommerce_product\":{\"id\":3}}"))) {
        Map<String, Object> attrs = TestSupport.map("title", "Widget");
        try (GistClient client = client(fixture.baseUrl())) {
          EcommerceProducts products = client.ecommerce().products();
          assertLocalFailure(async, "store_id is required",
              () -> products.create(null, attrs), () -> products.createAsync(null, attrs));
          assertLocalFailure(async, "store_id is invalid",
              () -> products.create(".", attrs), () -> products.createAsync(".", attrs));
          assertNoRequests(fixture);
        }
      }
    }
  }

  @Test
  @Tag("RES-178")
  void createRaisesOnHttp200ErrorsBody() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      try (ScriptedHttpFixture fixture = new ScriptedHttpFixture(
          ScriptedHttpFixture.respond(200, "{\"errors\":[\"x\"]}"))) {
        Map<String, Object> attrs = TestSupport.map("title", "Widget");
        try (GistClient client = client(fixture.baseUrl())) {
          EcommerceProducts products = client.ecommerce().products();
          assertUnprocessable(async,
              () -> products.create(1, attrs), () -> products.createAsync(1, attrs));
        }
        assertRequest(fixture, "POST /ecommerce/stores/1/products HTTP/1.1",
            "{\"title\":\"Widget\"}", true);
      }
    }
  }

  @Test
  @Tag("RES-179")
  void updatePatchesAttributesAndUnwrapsEnvelope() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      try (ScriptedHttpFixture fixture = new ScriptedHttpFixture(
          ScriptedHttpFixture.respond(200,
              "{\"ecommerce_product\":{\"id\":3,\"title\":\"Gadget\"}}"))) {
        Map<String, Object> attrs = TestSupport.map("title", "Gadget");
        JsonNode product;
        try (GistClient client = client(fixture.baseUrl())) {
          EcommerceProducts products = client.ecommerce().products();
          product = call(async, () -> products.update(1, 3, attrs),
              () -> products.updateAsync(1, 3, attrs));
        }
        assertJsonEquals("{\"id\":3,\"title\":\"Gadget\"}", product);
        assertRequest(fixture, "PATCH /ecommerce/stores/1/products/3 HTTP/1.1",
            "{\"title\":\"Gadget\"}", true);
      }
    }
  }

  @Test
  @Tag("RES-180")
  void updateRejectsNullAndDotStoreIdOrIdBeforeIo() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      try (ScriptedHttpFixture fixture = new ScriptedHttpFixture(
          ScriptedHttpFixture.respond(200, "{\"ecommerce_product\":{\"id\":3}}"))) {
        Map<String, Object> attrs = TestSupport.map("title", "Gadget");
        try (GistClient client = client(fixture.baseUrl())) {
          EcommerceProducts products = client.ecommerce().products();
          assertLocalFailure(async, "store_id is required",
              () -> products.update(null, 3, attrs),
              () -> products.updateAsync(null, 3, attrs));
          assertLocalFailure(async, "store_id is invalid",
              () -> products.update(".", 3, attrs),
              () -> products.updateAsync(".", 3, attrs));
          assertLocalFailure(async, "id is required",
              () -> products.update(1, null, attrs),
              () -> products.updateAsync(1, null, attrs));
          assertLocalFailure(async, "id is invalid",
              () -> products.update(1, ".", attrs),
              () -> products.updateAsync(1, ".", attrs));
          assertNoRequests(fixture);
        }
      }
    }
  }

  @Test
  void createPreservesNestedValuesAndLiteralFieldsWithoutMutatingInput() throws Exception {
    String expectedBody = "{\"product_id\":\"p-1\",\"title\":\"Widget\",\"price\":19.95,"
        + "\"categories\":[\"Sale\",\"New\"],\"inventory_quantity\":5,\"unknown_field\":{\"a\":1},"
        + "\"explicit_null\":null}";
    for (boolean async : new boolean[] {false, true}) {
      Map<String, Object> unknown = new LinkedHashMap<>();
      unknown.put("a", 1);
      Map<String, Object> attrs = new LinkedHashMap<>();
      attrs.put("product_id", "p-1");
      attrs.put("title", "Widget");
      attrs.put("price", 19.95);
      attrs.put("categories", List.of("Sale", "New"));
      attrs.put("inventory_quantity", 5);
      attrs.put("unknown_field", unknown);
      attrs.put("explicit_null", null);
      JsonNode before = snapshot(attrs);
      try (ScriptedHttpFixture fixture = new ScriptedHttpFixture(
          ScriptedHttpFixture.respond(201, "{\"ecommerce_product\":{\"id\":3}}"))) {
        JsonNode result;
        try (GistClient client = client(fixture.baseUrl())) {
          EcommerceProducts products = client.ecommerce().products();
          result = call(async, () -> products.create(1, attrs),
              () -> products.createAsync(1, attrs));
        }
        assertJsonEquals("{\"id\":3}", result);
        assertRequest(fixture, "POST /ecommerce/stores/1/products HTTP/1.1", expectedBody, true);
        assertEquals(before, snapshot(attrs));
      }
    }
  }

  @Test
  void createAndUpdateEncodeStoreAndProductIds() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      Map<String, Object> attrs = TestSupport.map("title", "Widget");
      try (ScriptedHttpFixture fixture = new ScriptedHttpFixture(
          ScriptedHttpFixture.respond(201, "{\"ecommerce_product\":{\"id\":3}}"),
          ScriptedHttpFixture.respond(200, "{\"ecommerce_product\":{\"id\":\"p/2\"}}"))) {
        try (GistClient client = client(fixture.baseUrl())) {
          EcommerceProducts products = client.ecommerce().products();
          assertJsonEquals("{\"id\":3}",
              call(async, () -> products.create("s/1", attrs),
                  () -> products.createAsync("s/1", attrs)));
          assertJsonEquals("{\"id\":\"p/2\"}",
              call(async, () -> products.update("s/1", "p/2", attrs),
                  () -> products.updateAsync("s/1", "p/2", attrs)));
        }
        assertEquals(2, fixture.requests().size());
        assertTrue(fixture.requests().get(0).startsWith(
            "POST /ecommerce/stores/s%2F1/products HTTP/1.1"));
        assertTrue(fixture.requests().get(1).startsWith(
            "PATCH /ecommerce/stores/s%2F1/products/p%2F2 HTTP/1.1"));
      }
    }
  }
}
