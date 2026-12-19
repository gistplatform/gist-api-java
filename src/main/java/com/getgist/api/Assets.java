package com.getgist.api;

import com.fasterxml.jackson.databind.JsonNode;
import java.io.File;
import java.io.InputStream;
import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;

/** Assets upload resource; reads a path or caller-owned stream once and sends multipart. */
public final class Assets extends Resource {
  Assets(Transport transport) {
    super(transport);
  }

  public JsonNode upload(Object file) {
    return upload(file, null, null);
  }

  public JsonNode upload(Object file, String filename) {
    return upload(file, filename, null);
  }

  public JsonNode upload(Object file, String filename, String contentType) {
    return httpUpload("/assets", multipart(file, filename, contentType), "asset");
  }

  public CompletableFuture<JsonNode> uploadAsync(Object file) {
    return uploadAsync(file, null, null);
  }

  public CompletableFuture<JsonNode> uploadAsync(Object file, String filename) {
    return uploadAsync(file, filename, null);
  }

  public CompletableFuture<JsonNode> uploadAsync(
      Object file, String filename, String contentType) {
    return asyncCall(
        () -> httpUploadAsync("/assets", multipart(file, filename, contentType), "asset"));
  }

  private static MultipartFile multipart(
      Object file, String filename, String contentType) {
    if (!(file instanceof String
        || file instanceof Path
        || file instanceof File
        || file instanceof InputStream)) {
      throw new IllegalArgumentException("file must be an IO or a path");
    }
    return MultipartFile.fromUploadSource(file, filename, contentType);
  }
}
