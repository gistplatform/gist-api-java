package com.getgist.api;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/** Contacts resource operations for the Gist API. */
public final class Contacts extends Resource {
  Contacts(Transport transport) {
    super(transport);
  }

  public Page list() {
    return list(null);
  }

  public Page list(Map<String, ?> query) {
    return listAt("/contacts", query, "contacts");
  }

  public CompletableFuture<Page> listAsync() {
    return listAsync(null);
  }

  public CompletableFuture<Page> listAsync(Map<String, ?> query) {
    return asyncCall(() -> listAtAsync("/contacts", query, "contacts"));
  }

  public JsonNode find(Object id) {
    return httpGet(path("contacts", requireId(id)), "contact");
  }

  public CompletableFuture<JsonNode> findAsync(Object id) {
    return asyncCall(() -> httpGetAsync(path("contacts", requireId(id)), "contact"));
  }

  public JsonNode findBy(Map<String, ?> lookup) {
    return httpGet("/contacts", identifierQuery(lookup), "contact");
  }

  public CompletableFuture<JsonNode> findByAsync(Map<String, ?> lookup) {
    return asyncCall(() -> httpGetAsync("/contacts", identifierQuery(lookup), "contact"));
  }

  public JsonNode create(Map<String, ?> attrs) {
    return httpPost("/contacts", attributes(attrs), "contact");
  }

  public CompletableFuture<JsonNode> createAsync(Map<String, ?> attrs) {
    return asyncCall(() -> httpPostAsync("/contacts", attributes(attrs), "contact"));
  }

  public JsonNode delete(Object id) {
    return httpDelete(path("contacts", requireId(id)), "contact");
  }

  public CompletableFuture<JsonNode> deleteAsync(Object id) {
    return asyncCall(() -> httpDeleteAsync(path("contacts", requireId(id)), "contact"));
  }

  public JsonNode deleteBy(Map<String, ?> lookup) {
    return httpDelete("/contacts", identifierQuery(lookup), "contact");
  }

  public CompletableFuture<JsonNode> deleteByAsync(Map<String, ?> lookup) {
    return asyncCall(() -> httpDeleteAsync(
        "/contacts", identifierQuery(lookup), "contact"));
  }

  public JsonNode batchCreate(Map<String, ?> attrs) {
    return httpPost("/contacts/batch", batchBody(attrs), null, "batch_id");
  }

  public CompletableFuture<JsonNode> batchCreateAsync(Map<String, ?> attrs) {
    return asyncCall(() -> httpPostAsync(
        "/contacts/batch", batchBody(attrs), null, "batch_id"));
  }

  public JsonNode batchStatus(Object batchId) {
    return httpGet(
        path("contacts", "batch", requireId(batchId, "batch_id")), null, null, null);
  }

  public CompletableFuture<JsonNode> batchStatusAsync(Object batchId) {
    return asyncCall(() -> httpGetAsync(
        path("contacts", "batch", requireId(batchId, "batch_id")), null, null, null));
  }

  public Page companies(Object contactId) {
    Object contact = requireId(contactId, "contact_id");
    return listAt(path("contacts", contact, "companies"), null, "companies");
  }

  public CompletableFuture<Page> companiesAsync(Object contactId) {
    return asyncCall(() -> listAtAsync(
        path("contacts", requireId(contactId, "contact_id"), "companies"),
        null,
        "companies"));
  }

  public JsonNode addCompany(Object contactId, Map<String, ?> attrs) {
    Object contact = requireId(contactId, "contact_id");
    return httpPost(path("contacts", contact, "companies"), attributes(attrs), "company");
  }

  public CompletableFuture<JsonNode> addCompanyAsync(
      Object contactId, Map<String, ?> attrs) {
    return asyncCall(() -> {
      Object contact = requireId(contactId, "contact_id");
      return httpPostAsync(
          path("contacts", contact, "companies"), attributes(attrs), "company");
    });
  }

  public JsonNode removeCompany(Object contactId, Object companyId) {
    Object contact = requireId(contactId, "contact_id");
    Object company = requireId(companyId, "company_id");
    return httpDelete(path("contacts", contact, "companies", company), "company");
  }

  public CompletableFuture<JsonNode> removeCompanyAsync(Object contactId, Object companyId) {
    return asyncCall(() -> {
      Object contact = requireId(contactId, "contact_id");
      Object company = requireId(companyId, "company_id");
      return httpDeleteAsync(
          path("contacts", contact, "companies", company), "company");
    });
  }

  private static Map<String, Object> identifierQuery(Map<String, ?> lookup) {
    return requireExactlyOne(lookup, "email", "user_id");
  }

  private static Map<String, Object> batchBody(Map<String, ?> attrs) {
    Object contacts = attrs == null ? null : attrs.get("contacts");
    if (!(contacts instanceof List<?>)
        && (contacts == null || !contacts.getClass().isArray())) {
      throw new IllegalArgumentException("contacts must be an array");
    }
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("contacts", contacts);
    return body;
  }
}
