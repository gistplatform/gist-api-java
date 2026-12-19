package com.getgist.api;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/** Stages resource: pipeline-scoped list, CRUD and async parity. */
public final class Stages extends Resource {
  Stages(Transport transport) {
    super(transport);
  }

  public Page list(Object pipelineId) {
    return listAt(stagesPath(pipelineId), null, "stages");
  }

  public CompletableFuture<Page> listAsync(Object pipelineId) {
    return asyncCall(() -> listAtAsync(stagesPath(pipelineId), null, "stages"));
  }

  public JsonNode find(Object pipelineId, Object id) {
    return httpGet(stagePath(pipelineId, id), "stage");
  }

  public CompletableFuture<JsonNode> findAsync(Object pipelineId, Object id) {
    return asyncCall(() -> httpGetAsync(stagePath(pipelineId, id), "stage"));
  }

  public JsonNode create(Object pipelineId, Map<String, ?> attrs) {
    return httpPost(stagesPath(pipelineId), attributes(attrs), "stage");
  }

  public CompletableFuture<JsonNode> createAsync(Object pipelineId, Map<String, ?> attrs) {
    return asyncCall(() -> httpPostAsync(
        stagesPath(pipelineId), attributes(attrs), "stage"));
  }

  public JsonNode update(Object pipelineId, Object id, Map<String, ?> attrs) {
    return httpPatch(stagePath(pipelineId, id), attributes(attrs), "stage");
  }

  public CompletableFuture<JsonNode> updateAsync(
      Object pipelineId, Object id, Map<String, ?> attrs) {
    return asyncCall(() -> httpPatchAsync(
        stagePath(pipelineId, id), attributes(attrs), "stage"));
  }

  public JsonNode delete(Object pipelineId, Object id) {
    return httpDelete(stagePath(pipelineId, id), "stage");
  }

  public CompletableFuture<JsonNode> deleteAsync(Object pipelineId, Object id) {
    return asyncCall(() -> httpDeleteAsync(stagePath(pipelineId, id), "stage"));
  }

  private String stagesPath(Object pipelineId) {
    return path("pipelines", requireId(pipelineId, "pipeline_id"), "stages");
  }

  private String stagePath(Object pipelineId, Object id) {
    return path(
        "pipelines", requireId(pipelineId, "pipeline_id"), "stages", requireId(id));
  }
}
