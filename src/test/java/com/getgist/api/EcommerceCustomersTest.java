package com.getgist.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

@ExtendWith(ExecutedCaseTracker.class)
class EcommerceCustomersTest extends EcommerceBaseTest {
  @Test
  @Tag("RES-156")
  void findFetchesCustomerAndUnwrapsEnvelope() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      try (ScriptedHttpFixture fixture = new ScriptedHttpFixture(
          ScriptedHttpFixture.respond(200,
              "{\"ecommerce_customer\":{\"id\":2,\"email_address\":\"a@example.com\"}}"))) {
        JsonNode customer;
        try (GistClient client = client(fixture.baseUrl())) {
          EcommerceCustomers customers = client.ecommerce().customers();
          customer = call(async, () -> customers.find(1, 2), () -> customers.findAsync(1, 2));
        }
        assertJsonEquals("{\"id\":2,\"email_address\":\"a@example.com\"}", customer);
        assertRequest(fixture, "GET /ecommerce/stores/1/customers/2 HTTP/1.1", "", false);
      }
    }
  }

  @Test
  @Tag("RES-157")
  void findPercentEncodesDotsAndAtSignInId() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      try (ScriptedHttpFixture fixture = new ScriptedHttpFixture(
          ScriptedHttpFixture.respond(200,
              "{\"ecommerce_customer\":{\"customer_id\":\"a.b@shop.com\"}}"))) {
        JsonNode customer;
        try (GistClient client = client(fixture.baseUrl())) {
          EcommerceCustomers customers = client.ecommerce().customers();
          customer = call(async, () -> customers.find(1, "a.b@shop.com"),
              () -> customers.findAsync(1, "a.b@shop.com"));
        }
        assertJsonEquals("{\"customer_id\":\"a.b@shop.com\"}", customer);
        assertRequest(fixture,
            "GET /ecommerce/stores/1/customers/a%2Eb%40shop%2Ecom HTTP/1.1", "", false);
      }
    }
  }

  @Test
  @Tag("RES-158")
  void findRejectsNullAndDotStoreIdBeforeIo() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      try (ScriptedHttpFixture fixture = new ScriptedHttpFixture(
          ScriptedHttpFixture.respond(200, "{\"ecommerce_customer\":{\"id\":2}}"))) {
        try (GistClient client = client(fixture.baseUrl())) {
          EcommerceCustomers customers = client.ecommerce().customers();
          assertLocalFailure(async, "store_id is required",
              () -> customers.find(null, 2), () -> customers.findAsync(null, 2));
          assertLocalFailure(async, "store_id is invalid",
              () -> customers.find(".", 2), () -> customers.findAsync(".", 2));
          assertNoRequests(fixture);
        }
      }
    }
  }

  @Test
  @Tag("RES-159")
  void findRejectsNullAndDotIdBeforeIo() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      try (ScriptedHttpFixture fixture = new ScriptedHttpFixture(
          ScriptedHttpFixture.respond(200, "{\"ecommerce_customer\":{\"id\":2}}"))) {
        try (GistClient client = client(fixture.baseUrl())) {
          EcommerceCustomers customers = client.ecommerce().customers();
          assertLocalFailure(async, "id is required",
              () -> customers.find(1, null), () -> customers.findAsync(1, null));
          assertLocalFailure(async, "id is invalid",
              () -> customers.find(1, "."), () -> customers.findAsync(1, "."));
          assertNoRequests(fixture);
        }
      }
    }
  }

  @Test
  @Tag("RES-160")
  void findPercentEncodesSlashesInStoreId() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      try (ScriptedHttpFixture fixture = new ScriptedHttpFixture(
          ScriptedHttpFixture.respond(200, "{\"ecommerce_customer\":{\"id\":2}}"))) {
        JsonNode customer;
        try (GistClient client = client(fixture.baseUrl())) {
          EcommerceCustomers customers = client.ecommerce().customers();
          customer = call(async, () -> customers.find("s/1", 2),
              () -> customers.findAsync("s/1", 2));
        }
        assertJsonEquals("{\"id\":2}", customer);
        assertRequest(fixture, "GET /ecommerce/stores/s%2F1/customers/2 HTTP/1.1", "", false);
      }
    }
  }

  @Test
  @Tag("RES-161")
  void findPercentEncodesSlashesInId() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      try (ScriptedHttpFixture fixture = new ScriptedHttpFixture(
          ScriptedHttpFixture.respond(200, "{\"ecommerce_customer\":{\"id\":\"c/2\"}}"))) {
        JsonNode customer;
        try (GistClient client = client(fixture.baseUrl())) {
          EcommerceCustomers customers = client.ecommerce().customers();
          customer = call(async, () -> customers.find(1, "c/2"),
              () -> customers.findAsync(1, "c/2"));
        }
        assertJsonEquals("{\"id\":\"c/2\"}", customer);
        assertRequest(fixture, "GET /ecommerce/stores/1/customers/c%2F2 HTTP/1.1", "", false);
      }
    }
  }

  @Test
  @Tag("RES-162")
  void createPostsAttributesAndUnwrapsEnvelope() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      try (ScriptedHttpFixture fixture = new ScriptedHttpFixture(
          ScriptedHttpFixture.respond(201,
              "{\"ecommerce_customer\":{\"id\":2,\"email_address\":\"a@example.com\"}}"))) {
        Map<String, Object> attrs = TestSupport.map("email_address", "a@example.com");
        JsonNode customer;
        try (GistClient client = client(fixture.baseUrl())) {
          EcommerceCustomers customers = client.ecommerce().customers();
          customer = call(async, () -> customers.create(1, attrs),
              () -> customers.createAsync(1, attrs));
        }
        assertJsonEquals("{\"id\":2,\"email_address\":\"a@example.com\"}", customer);
        assertRequest(fixture, "POST /ecommerce/stores/1/customers HTTP/1.1",
            "{\"email_address\":\"a@example.com\"}", true);
      }
    }
  }

  @Test
  @Tag("RES-163")
  void createRejectsNullAndDotStoreIdBeforeIo() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      try (ScriptedHttpFixture fixture = new ScriptedHttpFixture(
          ScriptedHttpFixture.respond(201, "{\"ecommerce_customer\":{\"id\":2}}"))) {
        Map<String, Object> attrs = TestSupport.map("email_address", "a@example.com");
        try (GistClient client = client(fixture.baseUrl())) {
          EcommerceCustomers customers = client.ecommerce().customers();
          assertLocalFailure(async, "store_id is required",
              () -> customers.create(null, attrs), () -> customers.createAsync(null, attrs));
          assertLocalFailure(async, "store_id is invalid",
              () -> customers.create(".", attrs), () -> customers.createAsync(".", attrs));
          assertNoRequests(fixture);
        }
      }
    }
  }

  @Test
  @Tag("RES-164")
  void createRaisesOnHttp200ErrorsBody() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      try (ScriptedHttpFixture fixture = new ScriptedHttpFixture(
          ScriptedHttpFixture.respond(200, "{\"errors\":[\"x\"]}"))) {
        Map<String, Object> attrs = TestSupport.map("email_address", "a@example.com");
        try (GistClient client = client(fixture.baseUrl())) {
          EcommerceCustomers customers = client.ecommerce().customers();
          assertUnprocessable(async,
              () -> customers.create(1, attrs), () -> customers.createAsync(1, attrs));
        }
        assertRequest(fixture, "POST /ecommerce/stores/1/customers HTTP/1.1",
            "{\"email_address\":\"a@example.com\"}", true);
      }
    }
  }

  @Test
  @Tag("RES-165")
  void updatePatchesAttributesAndUnwrapsEnvelope() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      try (ScriptedHttpFixture fixture = new ScriptedHttpFixture(
          ScriptedHttpFixture.respond(200,
              "{\"ecommerce_customer\":{\"id\":2,\"email_address\":\"b@example.com\"}}"))) {
        Map<String, Object> attrs = TestSupport.map("email_address", "b@example.com");
        JsonNode customer;
        try (GistClient client = client(fixture.baseUrl())) {
          EcommerceCustomers customers = client.ecommerce().customers();
          customer = call(async, () -> customers.update(1, 2, attrs),
              () -> customers.updateAsync(1, 2, attrs));
        }
        assertJsonEquals("{\"id\":2,\"email_address\":\"b@example.com\"}", customer);
        assertRequest(fixture, "PATCH /ecommerce/stores/1/customers/2 HTTP/1.1",
            "{\"email_address\":\"b@example.com\"}", true);
      }
    }
  }

  @Test
  @Tag("RES-166")
  void updateRejectsNullAndDotStoreIdOrIdBeforeIo() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      try (ScriptedHttpFixture fixture = new ScriptedHttpFixture(
          ScriptedHttpFixture.respond(200, "{\"ecommerce_customer\":{\"id\":2}}"))) {
        Map<String, Object> attrs = TestSupport.map("email_address", "b@example.com");
        try (GistClient client = client(fixture.baseUrl())) {
          EcommerceCustomers customers = client.ecommerce().customers();
          assertLocalFailure(async, "store_id is required",
              () -> customers.update(null, 2, attrs),
              () -> customers.updateAsync(null, 2, attrs));
          assertLocalFailure(async, "store_id is invalid",
              () -> customers.update(".", 2, attrs),
              () -> customers.updateAsync(".", 2, attrs));
          assertLocalFailure(async, "id is required",
              () -> customers.update(1, null, attrs),
              () -> customers.updateAsync(1, null, attrs));
          assertLocalFailure(async, "id is invalid",
              () -> customers.update(1, ".", attrs),
              () -> customers.updateAsync(1, ".", attrs));
          assertNoRequests(fixture);
        }
      }
    }
  }

  @Test
  void createPreservesNestedAddressesAndLiteralFieldsWithoutMutatingInput() throws Exception {
    String expectedBody = "{\"customer_id\":\"c-1\",\"email_address\":\"a@example.com\","
        + "\"billing_address\":{\"city\":\"Paris\",\"zip\":\"75001\"},"
        + "\"shipping_address\":{\"city\":\"Lyon\"},\"unknown_field\":[true,null],"
        + "\"explicit_null\":null}";
    for (boolean async : new boolean[] {false, true}) {
      Map<String, Object> billing = new LinkedHashMap<>();
      billing.put("city", "Paris");
      billing.put("zip", "75001");
      Map<String, Object> shipping = new LinkedHashMap<>();
      shipping.put("city", "Lyon");
      Map<String, Object> attrs = new LinkedHashMap<>();
      attrs.put("customer_id", "c-1");
      attrs.put("email_address", "a@example.com");
      attrs.put("billing_address", billing);
      attrs.put("shipping_address", shipping);
      attrs.put("unknown_field", Arrays.asList(true, null));
      attrs.put("explicit_null", null);
      JsonNode before = snapshot(attrs);
      try (ScriptedHttpFixture fixture = new ScriptedHttpFixture(
          ScriptedHttpFixture.respond(201, "{\"ecommerce_customer\":{\"id\":2}}"))) {
        JsonNode result;
        try (GistClient client = client(fixture.baseUrl())) {
          EcommerceCustomers customers = client.ecommerce().customers();
          result = call(async, () -> customers.create(1, attrs),
              () -> customers.createAsync(1, attrs));
        }
        assertJsonEquals("{\"id\":2}", result);
        assertRequest(fixture, "POST /ecommerce/stores/1/customers HTTP/1.1", expectedBody, true);
        assertEquals(before, snapshot(attrs));
      }
    }
  }

  @Test
  void createAndUpdateEncodeStoreAndCustomerIds() throws Exception {
    for (boolean async : new boolean[] {false, true}) {
      Map<String, Object> attrs = TestSupport.map("first_name", "Ada");
      try (ScriptedHttpFixture fixture = new ScriptedHttpFixture(
          ScriptedHttpFixture.respond(201, "{\"ecommerce_customer\":{\"id\":2}}"),
          ScriptedHttpFixture.respond(200, "{\"ecommerce_customer\":{\"id\":\"c/2\"}}"))) {
        try (GistClient client = client(fixture.baseUrl())) {
          EcommerceCustomers customers = client.ecommerce().customers();
          assertJsonEquals("{\"id\":2}",
              call(async, () -> customers.create("s/1", attrs),
                  () -> customers.createAsync("s/1", attrs)));
          assertJsonEquals("{\"id\":\"c/2\"}",
              call(async, () -> customers.update("s/1", "c/2", attrs),
                  () -> customers.updateAsync("s/1", "c/2", attrs)));
        }
        assertEquals(2, fixture.requests().size());
        String first = fixture.requests().get(0);
        String second = fixture.requests().get(1);
        assertTrue(first.startsWith(
            "POST /ecommerce/stores/s%2F1/customers HTTP/1.1"));
        assertTrue(second.startsWith(
            "PATCH /ecommerce/stores/s%2F1/customers/c%2F2 HTTP/1.1"));
      }
    }
  }
}
