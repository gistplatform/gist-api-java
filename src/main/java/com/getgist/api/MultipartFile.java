package com.getgist.api;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;

/** In-memory multipart file payload with upload source helpers for the assets resource. */
final class MultipartFile {
  static final String DEFAULT_FILENAME = "upload";
  static final String DEFAULT_CONTENT_TYPE = "application/octet-stream";

  private final byte[] data;
  private final String filename;
  private final String contentType;

  private MultipartFile(byte[] data, String filename, String contentType) {
    if (data == null) {
      throw new IllegalArgumentException("file data is required");
    }
    this.data = data.clone();
    this.filename = filename == null ? DEFAULT_FILENAME : filename;
    this.contentType =
        contentType == null || contentType.isEmpty() ? DEFAULT_CONTENT_TYPE : contentType;
  }

  static MultipartFile of(byte[] data, String filename, String contentType) {
    return new MultipartFile(data, filename, contentType);
  }

  static MultipartFile of(byte[] data) {
    return new MultipartFile(data, null, null);
  }

  static MultipartFile fromUploadSource(Object file, String filename, String contentType) {
    if (file instanceof String || file instanceof Path || file instanceof File) {
      Path path = file instanceof Path
          ? (Path) file
          : file instanceof File ? ((File) file).toPath() : Paths.get((String) file);
      byte[] data;
      try {
        data = Files.readAllBytes(path);
      } catch (IOException e) {
        throw new UncheckedIOException(e);
      }
      String resolvedFilename = filename;
      if (resolvedFilename == null) {
        Path fileName = path.getFileName();
        resolvedFilename = fileName == null ? DEFAULT_FILENAME : fileName.toString();
      }
      return new MultipartFile(data, resolvedFilename, contentType);
    }
    if (file instanceof InputStream) {
      try {
        byte[] data = ((InputStream) file).readAllBytes();
        return new MultipartFile(data, filename, contentType);
      } catch (IOException e) {
        throw new UncheckedIOException(e);
      }
    }
    throw new IllegalArgumentException("file must be an InputStream or a path");
  }

  byte[] data() {
    return data;
  }

  String filename() {
    return filename;
  }

  String contentType() {
    return contentType;
  }

  byte[] copyData() {
    return Arrays.copyOf(data, data.length);
  }
}
