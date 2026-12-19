package com.getgist.api;

import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/** Scripted raw loopback HTTP server for timeout, malformed-response and exact-target tests. */
final class ScriptedHttpFixture implements Closeable {
  interface Step {
    void handle(Socket socket, String request) throws Exception;
  }

  private final ServerSocket listener;
  private final Thread acceptor;
  private final List<Step> steps;
  private final AtomicInteger nextStep = new AtomicInteger();
  private final AtomicInteger connectionCount = new AtomicInteger();
  private final List<String> requests = Collections.synchronizedList(new ArrayList<>());
  private final List<Socket> sockets = Collections.synchronizedList(new ArrayList<>());
  private final CountDownLatch requestReceived = new CountDownLatch(1);
  private volatile boolean closed;

  ScriptedHttpFixture(Step... steps) throws IOException {
    this(0, steps);
  }

  ScriptedHttpFixture(int port, Step... steps) throws IOException {
    this.steps = Arrays.asList(steps);
    this.listener = new ServerSocket();
    this.listener.setReuseAddress(true);
    this.listener.bind(new java.net.InetSocketAddress("127.0.0.1", port), 50);
    this.acceptor = new Thread(this::acceptLoop, "scripted-http-" + listener.getLocalPort());
    this.acceptor.setDaemon(true);
    this.acceptor.start();
  }

  static Step respond(int status, String body) {
    return respond(status, body, Collections.emptyMap());
  }

  static Step respond(int status, String body, Map<String, String> headers) {
    return respondBytes(status, body.getBytes(StandardCharsets.UTF_8), headers);
  }

  static Step respondBytes(int status, byte[] body, Map<String, String> headers) {
    return (socket, request) -> writeResponse(socket, status, body, headers);
  }

  static Step raw(String rawResponse) {
    return raw(rawResponse.getBytes(StandardCharsets.ISO_8859_1));
  }

  static Step raw(byte[] rawResponse) {
    return (socket, request) -> {
      OutputStream out = socket.getOutputStream();
      out.write(rawResponse);
      out.flush();
    };
  }

  static Step closeWithoutResponse() {
    return (socket, request) -> {
    };
  }

  static Step stall() {
    return (socket, request) -> waitForPeerClose(socket);
  }

  static Step delayThenRespond(long delayMillis, String body) {
    return (socket, request) -> {
      Thread.sleep(delayMillis);
      writeResponse(socket, 200, body.getBytes(StandardCharsets.UTF_8), Collections.emptyMap());
    };
  }

  String baseUrl() {
    return "http://127.0.0.1:" + listener.getLocalPort();
  }

  String httpsBaseUrl() {
    return "https://127.0.0.1:" + listener.getLocalPort();
  }

  int connectionCount() {
    return connectionCount.get();
  }

  List<String> requests() {
    synchronized (requests) {
      return new ArrayList<>(requests);
    }
  }

  boolean awaitRequestReceived(long timeout, TimeUnit unit) throws InterruptedException {
    return requestReceived.await(timeout, unit);
  }

  boolean awaitRequestCount(int count, long timeout, TimeUnit unit) throws InterruptedException {
    long deadline = System.nanoTime() + unit.toNanos(timeout);
    while (requests.size() < count) {
      if (System.nanoTime() >= deadline) {
        return false;
      }
      Thread.sleep(10);
    }
    return true;
  }

