package com.getgist.api;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/** Tickets resource: paginated ticket list, ticket search, lookup, creation and updates. */
public final class Tickets extends Resource {
  Tickets(Transport transport) {
    super(transport);
  }

  public Page list() {
    return list(null);
  }

  public Page list(Map<String, ?> query) {
    return listAt("/tickets", query, "tickets");
  }

  public CompletableFuture<Page> listAsync() {
    return listAsync(null);
  }

  public CompletableFuture<Page> listAsync(Map<String, ?> query) {
    return listAtAsync("/tickets", query, "tickets");
  }

  public Page search() {
    return search((Object) null, null);
  }

  public CompletableFuture<Page> searchAsync() {
    return searchAsync((Object) null, null);
  }

  public Page search(Object filterQuery) {
    return search(filterQuery, null);
  }

  public CompletableFuture<Page> searchAsync(Object filterQuery) {
    return searchAsync(filterQuery, null);
  }

  public Page search(Map<String, ?> params) {
    return search((Object) null, params);
  }

  public CompletableFuture<Page> searchAsync(Map<String, ?> params) {
    return searchAsync((Object) null, params);
  }

  public Page search(Object filterQuery, Map<String, ?> params) {
    return postListAt("/tickets/search", params, searchBody(filterQuery), "tickets");
  }

  public CompletableFuture<Page> searchAsync(Object filterQuery, Map<String, ?> params) {
    return postListAtAsync(
        "/tickets/search", params, searchBody(filterQuery), "tickets");
  }

  public JsonNode find(Object id) {
    return httpGet(path("tickets", requireId(id)), "ticket");
  }

  public CompletableFuture<JsonNode> findAsync(Object id) {
    return asyncCall(() -> httpGetAsync(path("tickets", requireId(id)), "ticket"));
  }

  public JsonNode create(Map<String, ?> attrs) {
    return httpPost("/tickets", attributes(attrs), "ticket");
  }

  public CompletableFuture<JsonNode> createAsync(Map<String, ?> attrs) {
    return asyncCall(() -> httpPostAsync("/tickets", attributes(attrs), "ticket"));
  }

  public JsonNode update(Object id, Map<String, ?> attrs) {
    return httpPatch(path("tickets", requireId(id)), attributes(attrs), "ticket");
  }

  public CompletableFuture<JsonNode> updateAsync(Object id, Map<String, ?> attrs) {
    return asyncCall(() -> httpPatchAsync(
        path("tickets", requireId(id)), attributes(attrs), "ticket"));
  }

  public Page messages(Object ticketId) {
    return messages(ticketId, null);
  }

  public Page messages(Object ticketId, Map<String, ?> query) {
    return listAt(messagesPath(ticketId), query, "messages");
  }

  public CompletableFuture<Page> messagesAsync(Object ticketId) {
    return messagesAsync(ticketId, null);
  }

  public CompletableFuture<Page> messagesAsync(Object ticketId, Map<String, ?> query) {
    return asyncCall(() -> listAtAsync(messagesPath(ticketId), query, "messages"));
  }

  public JsonNode addNote(Object ticketId, Map<String, ?> attrs) {
    return httpPost(messagesPath(ticketId), attributes(attrs), "message");
  }

  public CompletableFuture<JsonNode> addNoteAsync(Object ticketId, Map<String, ?> attrs) {
    return asyncCall(() -> httpPostAsync(
        messagesPath(ticketId), attributes(attrs), "message"));
  }

  public JsonNode assign(Object ticketId, Map<String, ?> attrs) {
    return httpPatch(
        path("tickets", requireId(ticketId, "ticket_id"), "assign"),
        attributes(attrs),
        "ticket");
  }

  public CompletableFuture<JsonNode> assignAsync(Object ticketId, Map<String, ?> attrs) {
    return asyncCall(() -> httpPatchAsync(
        path("tickets", requireId(ticketId, "ticket_id"), "assign"),
        attributes(attrs),
        "ticket"));
  }

  public JsonNode changeStatus(Object ticketId, Map<String, ?> attrs) {
    return httpPatch(
        path("tickets", requireId(ticketId, "ticket_id"), "status"),
        attributes(attrs),
        "ticket");
  }

  public CompletableFuture<JsonNode> changeStatusAsync(
      Object ticketId, Map<String, ?> attrs) {
    return asyncCall(() -> httpPatchAsync(
        path("tickets", requireId(ticketId, "ticket_id"), "status"),
        attributes(attrs),
        "ticket"));
  }

  public JsonNode link(Object ticketId, Map<String, ?> attrs) {
    return httpPost(
        path("tickets", requireId(ticketId, "ticket_id"), "link"),
        attributes(attrs),
        "ticket");
  }

  public CompletableFuture<JsonNode> linkAsync(Object ticketId, Map<String, ?> attrs) {
    return asyncCall(() -> httpPostAsync(
        path("tickets", requireId(ticketId, "ticket_id"), "link"),
        attributes(attrs),
        "ticket"));
  }

  public JsonNode unlink(Object ticketId, Map<String, ?> attrs) {
    return httpDelete(
        path("tickets", requireId(ticketId, "ticket_id"), "link"),
        null,
        attributes(attrs),
        "ticket");
  }

  public CompletableFuture<JsonNode> unlinkAsync(Object ticketId, Map<String, ?> attrs) {
    return asyncCall(() -> httpDeleteAsync(
        path("tickets", requireId(ticketId, "ticket_id"), "link"),
        null,
        attributes(attrs),
        "ticket"));
  }

  public JsonNode share(Object ticketId) {
    return share(ticketId, null);
  }

  public JsonNode share(Object ticketId, Map<String, ?> attrs) {
    return httpPost(
        path("tickets", requireId(ticketId, "ticket_id"), "share"),
        attributes(attrs),
        "ticket");
  }

  public CompletableFuture<JsonNode> shareAsync(Object ticketId) {
    return shareAsync(ticketId, null);
  }

  public CompletableFuture<JsonNode> shareAsync(Object ticketId, Map<String, ?> attrs) {
    return asyncCall(() -> httpPostAsync(
        path("tickets", requireId(ticketId, "ticket_id"), "share"),
        attributes(attrs),
        "ticket"));
  }

  public JsonNode delete(Object id) {
    return delete(id, null);
  }

  public JsonNode delete(Object id, Map<String, ?> attrs) {
    Object checked = requireId(id);
    Map<String, Object> body = attributes(attrs);
    return httpDelete(
        path("tickets", checked), null, body.isEmpty() ? null : body, "ticket");
  }

  public CompletableFuture<JsonNode> deleteAsync(Object id) {
    return deleteAsync(id, null);
  }

  public CompletableFuture<JsonNode> deleteAsync(Object id, Map<String, ?> attrs) {
    return asyncCall(() -> {
      Object checked = requireId(id);
      Map<String, Object> body = attributes(attrs);
      return httpDeleteAsync(
          path("tickets", checked), null, body.isEmpty() ? null : body, "ticket");
    });
  }

  private static String messagesPath(Object ticketId) {
    return path("tickets", requireId(ticketId, "ticket_id"), "messages");
  }

  private static Map<String, Object> searchBody(Object filterQuery) {
    Object filter = filterQuery == null
        || (filterQuery instanceof JsonNode && ((JsonNode) filterQuery).isNull())
        ? Collections.emptyList()
        : filterQuery;
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("filter_query", filter);
    return body;
  }
}
