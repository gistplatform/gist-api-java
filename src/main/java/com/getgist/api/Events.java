package com.getgist.api;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/** Events resource operations for the Gist API. */
public final class Events extends Resource {
  Events(Transport transport) {
    super(transport);
  }

  public Page list() {
    return list(null);
  }

  public Page list(Map<String, ?> query) {
    return listAt("/events", query, "events");
  }

  public CompletableFuture<Page> listAsync() {
    return listAsync(null);
  }

  public CompletableFuture<Page> listAsync(Map<String, ?> query) {
    return asyncCall(() -> listAtAsync("/events", query, "events"));
  }

  public JsonNode track(Map<String, ?> attrs) {
    return httpPost("/events", attributes(attrs), "event");
  }

  public CompletableFuture<JsonNode> trackAsync(Map<String, ?> attrs) {
    return asyncCall(() -> httpPostAsync("/events", attributes(attrs), "event"));
  }
}
