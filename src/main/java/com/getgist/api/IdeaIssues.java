package com.getgist.api;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/**
 * Idea issue links, external provider search and issue linking or creation, with sync and
 * CompletableFuture operations. Every call returns the complete response preserving providers,
 * destinations and unknown keys.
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

  private static String issuesPath(Object ideaId) {
    return path("ideas", requireId(ideaId, "idea_id"), "issues");
  }
}
