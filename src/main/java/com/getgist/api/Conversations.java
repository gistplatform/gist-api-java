package com.getgist.api;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/**
 * Conversations resource: list/search paging, lifecycle, ticket conversion, messages, assignment,
 * priority and tags.
 */
public final class Conversations extends Resource {
  Conversations(Transport transport) {
    super(transport);
  }

  public Page list() {
    return list(null);
  }

  public Page list(Map<String, ?> query) {
    return listAt("/conversations", query, "conversations");
  }

  public CompletableFuture<Page> listAsync() {
    return listAsync(null);
  }

  public CompletableFuture<Page> listAsync(Map<String, ?> query) {
    return listAtAsync("/conversations", query, "conversations");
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
    return postListAt(
        "/conversations/search", params, searchBody(filterQuery), "conversations");
  }

  public CompletableFuture<Page> searchAsync(Object filterQuery, Map<String, ?> params) {
    return postListAtAsync(
        "/conversations/search", params, searchBody(filterQuery), "conversations");
  }

  public JsonNode find(Object id) {
    return httpGet(path("conversations", requireId(id)), "conversation");
  }

  public CompletableFuture<JsonNode> findAsync(Object id) {
    return asyncCall(() -> httpGetAsync(path("conversations", requireId(id)), "conversation"));
  }

  public JsonNode create(Map<String, ?> attrs) {
    return httpPost("/conversations", attributes(attrs), "conversation");
  }

  public CompletableFuture<JsonNode> createAsync(Map<String, ?> attrs) {
    return asyncCall(() -> httpPostAsync("/conversations", attributes(attrs), "conversation"));
  }

  public JsonNode convertToTicket(Object conversationId, Map<String, ?> attrs) {
    return httpPost(
        path("conversations", requireId(conversationId, "conversation_id"), "convert"),
        attributes(attrs),
        "ticket");
  }

  public CompletableFuture<JsonNode> convertToTicketAsync(
      Object conversationId, Map<String, ?> attrs) {
    return asyncCall(() -> httpPostAsync(
        path("conversations", requireId(conversationId, "conversation_id"), "convert"),
        attributes(attrs),
        "ticket"));
  }

  public JsonNode update(Object id, Map<String, ?> attrs) {
    return httpPatch(path("conversations", requireId(id)), attributes(attrs), "conversation");
  }

  public CompletableFuture<JsonNode> updateAsync(Object id, Map<String, ?> attrs) {
    return asyncCall(() -> httpPatchAsync(
        path("conversations", requireId(id)), attributes(attrs), "conversation"));
  }

  public JsonNode delete(Object id) {
    return httpDelete(path("conversations", requireId(id)), "conversation");
  }

  public CompletableFuture<JsonNode> deleteAsync(Object id) {
    return asyncCall(() -> httpDeleteAsync(path("conversations", requireId(id)), "conversation"));
  }

  public Page messages(Object id) {
    return messages(id, null);
  }

  public Page messages(Object id, Map<String, ?> query) {
    return listAt(path("conversations", requireId(id), "messages"), query, "messages");
  }

  public CompletableFuture<Page> messagesAsync(Object id) {
    return messagesAsync(id, null);
  }

  public CompletableFuture<Page> messagesAsync(Object id, Map<String, ?> query) {
    return asyncCall(() -> listAtAsync(
        path("conversations", requireId(id), "messages"), query, "messages"));
  }

  public JsonNode reply(Object id, Map<String, ?> attrs) {
    return httpPost(
        path("conversations", requireId(id), "messages"), attributes(attrs), "message");
  }

  public CompletableFuture<JsonNode> replyAsync(Object id, Map<String, ?> attrs) {
    return asyncCall(() -> httpPostAsync(
        path("conversations", requireId(id), "messages"), attributes(attrs), "message"));
  }

  public JsonNode assign(Object id, Map<String, ?> attrs) {
    return httpPatch(
        path("conversations", requireId(id), "assign"), attributes(attrs), "conversation");
  }

  public CompletableFuture<JsonNode> assignAsync(Object id, Map<String, ?> attrs) {
    return asyncCall(() -> httpPatchAsync(
        path("conversations", requireId(id), "assign"), attributes(attrs), "conversation"));
  }

  public JsonNode unassign(Object id, Map<String, ?> attrs) {
    return httpPatch(
        path("conversations", requireId(id), "assign"),
        mergeForced(attrs, "assignee_id", null),
        "conversation");
  }

  public CompletableFuture<JsonNode> unassignAsync(Object id, Map<String, ?> attrs) {
    return asyncCall(() -> httpPatchAsync(
        path("conversations", requireId(id), "assign"),
        mergeForced(attrs, "assignee_id", null),
        "conversation"));
  }

  public JsonNode prioritize(Object id, Map<String, ?> attrs) {
    return httpPatch(
        path("conversations", requireId(id), "priority"), attributes(attrs), "conversation");
  }

  public CompletableFuture<JsonNode> prioritizeAsync(Object id, Map<String, ?> attrs) {
    return asyncCall(() -> httpPatchAsync(
        path("conversations", requireId(id), "priority"), attributes(attrs), "conversation"));
  }

  public JsonNode counts() {
    return httpGet("/conversations/count", "conversation_count");
  }

  public CompletableFuture<JsonNode> countsAsync() {
    return asyncCall(() -> httpGetAsync("/conversations/count", "conversation_count"));
  }

  public JsonNode teamCounts() {
    return httpGet("/conversations/count/teams", "conversation_count");
  }

  public CompletableFuture<JsonNode> teamCountsAsync() {
    return asyncCall(() -> httpGetAsync("/conversations/count/teams", "conversation_count"));
  }

  public JsonNode teammateCounts() {
    return httpGet("/conversations/count/teammates", "conversation_count");
  }

  public CompletableFuture<JsonNode> teammateCountsAsync() {
    return asyncCall(() -> httpGetAsync("/conversations/count/teammates", "conversation_count"));
  }

  public JsonNode tag(Object id, Map<String, ?> attrs) {
    return httpPost(path("conversations", requireId(id), "tags"), attributes(attrs), "conversation");
  }

  public CompletableFuture<JsonNode> tagAsync(Object id, Map<String, ?> attrs) {
    return asyncCall(() -> httpPostAsync(
        path("conversations", requireId(id), "tags"), attributes(attrs), "conversation"));
  }

  public JsonNode untag(Object id, Map<String, ?> attrs) {
    return httpDelete(
        path("conversations", requireId(id), "tags"),
        null,
        attributes(attrs),
        "conversation");
  }

  public CompletableFuture<JsonNode> untagAsync(Object id, Map<String, ?> attrs) {
    return asyncCall(() -> httpDeleteAsync(
        path("conversations", requireId(id), "tags"),
        null,
        attributes(attrs),
        "conversation"));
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
