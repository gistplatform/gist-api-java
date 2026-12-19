package com.getgist.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

/** One response page of records with lazy local iteration and explicit next-page fetching. */
public final class Page implements Iterable<JsonNode> {
  private final Transport transport;
  private final String recordsKey;
  private final Request followTemplate;
  private final List<JsonNode> records;
  private final ObjectNode pages;

  Page(Transport transport, JsonNode body, String recordsKey, Request followTemplate) {
    if (recordsKey == null) {
      throw new IllegalArgumentException("records_key is required");
    }
    this.transport = transport;
    this.recordsKey = recordsKey;
    this.followTemplate = followTemplate == null
        ? Request.get("/").expect(recordsKey).build()
        : followTemplate;
    List<JsonNode> extracted = new ArrayList<>();
    ObjectNode metadata = JsonNodeFactory.instance.objectNode();
    if (body != null && body.isObject()) {
      JsonNode rawRecords = body.get(recordsKey);
      if (rawRecords != null && rawRecords.isArray()) {
        for (JsonNode record : rawRecords) {
          extracted.add(record);
        }
      }
      JsonNode rawPages = body.get("pages");
      if (rawPages != null && rawPages.isObject()) {
        metadata = ((ObjectNode) rawPages).deepCopy();
      } else {
        JsonNode rawPage = body.get("page");
        if (rawPage != null && rawPage.isObject()) {
          metadata = ((ObjectNode) rawPage).deepCopy();
        }
      }
    }
    this.records = Collections.unmodifiableList(extracted);
    this.pages = metadata;
  }

  public List<JsonNode> records() {
    return new ArrayList<>(records);
  }

  public JsonNode pages() {
    return pages.deepCopy();
  }

  public int size() {
    return records.size();
  }

  public boolean isEmpty() {
    return records.isEmpty();
  }

  public JsonNode get(int index) {
    if (index < 0 || index >= records.size()) {
      return null;
    }
    return records.get(index);
  }

  @Override
  public Iterator<JsonNode> iterator() {
    return records.iterator();
  }

  public boolean hasNextPage() {
    return nextLink() != null;
  }

  public Page nextPage() {
    String link = nextLink();
    if (link == null) {
      return null;
    }
    Request nextRequest = transport.followRequest(followTemplate, link);
    JsonNode body = transport.request(nextRequest);
    return new Page(transport, body, recordsKey, nextRequest);
  }

  public CompletableFuture<Page> nextPageAsync() {
    String link = nextLink();
    if (link == null) {
      return CompletableFuture.completedFuture(null);
    }
    try {
      Request nextRequest = transport.followRequest(followTemplate, link);
      return Futures.map(
          transport.requestAsync(nextRequest),
          body -> new Page(transport, body, recordsKey, nextRequest));
    } catch (RuntimeException e) {
      return CompletableFuture.failedFuture(e);
    }
  }

  public Iterable<JsonNode> autoPagingIterable() {
    return () -> new Iterator<JsonNode>() {
      private Page current = Page.this;
      private int index = 0;
      private boolean finished = false;
      private RuntimeException failure;
      private final Set<String> fetchedLinks = new HashSet<>();

      private void advance() {
        if (failure != null) {
          throw failure;
        }
        while (!finished && index >= current.size()) {
          if (!current.hasNextPage()) {
            finished = true;
            return;
          }
          String link = current.nextLink();
          if (link == null || !fetchedLinks.add(link)) {
            finished = true;
            return;
          }
          try {
            current = current.nextPage();
          } catch (RuntimeException e) {
            // Keep failure distinct from exhaustion without replaying a POST search.
            failure = e;
            throw e;
          }
          index = 0;
        }
      }

      @Override
      public boolean hasNext() {
        advance();
        return !finished && index < current.size();
      }

      @Override
      public JsonNode next() {
        if (!hasNext()) {
          throw new NoSuchElementException();
        }
        return current.get(index++);
      }
    };
  }

  private String nextLink() {
    JsonNode next = pages.get("next");
    if (next != null && next.isTextual() && !next.textValue().isEmpty()) {
      return next.textValue();
    }
    return null;
  }

  @Override
  public String toString() {
    return "#<Page size=" + size() + " next_page=" + hasNextPage() + ">";
  }
}
