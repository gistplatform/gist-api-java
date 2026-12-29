package com.getgist.api;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/**
 * Idea issue links, external provider search, linking or creation, sync toggling, provider
 * refresh, status events and unlinking, with sync and CompletableFuture operations. Every call
 * returns the complete response preserving providers, destinations and unknown keys.
 */
public final class IdeaIssues extends Resource {
  IdeaIssues(Transport transport) {
    super(transport);
  }

  public JsonNode list(Object ideaId) {
    return httpGet(issuesPath(ideaId), null, null, "issues");
  }

  public CompletableFuture<JsonNode> listAsync(Object ideaId) {
    return asyncCall(() -> httpGetAsync(issuesPath(ideaId), null, null, "issues"));
  }

  public JsonNode search(Object ideaId, Map<String, ?> attrs) {
    return httpPost(
        issuesPath(ideaId) + "/search", attributes(attrs), null, "issues");
  }

  public CompletableFuture<JsonNode> searchAsync(Object ideaId, Map<String, ?> attrs) {
    return asyncCall(() -> httpPostAsync(
        issuesPath(ideaId) + "/search", attributes(attrs), null, "issues"));
  }

  public JsonNode create(Object ideaId, Map<String, ?> attrs) {
    return httpPost(issuesPath(ideaId), attributes(attrs), null, "issues");
  }

  public CompletableFuture<JsonNode> createAsync(Object ideaId, Map<String, ?> attrs) {
    return asyncCall(() -> httpPostAsync(
        issuesPath(ideaId), attributes(attrs), null, "issues"));
  }

  public JsonNode update(Object ideaId, Object issueId, Map<String, ?> attrs) {
    return httpPatch(issuePath(ideaId, issueId), attributes(attrs), null, "issues");
  }

  public CompletableFuture<JsonNode> updateAsync(
      Object ideaId, Object issueId, Map<String, ?> attrs) {
    return asyncCall(() -> httpPatchAsync(
        issuePath(ideaId, issueId), attributes(attrs), null, "issues"));
  }

  public JsonNode refresh(Object ideaId, Object issueId) {
    return httpPost(issuePath(ideaId, issueId) + "/refresh", null, null, "issues");
  }

  public CompletableFuture<JsonNode> refreshAsync(Object ideaId, Object issueId) {
    return asyncCall(() -> httpPostAsync(
        issuePath(ideaId, issueId) + "/refresh", null, null, "issues"));
  }

  public JsonNode statusEvent(Object ideaId, Object issueId, Map<String, ?> attrs) {
    return httpPost(
        issuePath(ideaId, issueId) + "/status", attributes(attrs), null, "accepted");
  }

  public CompletableFuture<JsonNode> statusEventAsync(
      Object ideaId, Object issueId, Map<String, ?> attrs) {
    return asyncCall(() -> httpPostAsync(
        issuePath(ideaId, issueId) + "/status", attributes(attrs), null, "accepted"));
  }

  public JsonNode unlink(Object ideaId, Object issueId, Map<String, ?> attrs) {
    return httpDelete(issuePath(ideaId, issueId), null, attributes(attrs), null, "issues");
  }

  public CompletableFuture<JsonNode> unlinkAsync(
      Object ideaId, Object issueId, Map<String, ?> attrs) {
    return asyncCall(() -> httpDeleteAsync(
        issuePath(ideaId, issueId), null, attributes(attrs), null, "issues"));
  }

  private static String issuesPath(Object ideaId) {
    return path("ideas", requireId(ideaId, "idea_id"), "issues");
  }

  private static String issuePath(Object ideaId, Object issueId) {
    return path(
        "ideas", requireId(ideaId, "idea_id"), "issues", requireId(issueId, "issue_id"));
  }
}
