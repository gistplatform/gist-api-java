package com.getgist.api;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/** CompanyProperties resource: unpaginated list and create. */
public final class CompanyProperties extends Resource {
  CompanyProperties(Transport transport) {
    super(transport);
  }

  public Page list() {
    return listAt("/company_properties", null, "company_properties");
  }

  public CompletableFuture<Page> listAsync() {
    return listAtAsync("/company_properties", null, "company_properties");
  }

  public JsonNode create(Map<String, ?> attrs) {
    return httpPost("/company_properties", attributes(attrs), "company_property");
  }

  public CompletableFuture<JsonNode> createAsync(Map<String, ?> attrs) {
    return asyncCall(() -> httpPostAsync(
        "/company_properties", attributes(attrs), "company_property"));
  }
}
