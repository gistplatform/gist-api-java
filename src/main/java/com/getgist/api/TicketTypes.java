package com.getgist.api;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/** Ticket types resource: active or archived ticket type lists and lookups. */
public final class TicketTypes extends Resource {
  TicketTypes(Transport transport) {
    super(transport);
  }

  public Page list() {
    return list(null);
  }

  public Page list(Map<String, ?> query) {
    return listAt("/ticket_types", query, "ticket_types");
  }

  public CompletableFuture<Page> listAsync() {
    return listAsync(null);
  }

  public CompletableFuture<Page> listAsync(Map<String, ?> query) {
    return listAtAsync("/ticket_types", query, "ticket_types");
  }

  public JsonNode find(Object id) {
    return find(id, null);
  }

  public JsonNode find(Object id, Map<String, ?> query) {
    Object ticketTypeId = requireId(id);
    return httpGet(path("ticket_types", ticketTypeId), query, "ticket_type");
  }

  public CompletableFuture<JsonNode> findAsync(Object id) {
    return findAsync(id, null);
  }

  public CompletableFuture<JsonNode> findAsync(Object id, Map<String, ?> query) {
    return asyncCall(() -> httpGetAsync(
        path("ticket_types", requireId(id)), query, "ticket_type"));
  }
}
