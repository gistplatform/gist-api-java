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
class EcommerceCategoriesTest extends EcommerceBaseTest {
  @Test
  @Tag("RES-189")
  void findFetchesCategoryAndUnwrapsEnvelope() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      try (ScriptedHttpFixture fixture = new ScriptedHttpFixture(
          ScriptedHttpFixture.respond(200,
              "{\"ecommerce_category\":{\"id\":2,\"name\":\"Sale\"}}"))) {
        JsonNode category;
        try (GistClient client = client(fixture.baseUrl())) {
          EcommerceCategories categories = client.ecommerce().categories();
          category = call(async, () -> categories.find(1, 2),
              () -> categories.findAsync(1, 2));
        }
        assertJsonEquals("{\"id\":2,\"name\":\"Sale\"}", category);
        assertRequest(fixture, "GET /ecommerce/stores/1/categories/2 HTTP/1.1", "", false);
      }
    }
  }

  @Test
  @Tag("RES-190")
  void findRejectsNullAndDotStoreIdOrIdBeforeIo() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      try (ScriptedHttpFixture fixture = new ScriptedHttpFixture(
          ScriptedHttpFixture.respond(200, "{\"ecommerce_category\":{\"id\":2}}"))) {
        try (GistClient client = client(fixture.baseUrl())) {
          EcommerceCategories categories = client.ecommerce().categories();
          assertLocalFailure(async, "store_id is required",
              () -> categories.find(null, 2), () -> categories.findAsync(null, 2));
          assertLocalFailure(async, "store_id is invalid",
              () -> categories.find(".", 2), () -> categories.findAsync(".", 2));
          assertLocalFailure(async, "id is required",
              () -> categories.find(1, null), () -> categories.findAsync(1, null));
          assertLocalFailure(async, "id is invalid",
              () -> categories.find(1, "."), () -> categories.findAsync(1, "."));
          assertNoRequests(fixture);
        }
      }
    }
  }

  @Test
  @Tag("RES-191")
  void findPercentEncodesSlashesInId() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      try (ScriptedHttpFixture fixture = new ScriptedHttpFixture(
          ScriptedHttpFixture.respond(200,
              "{\"ecommerce_category\":{\"id\":\"c/2\"}}"))) {
        JsonNode category;
        try (GistClient client = client(fixture.baseUrl())) {
          EcommerceCategories categories = client.ecommerce().categories();
          category = call(async, () -> categories.find(1, "c/2"),
              () -> categories.findAsync(1, "c/2"));
        }
        assertJsonEquals("{\"id\":\"c/2\"}", category);
        assertRequest(fixture, "GET /ecommerce/stores/1/categories/c%2F2 HTTP/1.1", "", false);
      }
    }
  }

  @Test
  @Tag("RES-192")
  void createPostsAttributesAndUnwrapsEnvelope() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      try (ScriptedHttpFixture fixture = new ScriptedHttpFixture(
          ScriptedHttpFixture.respond(201,
              "{\"ecommerce_category\":{\"id\":2,\"name\":\"Sale\"}}"))) {
        Map<String, Object> attrs = TestSupport.map("name", "Sale");
        JsonNode category;
        try (GistClient client = client(fixture.baseUrl())) {
          EcommerceCategories categories = client.ecommerce().categories();
          category = call(async, () -> categories.create(1, attrs),
              () -> categories.createAsync(1, attrs));
        }
        assertJsonEquals("{\"id\":2,\"name\":\"Sale\"}", category);
        assertRequest(fixture, "POST /ecommerce/stores/1/categories HTTP/1.1",
            "{\"name\":\"Sale\"}", true);
      }
    }
  }

  @Test
  @Tag("RES-193")
  void createRejectsNullAndDotStoreIdBeforeIo() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      try (ScriptedHttpFixture fixture = new ScriptedHttpFixture(
          ScriptedHttpFixture.respond(201, "{\"ecommerce_category\":{\"id\":2}}"))) {
        Map<String, Object> attrs = TestSupport.map("name", "Sale");
        try (GistClient client = client(fixture.baseUrl())) {
          EcommerceCategories categories = client.ecommerce().categories();
          assertLocalFailure(async, "store_id is required",
              () -> categories.create(null, attrs),
              () -> categories.createAsync(null, attrs));
          assertLocalFailure(async, "store_id is invalid",
              () -> categories.create(".", attrs),
              () -> categories.createAsync(".", attrs));
          assertNoRequests(fixture);
        }
      }
    }
  }

  @Test
  @Tag("RES-194")
  void createRaisesOnHttp200ErrorsBody() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      try (ScriptedHttpFixture fixture = new ScriptedHttpFixture(
          ScriptedHttpFixture.respond(200, "{\"errors\":[\"x\"]}"))) {
        Map<String, Object> attrs = TestSupport.map("name", "Sale");
        try (GistClient client = client(fixture.baseUrl())) {
          EcommerceCategories categories = client.ecommerce().categories();
          assertUnprocessable(async,
              () -> categories.create(1, attrs), () -> categories.createAsync(1, attrs));
        }
        assertRequest(fixture, "POST /ecommerce/stores/1/categories HTTP/1.1",
            "{\"name\":\"Sale\"}", true);
      }
    }
  }

  @Test
  @Tag("RES-195")
  void updatePatchesAttributesAndUnwrapsEnvelope() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      try (ScriptedHttpFixture fixture = new ScriptedHttpFixture(
          ScriptedHttpFixture.respond(200,
              "{\"ecommerce_category\":{\"id\":2,\"name\":\"Clearance\"}}"))) {
        Map<String, Object> attrs = TestSupport.map("name", "Clearance");
        JsonNode category;
        try (GistClient client = client(fixture.baseUrl())) {
          EcommerceCategories categories = client.ecommerce().categories();
          category = call(async, () -> categories.update(1, 2, attrs),
              () -> categories.updateAsync(1, 2, attrs));
        }
        assertJsonEquals("{\"id\":2,\"name\":\"Clearance\"}", category);
        assertRequest(fixture, "PATCH /ecommerce/stores/1/categories/2 HTTP/1.1",
            "{\"name\":\"Clearance\"}", true);
      }
    }
  }

  @Test
  @Tag("RES-196")
  void updateRejectsNullAndDotStoreIdOrIdBeforeIo() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      try (ScriptedHttpFixture fixture = new ScriptedHttpFixture(
          ScriptedHttpFixture.respond(200, "{\"ecommerce_category\":{\"id\":2}}"))) {
        Map<String, Object> attrs = TestSupport.map("name", "Clearance");
        try (GistClient client = client(fixture.baseUrl())) {
          EcommerceCategories categories = client.ecommerce().categories();
          assertLocalFailure(async, "store_id is required",
              () -> categories.update(null, 2, attrs),
              () -> categories.updateAsync(null, 2, attrs));
          assertLocalFailure(async, "store_id is invalid",
              () -> categories.update(".", 2, attrs),
              () -> categories.updateAsync(".", 2, attrs));
          assertLocalFailure(async, "id is required",
              () -> categories.update(1, null, attrs),
              () -> categories.updateAsync(1, null, attrs));
          assertLocalFailure(async, "id is invalid",
              () -> categories.update(1, ".", attrs),
              () -> categories.updateAsync(1, ".", attrs));
          assertNoRequests(fixture);
        }
      }
    }
  }

  @Test
  void createPreservesLiteralFieldsWithoutMutatingInput() throws Exception {
    String expectedBody = "{\"category_id\":\"cat-1\",\"name\":\"Sale\","
        + "\"unknown_field\":{\"nested\":true},\"explicit_null\":null}";
    for (boolean async : new boolean[] {false, true}) {
      Map<String, Object> unknown = new LinkedHashMap<>();
      unknown.put("nested", true);
      Map<String, Object> attrs = new LinkedHashMap<>();
      attrs.put("category_id", "cat-1");
      attrs.put("name", "Sale");
      attrs.put("unknown_field", unknown);
      attrs.put("explicit_null", null);
      JsonNode before = snapshot(attrs);
      try (ScriptedHttpFixture fixture = new ScriptedHttpFixture(
          ScriptedHttpFixture.respond(201, "{\"ecommerce_category\":{\"id\":2}}"))) {
        JsonNode result;
        try (GistClient client = client(fixture.baseUrl())) {
          EcommerceCategories categories = client.ecommerce().categories();
          result = call(async, () -> categories.create(1, attrs),
              () -> categories.createAsync(1, attrs));
        }
        assertJsonEquals("{\"id\":2}", result);
        assertRequest(fixture, "POST /ecommerce/stores/1/categories HTTP/1.1",
            expectedBody, true);
        assertEquals(before, snapshot(attrs));
      }
    }
  }

  @Test
  void createAndUpdateEncodeStoreAndCategoryIds() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      Map<String, Object> attrs = TestSupport.map("name", "Sale");
      try (ScriptedHttpFixture fixture = new ScriptedHttpFixture(
          ScriptedHttpFixture.respond(201, "{\"ecommerce_category\":{\"id\":2}}"),
          ScriptedHttpFixture.respond(200, "{\"ecommerce_category\":{\"id\":\"c/2\"}}"))) {
        try (GistClient client = client(fixture.baseUrl())) {
          EcommerceCategories categories = client.ecommerce().categories();
          assertJsonEquals("{\"id\":2}",
              call(async, () -> categories.create("s/1", attrs),
                  () -> categories.createAsync("s/1", attrs)));
          assertJsonEquals("{\"id\":\"c/2\"}",
              call(async, () -> categories.update("s/1", "c/2", attrs),
                  () -> categories.updateAsync("s/1", "c/2", attrs)));
        }
        assertEquals(2, fixture.requests().size());
        assertTrue(fixture.requests().get(0).startsWith(
            "POST /ecommerce/stores/s%2F1/categories HTTP/1.1"));
        assertTrue(fixture.requests().get(1).startsWith(
            "PATCH /ecommerce/stores/s%2F1/categories/c%2F2 HTTP/1.1"));
      }
    }
  }
}
