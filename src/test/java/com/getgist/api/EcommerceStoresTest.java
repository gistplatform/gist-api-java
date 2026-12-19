package com.getgist.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

@ExtendWith(ExecutedCaseTracker.class)
class EcommerceStoresTest extends EcommerceBaseTest {
  @Test
  @Tag("RES-148")
  void listRequestsStoresAndReturnsPage() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      try (ScriptedHttpFixture fixture = new ScriptedHttpFixture(
          ScriptedHttpFixture.respond(200,
              "{\"ecommerce_stores\":[{\"id\":1,\"name\":\"Shop\"}],\"pages\":{}}"))) {
        Page page;
        try (GistClient client = client(fixture.baseUrl())) {
          EcommerceStores stores = client.ecommerce().stores();
          page = call(async, () -> stores.list(), () -> stores.listAsync());
        }
        assertEquals(1, page.size());
        assertJsonEquals("{\"id\":1,\"name\":\"Shop\"}", page.get(0));
        assertJsonEquals("{}", page.pages());
        assertFalse(page.hasNextPage());
        assertRequest(fixture, "GET /ecommerce/stores HTTP/1.1", "", false);
      }
    }
  }

  @Test
  @Tag("RES-149")
  void findFetchesStoreAndUnwrapsEnvelope() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      try (ScriptedHttpFixture fixture = new ScriptedHttpFixture(
          ScriptedHttpFixture.respond(200, "{\"ecommerce_store\":{\"id\":1,\"name\":\"Shop\"}}"))) {
        JsonNode store;
        try (GistClient client = client(fixture.baseUrl())) {
          EcommerceStores stores = client.ecommerce().stores();
          store = call(async, () -> stores.find(1), () -> stores.findAsync(1));
        }
        assertJsonEquals("{\"id\":1,\"name\":\"Shop\"}", store);
        assertRequest(fixture, "GET /ecommerce/stores/1 HTTP/1.1", "", false);
      }
    }
  }

  @Test
  @Tag("RES-150")
  void findRejectsNullAndDotStoreIdBeforeIo() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      try (ScriptedHttpFixture fixture = new ScriptedHttpFixture(
          ScriptedHttpFixture.respond(200, "{\"ecommerce_store\":{\"id\":1}}"))) {
        try (GistClient client = client(fixture.baseUrl())) {
          EcommerceStores stores = client.ecommerce().stores();
          assertLocalFailure(async, "store_id is required",
              () -> stores.find(null), () -> stores.findAsync(null));
          assertLocalFailure(async, "store_id is invalid",
              () -> stores.find("."), () -> stores.findAsync("."));
          assertNoRequests(fixture);
        }
      }
    }
  }

  @Test
  @Tag("RES-151")
  void findPercentEncodesSlashesInStoreId() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      try (ScriptedHttpFixture fixture = new ScriptedHttpFixture(
          ScriptedHttpFixture.respond(200, "{\"ecommerce_store\":{\"id\":\"s/1\"}}"))) {
        JsonNode store;
        try (GistClient client = client(fixture.baseUrl())) {
          EcommerceStores stores = client.ecommerce().stores();
          store = call(async, () -> stores.find("s/1"), () -> stores.findAsync("s/1"));
        }
        assertJsonEquals("{\"id\":\"s/1\"}", store);
        assertRequest(fixture, "GET /ecommerce/stores/s%2F1 HTTP/1.1", "", false);
      }
    }
  }

  @Test
  @Tag("RES-152")
  void createPostsAttributesAndUnwrapsEnvelope() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      try (ScriptedHttpFixture fixture = new ScriptedHttpFixture(
          ScriptedHttpFixture.respond(201, "{\"ecommerce_store\":{\"id\":1,\"name\":\"Shop\"}}"))) {
        Map<String, Object> attrs = TestSupport.map("name", "Shop");
        JsonNode store;
        try (GistClient client = client(fixture.baseUrl())) {
          EcommerceStores stores = client.ecommerce().stores();
          store = call(async, () -> stores.create(attrs), () -> stores.createAsync(attrs));
        }
        assertJsonEquals("{\"id\":1,\"name\":\"Shop\"}", store);
        assertRequest(fixture, "POST /ecommerce/stores HTTP/1.1", "{\"name\":\"Shop\"}", true);
      }
    }
  }

  @Test
  @Tag("RES-153")
  void createRaisesOnHttp200ErrorsBody() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      try (ScriptedHttpFixture fixture = new ScriptedHttpFixture(
          ScriptedHttpFixture.respond(200, "{\"errors\":[\"x\"]}"))) {
        Map<String, Object> attrs = TestSupport.map("name", "Shop");
        try (GistClient client = client(fixture.baseUrl())) {
          EcommerceStores stores = client.ecommerce().stores();
          assertUnprocessable(async,
              () -> stores.create(attrs), () -> stores.createAsync(attrs));
        }
        assertRequest(fixture, "POST /ecommerce/stores HTTP/1.1", "{\"name\":\"Shop\"}", true);
      }
    }
  }

  @Test
  @Tag("RES-154")
  void updatePatchesAttributesAndUnwrapsEnvelope() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      try (ScriptedHttpFixture fixture = new ScriptedHttpFixture(
          ScriptedHttpFixture.respond(200,
              "{\"ecommerce_store\":{\"id\":1,\"name\":\"Renamed\"}}"))) {
        Map<String, Object> attrs = TestSupport.map("name", "Renamed");
        JsonNode store;
        try (GistClient client = client(fixture.baseUrl())) {
          EcommerceStores stores = client.ecommerce().stores();
          store = call(async, () -> stores.update(1, attrs), () -> stores.updateAsync(1, attrs));
        }
        assertJsonEquals("{\"id\":1,\"name\":\"Renamed\"}", store);
        assertRequest(fixture, "PATCH /ecommerce/stores/1 HTTP/1.1", "{\"name\":\"Renamed\"}", true);
      }
    }
  }

  @Test
  @Tag("RES-155")
  void updateRejectsNullAndDotStoreIdBeforeIo() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      try (ScriptedHttpFixture fixture = new ScriptedHttpFixture(
          ScriptedHttpFixture.respond(200, "{\"ecommerce_store\":{\"id\":1}}"))) {
        Map<String, Object> attrs = TestSupport.map("name", "x");
        try (GistClient client = client(fixture.baseUrl())) {
          EcommerceStores stores = client.ecommerce().stores();
          assertLocalFailure(async, "store_id is required",
              () -> stores.update(null, attrs), () -> stores.updateAsync(null, attrs));
          assertLocalFailure(async, "store_id is invalid",
              () -> stores.update(".", attrs), () -> stores.updateAsync(".", attrs));
          assertNoRequests(fixture);
        }
      }
    }
  }

  @Test
  void createSendsLiteralAttributesWithoutMutatingCallerInput() throws Exception {
    String expectedBody = "{\"name\":\"Shop\",\"unknown_field\":{\"nested\":[1,\"x\"]},"
        + "\"explicit_null\":null,\"zero\":0,\"disabled\":false}";
    for (boolean async : new boolean[] {false, true}) {
      Map<String, Object> nested = new LinkedHashMap<>();
      nested.put("nested", List.of(1, "x"));
      Map<String, Object> attrs = new LinkedHashMap<>();
      attrs.put("name", "Shop");
      attrs.put("unknown_field", nested);
      attrs.put("explicit_null", null);
      attrs.put("zero", 0);
      attrs.put("disabled", false);
      JsonNode before = snapshot(attrs);
      try (ScriptedHttpFixture fixture = new ScriptedHttpFixture(
          ScriptedHttpFixture.respond(201, "{\"ecommerce_store\":{\"id\":1}}"))) {
        JsonNode result;
        try (GistClient client = client(fixture.baseUrl())) {
          EcommerceStores stores = client.ecommerce().stores();
          result = call(async, () -> stores.create(attrs), () -> stores.createAsync(attrs));
        }
        assertJsonEquals("{\"id\":1}", result);
        assertRequest(fixture, "POST /ecommerce/stores HTTP/1.1", expectedBody, true);
        assertEquals(before, snapshot(attrs));
      }
    }
  }

  @Test
  void createAcceptsNullAttributesAsEmptyObject() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      try (ScriptedHttpFixture fixture = new ScriptedHttpFixture(
          ScriptedHttpFixture.respond(201, "{\"ecommerce_store\":{\"id\":1}}"))) {
        try (GistClient client = client(fixture.baseUrl())) {
          EcommerceStores stores = client.ecommerce().stores();
          JsonNode result = call(async, () -> stores.create(null), () -> stores.createAsync((Map<String, ?>) null));
          assertJsonEquals("{\"id\":1}", result);
        }
        assertRequest(fixture, "POST /ecommerce/stores HTTP/1.1", "{}", true);
      }
    }
  }

  @Test
  void asyncCallSnapshotsNestedCallerAttributesBeforeFutureReturns() throws Exception {
    Map<String, Object> nested = new LinkedHashMap<>();
    nested.put("value", "before");
    List<Object> items = new ArrayList<>();
    items.add("a");
    Map<String, Object> attrs = new LinkedHashMap<>();
    attrs.put("name", "Shop");
    attrs.put("nested", nested);
    attrs.put("items", items);
    String expectedBody = "{\"name\":\"Shop\",\"nested\":{\"value\":\"before\"},\"items\":[\"a\"]}";
    try (ScriptedHttpFixture fixture = new ScriptedHttpFixture(
        ScriptedHttpFixture.respond(201, "{\"ecommerce_store\":{\"id\":1}}"))) {
      try (GistClient client = client(fixture.baseUrl())) {
        CompletableFuture<JsonNode> future =
            client.ecommerce().stores().createAsync(attrs);
        nested.put("value", "after");
        items.add("b");
        assertJsonEquals("{\"id\":1}", future.get(5, TimeUnit.SECONDS));
      }
      assertRequest(fixture, "POST /ecommerce/stores HTTP/1.1", expectedBody, true);
    }
  }
}
