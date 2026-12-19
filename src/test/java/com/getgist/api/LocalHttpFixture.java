package com.getgist.api;

import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Raw loopback TCP server used to observe the exact bytes and connections the SDK transport
 * makes. It deliberately does not parse HTTP beyond request framing and Content-Length.
 */
final class LocalHttpFixture implements Closeable {

  enum Behaviour {
    CLOSE_WITHOUT_RESPONSE,
    STALL_HEADERS,
    STALL_BODY,
    TRICKLE_BODY,
    RESPOND_AFTER_DELAY,
    TRUNCATED_BODY,
    TLS_CLOSE,
    TLS_PLAIN_RESPONSE
  }

  private final Behaviour behaviour;
  private final long delayMillis;
  private final byte[] responseBody;
  private final ServerSocket listener;
  private final Thread thread;
  private final AtomicInteger connectionCount = new AtomicInteger();
  private final List<String> requests = Collections.synchronizedList(new ArrayList<>());
  private final List<Socket> sockets = Collections.synchronizedList(new ArrayList<>());
  private final CountDownLatch requestReceived = new CountDownLatch(1);
  private volatile boolean closed;

  private LocalHttpFixture(Behaviour behaviour, long delayMillis, byte[] responseBody) throws IOException {
    this(behaviour, delayMillis, responseBody, new byte[0]);
  }

  private LocalHttpFixture(
      Behaviour behaviour, long delayMillis, byte[] responseBody, byte[] partialBody)
      throws IOException {
    this.behaviour = behaviour;
    this.delayMillis = delayMillis;
    this.responseBody = responseBody;
    this.partialBody = partialBody;
    this.listener = new ServerSocket(0, 50, InetAddress.getByName("127.0.0.1"));
    this.thread = new Thread(this::acceptLoop, "local-http-fixture-" + listener.getLocalPort());
    this.thread.setDaemon(true);
    this.thread.start();
  }

  static LocalHttpFixture closeWithoutResponse() throws IOException {
    return new LocalHttpFixture(Behaviour.CLOSE_WITHOUT_RESPONSE, 0, new byte[0]);
  }

  static LocalHttpFixture stallHeaders() throws IOException {
    return new LocalHttpFixture(Behaviour.STALL_HEADERS, 0, new byte[0]);
  }

  static LocalHttpFixture stallBody(String partialBody) throws IOException {
    return new LocalHttpFixture(
        Behaviour.STALL_BODY, 0, partialBody.getBytes(StandardCharsets.UTF_8));
  }

  static LocalHttpFixture trickleBody(String body, long byteDelayMillis) throws IOException {
    return new LocalHttpFixture(
        Behaviour.TRICKLE_BODY, byteDelayMillis, body.getBytes(StandardCharsets.UTF_8));
  }

  static LocalHttpFixture respondAfterDelay(long delayMillis, String body) throws IOException {
    return new LocalHttpFixture(
        Behaviour.RESPOND_AFTER_DELAY, delayMillis, body.getBytes(StandardCharsets.UTF_8));
  }

  static LocalHttpFixture truncatedBody(String declaredBody, String partialBody) throws IOException {
    return new LocalHttpFixture(
        Behaviour.TRUNCATED_BODY,
        0,
        declaredBody.getBytes(StandardCharsets.UTF_8),
        partialBody.getBytes(StandardCharsets.UTF_8));
  }

  static LocalHttpFixture tlsClose() throws IOException {
    return new LocalHttpFixture(Behaviour.TLS_CLOSE, 0, new byte[0]);
  }

  static LocalHttpFixture tlsPlainResponse() throws IOException {
    return new LocalHttpFixture(Behaviour.TLS_PLAIN_RESPONSE, 0, new byte[0]);
  }

  private byte[] partialBody = new byte[0];

  URI uri(String path) {
    return URI.create("http://127.0.0.1:" + listener.getLocalPort() + path);
  }

  String baseUrl() {
    return "http://127.0.0.1:" + listener.getLocalPort();
  }

  String httpsBaseUrl() {
    return "https://127.0.0.1:" + listener.getLocalPort();
  }