  @Override
  public void close() throws IOException {
    closed = true;
    listener.close();
    synchronized (sockets) {
      for (Socket socket : sockets) {
        try {
          socket.close();
        } catch (IOException ignored) {
          // Closing the fixture is best effort.
        }
      }
    }
    acceptor.interrupt();
    try {
      acceptor.join(1000);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
  }

  private void acceptLoop() {
    while (!closed && !listener.isClosed()) {
      try {
        Socket socket = listener.accept();
        connectionCount.incrementAndGet();
        sockets.add(socket);
        Thread worker = new Thread(() -> handle(socket), "scripted-http-worker");
        worker.setDaemon(true);
        worker.start();
      } catch (Exception e) {
        if (!closed && !listener.isClosed()) {
          e.printStackTrace(System.err);
        }
      }
    }
  }

  private void handle(Socket socket) {
    try {
      String request = readRequest(socket);
      requests.add(request);
      requestReceived.countDown();
      int index = nextStep.getAndIncrement();
      Step step = index < steps.size() ? steps.get(index) : closeWithoutResponse();
      step.handle(socket, request);
    } catch (Exception e) {
      if (!closed) {
        // Fixture assertions report missing requests; unexpected errors stay quiet.
      }
    } finally {
      try {
        socket.close();
      } catch (IOException ignored) {
        // The peer may already have closed the connection.
      }
      sockets.remove(socket);
    }
  }

  private static void writeResponse(
      Socket socket, int status, byte[] body, Map<String, String> headers) throws IOException {
    StringBuilder text = new StringBuilder();
    text.append("HTTP/1.1 ").append(status).append(" Scripted\r\n");
    if (!headers.containsKey("Content-Type")) {
      text.append("Content-Type: application/json\r\n");
    }
    for (Map.Entry<String, String> header : headers.entrySet()) {
      text.append(header.getKey()).append(": ").append(header.getValue()).append("\r\n");
    }
    text.append("Content-Length: ").append(body.length).append("\r\n");
    text.append("Connection: close\r\n\r\n");
    OutputStream out = socket.getOutputStream();
    out.write(text.toString().getBytes(StandardCharsets.ISO_8859_1));
    out.write(body);
    out.flush();
  }

  private static void waitForPeerClose(Socket socket) {
    try {
      InputStream in = socket.getInputStream();
      while (in.read() != -1) {
        // Wait for the client to time out or cancel the request.
      }
    } catch (IOException ignored) {
      // Connection closed.
    }
  }

  private static String readRequest(Socket socket) throws IOException {
    InputStream in = socket.getInputStream();
    ByteArrayOutputStream headerBytes = new ByteArrayOutputStream();
    int matched = 0;
    while (matched < 4) {
      int b = in.read();
      if (b == -1) {
        throw new IOException("Connection closed before complete request headers");
      }
      headerBytes.write(b);
      if ((matched == 0 || matched == 2) && b == '\r') {
        matched++;
      } else if ((matched == 1 || matched == 3) && b == '\n') {
        matched++;
      } else {
        matched = b == '\r' ? 1 : 0;
      }
    }
    String headers = new String(headerBytes.toByteArray(), StandardCharsets.ISO_8859_1);
    int contentLength = 0;
    boolean chunked = false;
    for (String line : headers.split("\r\n")) {
      String lower = line.toLowerCase(Locale.ROOT);
      if (lower.startsWith("content-length:")) {
        contentLength = Integer.parseInt(line.substring("content-length:".length()).trim());
      } else if (lower.startsWith("transfer-encoding:") && lower.contains("chunked")) {
        chunked = true;
      }
    }
    ByteArrayOutputStream body = new ByteArrayOutputStream();
    if (chunked) {
      while (true) {
        StringBuilder line = new StringBuilder();
        int b;
        while ((b = in.read()) != -1 && b != '\n') {
          if (b != '\r') {
            line.append((char) b);
          }
        }
        int size = Integer.parseInt(line.toString().trim(), 16);
        if (size == 0) {
          break;
        }
        byte[] chunk = new byte[size];
        int read = 0;
        while (read < size) {
          int n = in.read(chunk, read, size - read);
          if (n == -1) {
            throw new IOException("Connection closed before complete chunk");
          }
          read += n;
        }
        body.write(chunk);
        in.read();
        in.read();
      }
    } else if (contentLength > 0) {
      byte[] bytes = new byte[contentLength];
      int read = 0;
      while (read < contentLength) {
        int n = in.read(bytes, read, contentLength - read);
        if (n == -1) {
          throw new IOException("Connection closed before complete request body");
        }
        read += n;
      }
      body.write(bytes);
    }
    return headers + new String(body.toByteArray(), StandardCharsets.ISO_8859_1);
  }
}
