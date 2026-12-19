package com.getgist.api;

import static com.github.tomakehurst.wiremock.client.WireMock.aResponse;
import static com.github.tomakehurst.wiremock.client.WireMock.equalTo;
import static com.github.tomakehurst.wiremock.client.WireMock.get;
import static com.github.tomakehurst.wiremock.client.WireMock.getRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.post;
import static com.github.tomakehurst.wiremock.client.WireMock.postRequestedFor;
import static com.github.tomakehurst.wiremock.client.WireMock.urlEqualTo;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.fasterxml.jackson.databind.JsonNode;
import com.github.tomakehurst.wiremock.WireMockServer;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;

/** CompanyProperties resource: unpaginated list, create wire and async parity. */
@ExtendWith(ExecutedCaseTracker.class)
class CompanyPropertiesTest {
  private static WireMockServer server;

  @BeforeAll
  static void startServer() {
    server = TestSupport.startServer();
  }

  @AfterAll
  static void stopServer() {
    if (server != null) {
      server.stop();
    }
  }

  @BeforeEach
  void reset() {
    server.resetAll();
  }

  private static GistClient client() {
    return client(0, new TestSupport.RecordingPause());
  }

  private static GistClient client(int maxRetries, TestSupport.RecordingPause pause) {
    return TestSupport.clientBuilder(server.baseUrl(), maxRetries, pause).build();
  }

  private static <T> T await(CompletableFuture<T> future) throws Exception {
    return future.get(5, TimeUnit.SECONDS);
  }

  private static Throwable asyncFailure(CompletableFuture<?> future) throws Exception {
    try {
      future.get(5, TimeUnit.SECONDS);
      throw new AssertionError("Expected async failure");
    } catch (ExecutionException e) {
      return e.getCause();
    }
  }

  @Test
  @Tag("RES-064")
  void listRequestsPropertiesAndReturnsPage() throws Exception {
    server.stubFor(get(urlEqualTo("/company_properties"))
        .willReturn(aResponse().withStatus(200).withBody(
            "{\"company_properties\":[{\"id\":1,\"name\":\"Industry\"}],\"pages\":{}}")));
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        Page page = async
            ? await(client.companyProperties().listAsync())
            : client.companyProperties().list();
        assertEquals(1, page.size());
        assertEquals(1, page.get(0).get("id").asInt());
        assertEquals("Industry", page.get(0).get("name").asText());
        assertTrue(page.pages().isObject());
        assertEquals(0, page.pages().size());
        assertFalse(page.hasNextPage());
      }
    }
    server.verify(2, getRequestedFor(urlEqualTo("/company_properties")));
  }

  @Test
  @Tag("RES-065")
  void createPostsAttributesAndUnwrapsCompanyPropertyEnvelope() throws Exception {
    server.stubFor(post(urlEqualTo("/company_properties"))
        .willReturn(aResponse().withStatus(201)
            .withBody("{\"company_property\":{\"id\":9,\"name\":\"Industry\"}}")));
    Map<String, Object> attrs = TestSupport.map("name", "Industry");
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        JsonNode property = async
            ? await(client.companyProperties().createAsync(attrs))
            : client.companyProperties().create(attrs);
        assertEquals(9, property.get("id").asInt());
        assertEquals("Industry", property.get("name").asText());
        assertFalse(property.has("company_property"));
      }
    }
    assertEquals(TestSupport.map("name", "Industry"), attrs);
    server.verify(2, postRequestedFor(urlEqualTo("/company_properties"))
        .withRequestBody(equalTo("{\"name\":\"Industry\"}"))
        .withHeader("Content-Type", equalTo("application/json")));
  }

  @Test
  @Tag("RES-066")
  void createSendsSameBodyForPositionalStringKeyedMap() throws Exception {
    server.stubFor(post(urlEqualTo("/company_properties"))
        .willReturn(aResponse().withStatus(201)
            .withBody("{\"company_property\":{\"id\":9,\"name\":\"Industry\"}}")));
    Map<String, Object> attrs = new LinkedHashMap<>();
    attrs.put("name", "Industry");
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        JsonNode property = async
            ? await(client.companyProperties().createAsync(attrs))
            : client.companyProperties().create(attrs);
        assertEquals(9, property.get("id").asInt());
        assertEquals("Industry", property.get("name").asText());
      }
    }
    server.verify(2, postRequestedFor(urlEqualTo("/company_properties"))
        .withRequestBody(equalTo("{\"name\":\"Industry\"}"))
        .withHeader("Content-Type", equalTo("application/json")));
  }

  @Test
  @Tag("RES-067")
  void createRaisesOnHttp200ErrorsBody() throws Exception {
    server.stubFor(post(urlEqualTo("/company_properties"))
        .willReturn(aResponse().withStatus(200).withBody("{\"errors\":[\"x\"]}")));
    TestSupport.RecordingPause pause = new TestSupport.RecordingPause();
    try (GistClient client = client(2, pause)) {
      for (boolean async : new boolean[] {false, true}) {
        if (!async) {
          UnprocessableEntityError error = assertThrows(
              UnprocessableEntityError.class,
              () -> client.companyProperties().create(TestSupport.map("name", "Industry")));
          assertEquals(Integer.valueOf(200), error.getStatus());
          assertEquals("x", error.getMessage());
        } else {
          Throwable failure = asyncFailure(client.companyProperties()
              .createAsync(TestSupport.map("name", "Industry")));
          UnprocessableEntityError error =
              assertInstanceOf(UnprocessableEntityError.class, failure);
          assertEquals(Integer.valueOf(200), error.getStatus());
          assertEquals("x", error.getMessage());
        }
      }
    }
    assertTrue(pause.delays.isEmpty());
    server.verify(2, postRequestedFor(urlEqualTo("/company_properties")));
  }

  @Test
  void createPreservesCallerInputAndLiteralWireValues() throws Exception {
    server.stubFor(post(urlEqualTo("/company_properties"))
        .willReturn(aResponse().withStatus(201)
            .withBody("{\"company_property\":{\"id\":9,\"name\":\"Industry\"}}")));
    Map<String, Object> attrs = new LinkedHashMap<>();
    attrs.put("name", "Industry");
    attrs.put("data_type", "string");
    attrs.put("description", null);
    Map<String, Object> expected = new LinkedHashMap<>(attrs);
    try (GistClient client = client()) {
      for (boolean async : new boolean[] {false, true}) {
        JsonNode property = async
            ? await(client.companyProperties().createAsync(attrs))
            : client.companyProperties().create(attrs);
        assertEquals(9, property.get("id").asInt());
      }
    }
    assertEquals(expected, attrs);
    assertTrue(attrs.containsKey("description"));
    server.verify(2, postRequestedFor(urlEqualTo("/company_properties"))
        .withRequestBody(equalTo(
            "{\"name\":\"Industry\",\"data_type\":\"string\",\"description\":null}"))
        .withHeader("Content-Type", equalTo("application/json")));
  }
}