  int port() {
    return listener.getLocalPort();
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
    thread.interrupt();
    try {
      thread.join(1000);
    } catch (InterruptedException e) {
      Thread.currentThread().interrupt();
    }
  }

  private void acceptLoop() {
    while (!closed && !listener.isClosed()) {
      try {
        Socket socket = listener.accept();
        sockets.add(socket);
        connectionCount.incrementAndGet();
        try {
          handle(socket);
        } finally {
          try {
            socket.close();
          } catch (IOException ignored) {
            // The peer may already have closed the connection.
          }
          sockets.remove(socket);
        }
      } catch (Exception e) {
        if (!closed && !listener.isClosed()) {
          // A test server should stay quiet; surface unexpected failures through missing counts.
          e.printStackTrace(System.err);
        }
      }
    }
  }

  private void handle(Socket socket) throws Exception {
    if (behaviour == Behaviour.TLS_CLOSE) {
      try {
        socket.setSoLinger(true, 0);
      } catch (SocketException ignored) {
        // Best effort reset.
      }
      return;
    }
    if (behaviour == Behaviour.TLS_PLAIN_RESPONSE) {
      socket.setSoTimeout(1000);
      try {
        socket.getInputStream().read(new byte[2048]);
        OutputStream out = socket.getOutputStream();
        out.write("HTTP/1.1 400 Bad Request\r\nContent-Length: 0\r\n\r\n"
            .getBytes(StandardCharsets.US_ASCII));
        out.flush();
      } catch (IOException ignored) {
        // The TLS client may close before reading the plaintext reply.
      }
      return;
    }

    String request = readRequest(socket);
    requests.add(request);
    requestReceived.countDown();
    switch (behaviour) {
      case CLOSE_WITHOUT_RESPONSE:
        return;
      case STALL_HEADERS:
        waitForPeerClose(socket);
        return;
      case STALL_BODY:
        writeResponseHeaders(socket, Math.max(responseBody.length, 64));
        socket.getOutputStream().write(responseBody, 0, Math.min(1, responseBody.length));
        socket.getOutputStream().flush();
        waitForPeerClose(socket);
        return;
      case TRICKLE_BODY:
        writeResponseHeaders(socket, responseBody.length);
        for (int i = 0; i < responseBody.length; i++) {
          socket.getOutputStream().write(responseBody[i]);
          socket.getOutputStream().flush();
          if (i + 1 < responseBody.length) {
            Thread.sleep(delayMillis);
          }
        }
        return;
      case TRUNCATED_BODY:
        writeResponseHeaders(socket, responseBody.length);
        OutputStream out = socket.getOutputStream();
        out.write(partialBody);
        out.flush();
        return;
      case RESPOND_AFTER_DELAY:
        if (delayMillis > 0) {
          Thread.sleep(delayMillis);
        }
        writeResponseHeaders(socket, responseBody.length);
        socket.getOutputStream().write(responseBody);
        socket.getOutputStream().flush();
        return;
      default:
        throw new IllegalStateException("Unhandled behaviour: " + behaviour);
    }
  }

  private static void writeResponseHeaders(Socket socket, int contentLength) throws IOException {
    StringBuilder headers = new StringBuilder();
    headers.append("HTTP/1.1 200 OK\r\n");
    headers.append("Content-Type: application/json\r\n");
    headers.append("Content-Length: ").append(contentLength).append("\r\n");
    headers.append("Connection: close\r\n\r\n");
    OutputStream out = socket.getOutputStream();
    out.write(headers.toString().getBytes(StandardCharsets.US_ASCII));
    out.flush();
  }

  private static void waitForPeerClose(Socket socket) {
    try {
      InputStream in = socket.getInputStream();
      while (in.read() != -1) {
        // Wait for the client to close the connection or for the fixture to close it.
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
      if (headerBytes.size() > 64 * 1024) {
        throw new IOException("Request headers exceed fixture limit");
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
      readChunked(in, body);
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

  private static void readChunked(InputStream in, ByteArrayOutputStream body) throws IOException {
    while (true) {
      StringBuilder line = new StringBuilder();
      int b;
      while ((b = in.read()) != -1) {
        if (b == '\n') {
          break;
        }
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
  }
}
