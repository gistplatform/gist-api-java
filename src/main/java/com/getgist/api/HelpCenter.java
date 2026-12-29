package com.getgist.api;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/** Help center resource with literal wire attributes, sync and CompletableFuture operations. */
public final class HelpCenter extends Resource {
  HelpCenter(Transport transport) {
    super(transport);
  }

  public Page contents() {
    return listAt("/help_center/contents", null, "items");
  }

  public Page contents(Map<String, ?> query) {
    return listAt("/help_center/contents", query, "items");
  }

  public CompletableFuture<Page> contentsAsync() {
    return listAtAsync("/help_center/contents", null, "items");
  }

  public CompletableFuture<Page> contentsAsync(Map<String, ?> query) {
    return listAtAsync("/help_center/contents", query, "items");
  }

  public JsonNode updateContents(Map<String, ?> attrs) {
    return httpPatch("/help_center/contents", attributes(attrs), null, "success");
  }

  public CompletableFuture<JsonNode> updateContentsAsync(Map<String, ?> attrs) {
    return asyncCall(
        () -> httpPatchAsync("/help_center/contents", attributes(attrs), null, "success"));
  }
}
