package com.getgist.api;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/** NewsItems resource nested under news_centers with parent-first positional ID validation. */
public final class NewsItems extends Resource {
  NewsItems(Transport transport) {
    super(transport);
  }

  public Page list(Object newsCenterId) {
    return list(newsCenterId, null);
  }

  public Page list(Object newsCenterId, Map<String, ?> query) {
    return listAt(newsItemsPath(newsCenterId), query, "news_items");
  }

  public CompletableFuture<Page> listAsync(Object newsCenterId) {
    return listAsync(newsCenterId, null);
  }

  public CompletableFuture<Page> listAsync(Object newsCenterId, Map<String, ?> query) {
    return asyncCall(() -> listAtAsync(newsItemsPath(newsCenterId), query, "news_items"));
  }

  public JsonNode find(Object newsCenterId, Object id) {
    return httpGet(newsItemPath(newsCenterId, id), "news_item");
  }

  public CompletableFuture<JsonNode> findAsync(Object newsCenterId, Object id) {
    return asyncCall(() -> httpGetAsync(newsItemPath(newsCenterId, id), "news_item"));
  }

  public JsonNode create(Object newsCenterId, Map<String, ?> attrs) {
    return httpPost(newsItemsPath(newsCenterId), attributes(attrs), "news_item");
  }

  public CompletableFuture<JsonNode> createAsync(
      Object newsCenterId, Map<String, ?> attrs) {
    return asyncCall(
        () -> httpPostAsync(newsItemsPath(newsCenterId), attributes(attrs), "news_item"));
  }

  public JsonNode update(Object newsCenterId, Object id, Map<String, ?> attrs) {
    return httpPatch(newsItemPath(newsCenterId, id), attributes(attrs), "news_item");
  }

  public CompletableFuture<JsonNode> updateAsync(
      Object newsCenterId, Object id, Map<String, ?> attrs) {
    return asyncCall(
        () -> httpPatchAsync(newsItemPath(newsCenterId, id), attributes(attrs), "news_item"));
  }

  public JsonNode delete(Object newsCenterId, Object id) {
    return httpDelete(newsItemPath(newsCenterId, id), null, null, null, "message");
  }

  public CompletableFuture<JsonNode> deleteAsync(Object newsCenterId, Object id) {
    return asyncCall(
        () -> httpDeleteAsync(newsItemPath(newsCenterId, id), null, null, null, "message"));
  }

  public JsonNode shippingPreview(Object newsCenterId, Map<String, ?> attrs) {
    return httpPost(
        shippingPreviewPath(newsCenterId), shippingPreviewAttributes(attrs), "preview");
  }

  public CompletableFuture<JsonNode> shippingPreviewAsync(
      Object newsCenterId, Map<String, ?> attrs) {
    return asyncCall(() -> httpPostAsync(
        shippingPreviewPath(newsCenterId), shippingPreviewAttributes(attrs), "preview"));
  }

  private static String shippingPreviewPath(Object newsCenterId) {
    return newsItemsPath(newsCenterId) + "/shipping_preview";
  }

  private static Map<String, Object> shippingPreviewAttributes(Map<String, ?> attrs) {
    Map<String, Object> body = attributes(attrs);
    if (body.containsKey("shipping_review")) {
      throw new IllegalArgumentException("shipping_review is not accepted");
    }
    return body;
  }

  private static String newsItemsPath(Object newsCenterId) {
    return path("news_centers", requireId(newsCenterId, "news_center_id"), "news_items");
  }

  private static String newsItemPath(Object newsCenterId, Object id) {
    Object parent = requireId(newsCenterId, "news_center_id");
    Object child = requireId(id);
    return path("news_centers", parent, "news_items", child);
  }
}
