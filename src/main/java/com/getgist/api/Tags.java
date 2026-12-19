package com.getgist.api;

import com.fasterxml.jackson.databind.JsonNode;
import java.lang.reflect.Array;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;

/** Tags resource operations for the Gist API. */
public final class Tags extends Resource {
  Tags(Transport transport) {
    super(transport);
  }

  public Page list() {
    return list(null);
  }

  public Page list(Map<String, ?> query) {
    return listAt("/tags", query, "tags");
  }

  public CompletableFuture<Page> listAsync() {
    return listAsync(null);
  }

  public CompletableFuture<Page> listAsync(Map<String, ?> query) {
    return asyncCall(() -> listAtAsync("/tags", query, "tags"));
  }

  public JsonNode create(Map<String, ?> attrs) {
    return httpPost("/tags", createBody(attrs), "tag");
  }

  public CompletableFuture<JsonNode> createAsync(Map<String, ?> attrs) {
    return asyncCall(() -> httpPostAsync("/tags", createBody(attrs), "tag"));
  }

  public JsonNode update(Object id, Map<String, ?> attrs) {
    Object tagId = requireId(id);
    return httpPost("/tags", updateBody(tagId, attrs), "tag");
  }

  public CompletableFuture<JsonNode> updateAsync(Object id, Map<String, ?> attrs) {
    return asyncCall(() -> {
      Object tagId = requireId(id);
      return httpPostAsync("/tags", updateBody(tagId, attrs), "tag");
    });
  }

  public JsonNode tagContacts(Map<String, ?> attrs) {
    return httpPost("/tags", contactsBody(attrs, false), "tag");
  }

  public CompletableFuture<JsonNode> tagContactsAsync(Map<String, ?> attrs) {
    return asyncCall(() -> httpPostAsync("/tags", contactsBody(attrs, false), "tag"));
  }

  public JsonNode untagContacts(Map<String, ?> attrs) {
    return httpPost("/tags", contactsBody(attrs, true), "tag");
  }

  public CompletableFuture<JsonNode> untagContactsAsync(Map<String, ?> attrs) {
    return asyncCall(() -> httpPostAsync("/tags", contactsBody(attrs, true), "tag"));
  }

  public JsonNode delete(Object id) {
    return httpDelete(path("tags", requireId(id)), "tag");
  }

  public CompletableFuture<JsonNode> deleteAsync(Object id) {
    return asyncCall(() -> httpDeleteAsync(path("tags", requireId(id)), "tag"));
  }

  private static Map<String, Object> createBody(Map<String, ?> attrs) {
    Object name = requireName(attrs);
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("name", name);
    return body;
  }

  private static Map<String, Object> updateBody(Object id, Map<String, ?> attrs) {
    Object name = requireName(attrs);
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("id", id);
    body.put("name", name);
    return body;
  }

  private static Map<String, Object> contactsBody(Map<String, ?> attrs, boolean untag) {
    Object name = requireName(attrs);
    List<?> contacts = requireContacts(attrs);
    Object rawId = attrs == null ? null : attrs.get("id");
    Object id = rawId == null ? null : requireId(rawId);
    Map<String, Object> body = new LinkedHashMap<>();
    body.put("name", name);
    if (untag) {
      List<Map<String, Object>> copies = new ArrayList<>(contacts.size());
      for (Object contact : contacts) {
        Map<String, Object> copy = attributes((Map<?, ?>) contact);
        copy.put("untag", true);
        copies.add(copy);
      }
      body.put("contacts", copies);
    } else {
      body.put("contacts", contacts);
    }
    if (id != null) {
      body.put("id", id);
    }
    return body;
  }

  private static Object requireName(Map<String, ?> attrs) {
    Object name = attrs == null ? null : attrs.get("name");
    if (name == null) {
      throw new IllegalArgumentException("name is required");
    }
    if (name instanceof String) {
      if (!TextScrubber.isUsableString((String) name)) {
        throw new IllegalArgumentException("name is required");
      }
    } else if (String.valueOf(name).trim().isEmpty()) {
      throw new IllegalArgumentException("name is required");
    }
    return name;
  }

  private static List<?> requireContacts(Map<String, ?> attrs) {
    Object value = attrs == null ? null : attrs.get("contacts");
    List<?> contacts;
    if (value instanceof List<?>) {
      contacts = (List<?>) value;
    } else if (value != null && value.getClass().isArray()) {
      int length = Array.getLength(value);
      List<Object> converted = new ArrayList<>(length);
      for (int i = 0; i < length; i++) {
        converted.add(Array.get(value, i));
      }
      contacts = converted;
    } else {
      throw new IllegalArgumentException("contacts must be a non-empty array");
    }
    if (contacts.isEmpty()) {
      throw new IllegalArgumentException("contacts must be a non-empty array");
    }
    for (Object contact : contacts) {
      if (!(contact instanceof Map<?, ?>)) {
        throw new IllegalArgumentException("each contact must be a map");
      }
    }
    return contacts;
  }
}
