package com.getgist.api;

import com.fasterxml.jackson.databind.JsonNode;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.ConnectException;
import java.net.NoRouteToHostException;
import java.net.SocketTimeoutException;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.UnknownHostException;
import java.nio.channels.UnresolvedAddressException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;
import java.util.function.DoubleSupplier;
import java.util.zip.GZIPInputStream;
import java.util.zip.InflaterInputStream;
import javax.net.ssl.SSLHandshakeException;
import org.apache.hc.client5.http.ConnectTimeoutException;
import org.apache.hc.client5.http.DnsResolver;
import org.apache.hc.client5.http.HttpHostConnectException;
import org.apache.hc.client5.http.SchemePortResolver;
import org.apache.hc.client5.http.async.methods.SimpleHttpResponse;
import org.apache.hc.client5.http.async.methods.SimpleResponseConsumer;
import org.apache.hc.client5.http.config.ConnectionConfig;
import org.apache.hc.client5.http.config.RequestConfig;
import org.apache.hc.client5.http.impl.async.CloseableHttpAsyncClient;
import org.apache.hc.client5.http.impl.async.HttpAsyncClientBuilder;
import org.apache.hc.client5.http.impl.async.HttpAsyncClients;
import org.apache.hc.client5.http.impl.nio.DefaultAsyncClientConnectionOperator;
import org.apache.hc.client5.http.impl.nio.PoolingAsyncClientConnectionManager;
import org.apache.hc.client5.http.impl.nio.PoolingAsyncClientConnectionManagerBuilder;
import org.apache.hc.client5.http.nio.AsyncClientConnectionOperator;
import org.apache.hc.client5.http.protocol.HttpClientContext;
import org.apache.hc.client5.http.ssl.DefaultClientTlsStrategy;
import org.apache.hc.core5.concurrent.FutureCallback;
import org.apache.hc.core5.http.ConnectionRequestTimeoutException;
import org.apache.hc.core5.http.Header;
import org.apache.hc.core5.http.HttpHost;
import org.apache.hc.core5.http.Method;
import org.apache.hc.core5.http.URIScheme;
import org.apache.hc.core5.http.config.Lookup;
import org.apache.hc.core5.http.config.RegistryBuilder;
import org.apache.hc.core5.http.nio.AsyncEntityProducer;
import org.apache.hc.core5.http.nio.AsyncRequestProducer;
import org.apache.hc.core5.http.nio.entity.BasicAsyncEntityProducer;
import org.apache.hc.core5.http.nio.ssl.TlsStrategy;
import org.apache.hc.core5.http.nio.support.BasicRequestProducer;
import org.apache.hc.core5.http.message.BasicHttpRequest;
import org.apache.hc.core5.http.protocol.HttpContext;
import org.apache.hc.core5.http2.HttpVersionPolicy;
import org.apache.hc.core5.io.CloseMode;
import org.apache.hc.core5.reactor.IOReactorConfig;
import org.apache.hc.core5.util.TimeValue;
import org.apache.hc.core5.util.Timeout;

/** Shared synchronous and CompletableFuture HTTP transport for the Gist API SDK. */
final class Transport implements AutoCloseable {
  private static final int MAX_CAUSE_DEPTH = 32;
  private static final String ATTEMPT_STATE_ATTRIBUTE =
      Transport.class.getName() + ".attempt-state";
  // Apache computes absolute deadlines. A saturated millisecond value can wrap into the past.
  private static final Duration MAX_TIMEOUT = Duration.ofNanos(Long.MAX_VALUE);
  private static final AtomicInteger THREAD_IDS = new AtomicInteger();

  interface Pause {
    Handle schedule(Duration delay, Runnable task);

    interface Handle {
      void cancel();
    }
  }

  static final class Hooks {
    final Clock clock;
    final DoubleSupplier jitter;
    final Pause pause;

    final Consumer<HttpAsyncClientBuilder> configureClient;

    Hooks(Clock clock, DoubleSupplier jitter, Pause pause) {
      this(clock, jitter, pause, builder -> {});
    }

    Hooks(Clock clock, DoubleSupplier jitter, Pause pause,
        Consumer<HttpAsyncClientBuilder> configureClient) {
      this.configureClient = configureClient;
      if (clock == null) {
        throw new IllegalArgumentException("clock is required");
      }
      if (jitter == null) {
        throw new IllegalArgumentException("jitter is required");
      }
      if (pause == null) {
        throw new IllegalArgumentException("pause is required");
      }
      this.clock = clock;
      this.jitter = jitter;
      this.pause = pause;
    }
  }

  private final ClientConfig config;
  private final Hooks hooks;
  private final ScheduledThreadPoolExecutor ownedScheduler;
  private final ExecutorService completionExecutor;
  private final AtomicBoolean closed = new AtomicBoolean(false);
  private final Set<OperationFuture<?>> activeOperations = ConcurrentHashMap.newKeySet();
  private final Object clientLock = new Object();
  private volatile CloseableHttpAsyncClient client;

  Transport(ClientConfig config) {
    this(config, null);
  }

  Transport(
      String accessToken,
      String baseUrl,
      Duration openTimeout,
      Duration readTimeout,
      int maxRetries) {
    this(new ClientConfig(accessToken, baseUrl, openTimeout, readTimeout, maxRetries));
  }

  Transport(ClientConfig config, Hooks hooks) {
    if (config == null) {
      throw new IllegalArgumentException("config is required");
    }
    this.config = config;
    this.completionExecutor =
        Executors.newCachedThreadPool(daemonThreadFactory("gist-api-complete-"));
    if (hooks == null) {
      ScheduledThreadPoolExecutor scheduler =
          new ScheduledThreadPoolExecutor(1, daemonThreadFactory("gist-api-retry-"));
      scheduler.setRemoveOnCancelPolicy(true);
      this.ownedScheduler = scheduler;
      this.hooks = new Hooks(
          Clock.systemUTC(),
          () -> ThreadLocalRandom.current().nextDouble(),
          new SchedulerPause(scheduler));
    } else {
      this.ownedScheduler = null;
      this.hooks = hooks;
    }
  }

  JsonNode request(Request request) {
    CompletableFuture<JsonNode> future = requestAsync(request);
    try {
      return future.get();
    } catch (InterruptedException e) {
      future.cancel(true);
      Thread.currentThread().interrupt();
      throw new ConnectionError(e);
    } catch (ExecutionException e) {
      Throwable cause = e.getCause();
      if (cause instanceof RuntimeException) {
        throw (RuntimeException) cause;
      }
      if (cause instanceof java.lang.Error) {
        throw (java.lang.Error) cause;
      }
      throw new ConnectionError(cause);
    } catch (CancellationException e) {
      throw new ConnectionError(e);
    }
  }

  String resolveLinkPath(String link) {
    if (link == null) {
      throw new Error("Invalid pagination link");
    }
    URI parsed;
    try {
      parsed = new URI(link);
    } catch (URISyntaxException e) {
      throw new Error("Invalid pagination link");
    }
    String scheme = parsed.getScheme();
    if (parsed.isOpaque()
        || (scheme != null
            && !(scheme.equalsIgnoreCase("http") || scheme.equalsIgnoreCase("https")))) {
      throw new Error("Invalid pagination link");
    }
    if (scheme != null) {
      String authority = parsed.getRawAuthority();
      if (authority == null || authority.isEmpty()) {
        throw new Error("Invalid pagination link");
      }
    }
    String path = parsed.getRawPath();
    if (path == null) {
      path = "";
    }
    path = stripConfiguredBasePath(path);
    if (path.isEmpty()) {
      path = "/";
    }
    if (!path.startsWith("/")) {
      path = "/" + path;
    }
    String query = parsed.getRawQuery();
    if (query != null && !query.isEmpty()) {
      path = path + "?" + query;
    }
    return path;
  }

  Request followRequest(Request template, String link) {
    if (template == null) {
      throw new IllegalArgumentException("request is required");
    }
    return template.withPathAndQuery(resolveLinkPath(link));
  }

  JsonNode followLink(Request template, String link) {
    return request(followRequest(template, link));
  }

  CompletableFuture<JsonNode> followLinkAsync(Request template, String link) {
    return requestAsync(followRequest(template, link));
  }

  private String stripConfiguredBasePath(String path) {
    String base = config.basePath();
    if (base.isEmpty()) {
      return path;
    }
    if (path.startsWith(base + "/")) {
      return path.substring(base.length());
    }
    if (path.equals(base)) {
      return "/";
    }
    return path;
  }

  CompletableFuture<JsonNode> requestAsync(Request request) {
    if (request == null) {
      throw new IllegalArgumentException("request is required");
    }
    if (closed.get()) {
      throw new IllegalStateException("Transport is closed");
    }
    URI uri = config.buildUri(request.pathAndQuery());
    ensureClient();
    OperationFuture<JsonNode> result = new OperationFuture<>();
    activeOperations.add(result);
    result.whenComplete((value, error) -> {
      activeOperations.remove(result);
      result.stopPendingWork();
    });
    if (closed.get()) {
      activeOperations.remove(result);
      result.cancel(true);
      throw new IllegalStateException("Transport is closed");
    }
    startAttempt(request, uri, 0, result);
    return result;
  }

  @Override
  public void close() {
    if (!closed.compareAndSet(false, true)) {
      return;
    }
    for (OperationFuture<?> operation : activeOperations) {
      operation.cancel(true);
    }
    activeOperations.clear();
    CloseableHttpAsyncClient current;
    synchronized (clientLock) {
      current = client;
      client = null;
    }
    if (current != null) {
      try {
        current.close(CloseMode.IMMEDIATE);
        current.awaitShutdown(TimeValue.ofSeconds(2));
      } catch (InterruptedException e) {
        Thread.currentThread().interrupt();
      } catch (RuntimeException ignored) {
        // Closing is best effort; resources are still released as far as the client permits.
      }
    }
    if (ownedScheduler != null) {
      ownedScheduler.shutdownNow();
    }
    completionExecutor.shutdownNow();
  }

  @Override
  public String toString() {
    return "#<Transport base_url=\"" + config.baseUrl() + "\">";
  }

  private CloseableHttpAsyncClient ensureClient() {
    CloseableHttpAsyncClient current = client;
    if (current != null) {
      return current;
    }
    synchronized (clientLock) {
      if (closed.get()) {
        throw new IllegalStateException("Transport is closed");
      }
      current = client;
      if (current == null) {
        current = createClient();
        current.start();
        client = current;
      }
      return current;
    }
  }

  private static Timeout timeout(Duration value) {
    return Timeout.of(value.compareTo(MAX_TIMEOUT) > 0 ? MAX_TIMEOUT : value);
  }

  @SuppressWarnings("deprecation")
  private CloseableHttpAsyncClient createClient() {
    RequestConfig requestConfig = RequestConfig.custom()
        .setResponseTimeout(timeout(config.readTimeout()))
        .setRedirectsEnabled(false)
        .setContentCompressionEnabled(false)
        .setConnectionRequestTimeout(timeout(config.openTimeout()))
        .build();
    ConnectionConfig connectionConfig = ConnectionConfig.custom()
        .setConnectTimeout(timeout(config.openTimeout()))
        .build();
    TlsStrategy tlsStrategy = DefaultClientTlsStrategy.createDefault();
    PoolingAsyncClientConnectionManager connectionManager =
        new PhaseTrackingConnectionManagerBuilder()
            .setTlsStrategy(tlsStrategy)
            .setDefaultConnectionConfig(connectionConfig)
            .setMaxConnTotal(100)
            .setMaxConnPerRoute(100)
            .build();
    IOReactorConfig ioConfig = IOReactorConfig.custom()
        .setSelectInterval(TimeValue.ofMilliseconds(10))
        .setIoThreadCount(1)
        .build();
    HttpAsyncClientBuilder builder = HttpAsyncClients.custom()
        .setVersionPolicy(HttpVersionPolicy.FORCE_HTTP_1)
        .setConnectionManager(connectionManager)
        .setIOReactorConfig(ioConfig)
        .setThreadFactory(daemonThreadFactory("gist-api-http-"))
        .disableAutomaticRetries()
        .disableRedirectHandling()
        .disableCookieManagement()
        .disableConnectionState()
        .disableAuthCaching()
        .setDefaultRequestConfig(requestConfig);
    hooks.configureClient.accept(builder);
    return builder.build();
  }

  private void startAttempt(
      Request request,
      URI uri,
      int attemptIndex,
      OperationFuture<JsonNode> result) {
    if (result.isDone()) {
      return;
    }
    if (closed.get()) {
      completeLater(result, null, new IllegalStateException("Transport is closed"));
      return;
    }
    AsyncRequestProducer producer;
    try {
      BasicHttpRequest apacheRequest = new BasicHttpRequest(apacheMethod(request.method()), uri);
      apacheRequest.setHeader("Authorization", "Bearer " + config.accessToken());
      apacheRequest.setHeader("Accept", "application/json");
      apacheRequest.setHeader("User-Agent", Version.USER_AGENT);
      AsyncEntityProducer entity = null;
      if (request.hasBody()) {
        apacheRequest.setHeader("Content-Type", request.contentType());
        entity = new BasicAsyncEntityProducer(request.bodyBytes());
      }
      producer = new BasicRequestProducer(apacheRequest, entity);
    } catch (RuntimeException e) {
      completeLater(result, null, e);
      return;
    }

    CloseableHttpAsyncClient httpClient;
    try {
      httpClient = ensureClient();
    } catch (RuntimeException e) {
      completeLater(result, null, e);
      return;
    }

    AttemptHandle handle = new AttemptHandle();
    result.setAttempt(handle);
    if (result.isDone()) {
      return;
    }

    AttemptState state =
        new AttemptState(URIScheme.HTTPS.same(uri.getScheme()));
    HttpClientContext context = HttpClientContext.create();
    context.setAttribute(ATTEMPT_STATE_ATTRIBUTE, state);

    Future<SimpleHttpResponse> apacheFuture;
    try {
      apacheFuture = httpClient.execute(
          producer,
          SimpleResponseConsumer.create(),
          context,
          new FutureCallback<SimpleHttpResponse>() {
            @Override
            public void completed(SimpleHttpResponse response) {
              result.clearAttempt(handle);
              if (result.isDone()) {
                return;
              }
              handleResponse(response, request, attemptIndex, result, state);
            }

            @Override
            public void failed(Exception ex) {
              result.clearAttempt(handle);
              if (result.isDone()) {
                return;
              }
              handleFailure(ex, request, attemptIndex, result, state);
            }

            @Override
            public void cancelled() {
              result.clearAttempt(handle);
              if (result.isDone()) {
                return;
              }
              completeLater(result, null, new CancellationException("Request cancelled"));
            }
          });
    } catch (RuntimeException e) {
      result.clearAttempt(handle);
      if (result.isDone()) {
        return;
      }
      handleFailure(e, request, attemptIndex, result, state);
      return;
    }
    handle.attach(apacheFuture);
    if (result.isDone()) {
      handle.cancel();
    }
  }

  private void handleResponse(
      SimpleHttpResponse response,
      Request request,
      int attemptIndex,
      OperationFuture<JsonNode> result,
      AttemptState state) {
    int status = response.getCode();
    Map<String, List<String>> headers = responseHeaders(response);
    byte[] rawBytes;
    try {
      rawBytes = decodeBody(response.getBodyBytes(), contentEncoding(response));
    } catch (IOException e) {
      handleFailure(e, request, attemptIndex, result, state);
      return;
    }
    String bodyText = TextScrubber.decodeUtf8(rawBytes);
    if (status >= 200 && status <= 299) {
      completeResponseLater(result, status, headers, bodyText, request);
      return;
    }
    ApiError error = ApiError.fromResponse(status, headers, bodyText);
    if (shouldRetry(request, error, FailurePhase.NONE, attemptIndex)) {
      scheduleRetry(request, attemptIndex, retryDelay(error, attemptIndex), result);
    } else {
      completeLater(result, null, error);
    }
  }


  private static String contentEncoding(SimpleHttpResponse response) {
    Header[] rawHeaders = response.getHeaders();
    if (rawHeaders == null) {
      return null;
    }
    for (Header header : rawHeaders) {
      if (header.getName().equalsIgnoreCase("Content-Encoding")) {
        return header.getValue();
      }
    }
    return null;
  }

  private static byte[] decodeBody(byte[] rawBytes, String encoding) throws IOException {
    if (rawBytes == null) {
      return null;
    }
    if (encoding == null || encoding.trim().isEmpty()) {
      return rawBytes;
    }
    String normalized = encoding.trim().toLowerCase(Locale.ROOT);
    InputStream input = new ByteArrayInputStream(rawBytes);
    if ("gzip".equals(normalized) || "x-gzip".equals(normalized)) {
      input = new GZIPInputStream(input);
    } else if ("deflate".equals(normalized)) {
      input = new InflaterInputStream(input);
    } else {
      return rawBytes;
    }
    try (InputStream stream = input) {
      return stream.readAllBytes();
    }
  }

  private void handleFailure(
      Exception exception,
      Request request,
      int attemptIndex,
      OperationFuture<JsonNode> result,
      AttemptState state) {
    Throwable cause = unwrap(exception);
    FailurePhase phase = classifyFailure(cause, state);
    if (phase == FailurePhase.TLS_CONNECT) {
      cause = wrapTlsHandshakeCause(cause);
    }
    ConnectionError error = new ConnectionError(cause);
    if (shouldRetry(request, error, phase, attemptIndex)) {
      scheduleRetry(request, attemptIndex, retryDelay(error, attemptIndex), result);
    } else {
      completeLater(result, null, error);
    }
  }

  private void completeResponseLater(
      OperationFuture<JsonNode> result,
      int status,
      Map<String, List<String>> headers,
      String bodyText,
      Request request) {
    if (result.isDone()) {
      return;
    }
    try {
      completionExecutor.execute(() -> {
        if (result.isDone()) {
          return;
        }
        try {
          JsonNode parsed = parseSuccessBody(
              status, headers, bodyText, request.expectedKey());
          result.complete(parsed);
        } catch (RuntimeException e) {
          result.completeExceptionally(e);
        }
      });
    } catch (RejectedExecutionException e) {
      if (!result.isDone()) {
        result.completeExceptionally(new IllegalStateException("Transport is closed"));
      }
    }
  }

  private void completeLater(
      OperationFuture<JsonNode> result, JsonNode value, Throwable error) {
    if (result.isDone()) {
      return;
    }
    try {
      completionExecutor.execute(() -> {
        if (result.isDone()) {
          return;
        }
        if (error != null) {
          result.completeExceptionally(error);
        } else {
          result.complete(value);
        }
      });
    } catch (RejectedExecutionException e) {
      if (!result.isDone()) {
        result.completeExceptionally(new IllegalStateException("Transport is closed"));
      }
    }
  }

  private JsonNode parseSuccessBody(
      int status,
      Map<String, List<String>> headers,
      String bodyText,
      String expectedKey) {
    if (TextScrubber.isWhitespaceOnly(bodyText)) {
      return null;
    }
    JsonNode parsed;
    try {
      parsed = Json.parse(bodyText);
    } catch (IOException | RuntimeException e) {
      throw new ApiError(
          "Invalid JSON in response (HTTP " + status + ")",
          status,
          headers,
          bodyText,
          Collections.emptyList(),
          null);
    }
    if (expectedKey != null
        && parsed != null
        && parsed.isObject()
        && !parsed.has(expectedKey)
        && triggersHttp200Error(parsed.get("errors"))) {
      throw ApiError.fromErrorBody(status, headers, bodyText);
    }
    return parsed;
  }

  private static boolean triggersHttp200Error(JsonNode errors) {
    if (errors == null || errors.isNull() || errors.isMissingNode()) {
      return false;
    }
    if (errors.isTextual()) {
      return TextScrubber.isUsableString(errors.textValue());
    }
    if (errors.isArray() || errors.isObject()) {
      return errors.size() > 0;
    }
    return false;
  }

  private boolean shouldRetry(
      Request request,
      RuntimeException error,
      FailurePhase phase,
      int attemptIndex) {
    if (attemptIndex >= config.maxRetries()) {
      return false;
    }
    if (error instanceof ApiError) {
      Integer status = ((ApiError) error).getStatus();
      if (status == null) {
        return false;
      }
      if (status == 429) {
        return true;
      }
      return request.method() == Request.Method.GET
          && (status == 502 || status == 503 || status == 504);
    }
    if (error instanceof ConnectionError) {
      if (phase == FailurePhase.PRE_CONNECT) {
        return true;
      }
      return phase == FailurePhase.POST_CONNECT && request.method() == Request.Method.GET;
    }
    return false;
  }

  private Duration retryDelay(RuntimeException error, int attemptIndex) {
    if (error instanceof RateLimitError) {
      return rateLimitDelay((RateLimitError) error, attemptIndex);
    }
    return backoffDelay(attemptIndex);
  }

  private Duration rateLimitDelay(RateLimitError error, int attemptIndex) {
    double fallback = Math.min(Math.pow(2.0, Math.min(attemptIndex, 30)), 10.0);
    Instant resetAt = error.getResetAt();
    if (resetAt != null) {
      Duration wait = Duration.between(hooks.clock.instant(), resetAt);
      if (!wait.isNegative() && !wait.isZero()) {
        double seconds = wait.getSeconds() + wait.getNano() / 1_000_000_000d;
        return durationSeconds(Math.min(seconds, 10.0));
      }
    }
    return durationSeconds(fallback);
  }

  private Duration backoffDelay(int attemptIndex) {
    double base = Math.min(0.5 * Math.pow(2.0, Math.min(attemptIndex, 30)), 10.0);
    double rawJitter = hooks.jitter.getAsDouble();
    if (Double.isNaN(rawJitter) || rawJitter < 0.0) {
      rawJitter = 0.0;
    } else if (rawJitter > 1.0) {
      rawJitter = 1.0;
    }
    double delay = Math.min(base * (1.0 + 0.25 * rawJitter), 10.0);
    return durationSeconds(delay);
  }

  private static Duration durationSeconds(double seconds) {
    return Duration.ofNanos(Math.max(0L, Math.round(seconds * 1_000_000_000d)));
  }

  private void scheduleRetry(
      Request request,
      int attemptIndex,
      Duration delay,
      OperationFuture<JsonNode> result) {
    if (result.isDone()) {
      return;
    }
    int nextAttempt = attemptIndex + 1;
    Pause.Handle handle;
    try {
      handle = hooks.pause.schedule(delay, () -> {
        if (result.isDone()) {
          return;
        }
        URI uri;
        try {
          uri = config.buildUri(request.pathAndQuery());
        } catch (RuntimeException e) {
          completeLater(result, null, e);
          return;
        }
        startAttempt(request, uri, nextAttempt, result);
      });
    } catch (RuntimeException e) {
      completeLater(result, null, e);
      return;
    }
    result.setTimer(handle);
  }

  private static Map<String, List<String>> responseHeaders(SimpleHttpResponse response) {
    Map<String, List<String>> headers = new LinkedHashMap<>();
    Header[] rawHeaders = response.getHeaders();
    if (rawHeaders != null) {
      for (Header header : rawHeaders) {
        String name = header.getName().toLowerCase(Locale.ROOT);
        headers.computeIfAbsent(name, ignored -> new ArrayList<>()).add(header.getValue());
      }
    }
    return headers;
  }

  private static Throwable unwrap(Throwable throwable) {
    Throwable current = throwable;
    int depth = 0;
    while ((current instanceof ExecutionException || current instanceof java.util.concurrent.CompletionException)
        && current.getCause() != null
        && depth < MAX_CAUSE_DEPTH) {
      current = current.getCause();
      depth++;
    }
    return current;
  }

  private static FailurePhase classifyFailure(Throwable cause, AttemptState state) {
    ConnectionPhase phase = state == null ? ConnectionPhase.UNKNOWN : state.phase();
    boolean tlsRequired = state != null && state.tlsRequired();
    switch (phase) {
      case TLS_HANDSHAKING:
        return FailurePhase.TLS_CONNECT;
      case SOCKET_CONNECTED:
        return tlsRequired ? FailurePhase.TLS_CONNECT : FailurePhase.POST_CONNECT;
      case CONNECTING:
        if (isPreConnectFailure(cause) || hasCause(cause, SocketTimeoutException.class)) {
          return FailurePhase.PRE_CONNECT;
        }
        return tlsRequired ? FailurePhase.TLS_CONNECT : FailurePhase.PRE_CONNECT;
      case CONNECTED:
        return FailurePhase.POST_CONNECT;
      case UNKNOWN:
      default:
        // Pooled requests skip the connect hooks. A generic socket timeout here can be a read.
        return isPreConnectFailure(cause)
            ? FailurePhase.PRE_CONNECT
            : FailurePhase.POST_CONNECT;
    }
  }

  private static boolean isPreConnectFailure(Throwable cause) {
    return hasCause(cause, ConnectTimeoutException.class)
        || hasCause(cause, HttpHostConnectException.class)
        || hasCause(cause, ConnectException.class)
        || hasCause(cause, ConnectionRequestTimeoutException.class)
        || hasCause(cause, UnknownHostException.class)
        || hasCause(cause, UnresolvedAddressException.class)
        || hasCause(cause, NoRouteToHostException.class);
  }

  private static Throwable wrapTlsHandshakeCause(Throwable cause) {
    if (hasCause(cause, SSLHandshakeException.class)) {
      return cause;
    }
    String message = cause.getMessage();
    SSLHandshakeException wrapped = new SSLHandshakeException(
        message == null ? cause.getClass().getSimpleName() : message);
    wrapped.initCause(cause);
    return wrapped;
  }

  private static boolean hasCause(Throwable throwable, Class<?> type) {
    Throwable current = throwable;
    int depth = 0;
    while (current != null && depth < MAX_CAUSE_DEPTH) {
      if (type.isInstance(current)) {
        return true;
      }
      current = current.getCause();
      depth++;
    }
    return false;
  }

  private static Method apacheMethod(Request.Method method) {
    switch (method) {
      case GET:
        return Method.GET;
      case POST:
        return Method.POST;
      case PATCH:
        return Method.PATCH;
      case DELETE:
        return Method.DELETE;
      default:
        throw new IllegalArgumentException("Unsupported method: " + method);
    }
  }

  private static ThreadFactory daemonThreadFactory(String prefix) {
    return runnable -> {
      Thread thread = new Thread(runnable, prefix + THREAD_IDS.incrementAndGet());
      thread.setDaemon(true);
      return thread;
    };
  }

  private enum FailurePhase {
    NONE,
    PRE_CONNECT,
    TLS_CONNECT,
    POST_CONNECT
  }

  private enum ConnectionPhase {
    UNKNOWN,
    CONNECTING,
    SOCKET_CONNECTED,
    TLS_HANDSHAKING,
    CONNECTED
  }

  private static final class AttemptState {
    private final boolean tlsRequired;
    private final AtomicReference<ConnectionPhase> phase =
        new AtomicReference<>(ConnectionPhase.UNKNOWN);

    AttemptState(boolean tlsRequired) {
      this.tlsRequired = tlsRequired;
    }

    boolean tlsRequired() {
      return tlsRequired;
    }

    ConnectionPhase phase() {
      return phase.get();
    }

    void socketConnectStarted() {
      phase.set(ConnectionPhase.CONNECTING);
    }

    void socketConnected() {
      phase.set(tlsRequired ? ConnectionPhase.SOCKET_CONNECTED : ConnectionPhase.CONNECTED);
    }

    void tlsHandshakeStarted() {
      phase.set(ConnectionPhase.TLS_HANDSHAKING);
    }

    void connectionEstablished() {
      phase.set(ConnectionPhase.CONNECTED);
    }
  }

  private static final class PhaseTrackingConnectionManagerBuilder
      extends PoolingAsyncClientConnectionManagerBuilder {
    @Override
    protected AsyncClientConnectionOperator createConnectionOperator(
        TlsStrategy tlsStrategy,
        SchemePortResolver schemePortResolver,
        DnsResolver dnsResolver,
        boolean happyEyeballsEnabled,
        TimeValue connectionAttemptDelay) {
      Lookup<TlsStrategy> tlsStrategies = RegistryBuilder.<TlsStrategy>create()
          .register(URIScheme.HTTPS.getId(), tlsStrategy)
          .build();
      return new PhaseTrackingConnectionOperator(
          tlsStrategies,
          schemePortResolver,
          dnsResolver,
          happyEyeballsEnabled,
          connectionAttemptDelay);
    }
  }

  private static final class PhaseTrackingConnectionOperator
      extends DefaultAsyncClientConnectionOperator {
    PhaseTrackingConnectionOperator(
        Lookup<TlsStrategy> tlsStrategies,
        SchemePortResolver schemePortResolver,
        DnsResolver dnsResolver,
        boolean happyEyeballsEnabled,
        TimeValue connectionAttemptDelay) {
      super(
          tlsStrategies,
          schemePortResolver,
          dnsResolver,
          happyEyeballsEnabled,
          connectionAttemptDelay);
    }

    private static AttemptState state(HttpContext context) {
      if (context == null) {
        return null;
      }
      Object value = context.getAttribute(ATTEMPT_STATE_ATTRIBUTE);
      return value instanceof AttemptState ? (AttemptState) value : null;
    }

    @Override
    protected void onBeforeSocketConnect(HttpContext context, HttpHost host) {
      AttemptState state = state(context);
      if (state != null) {
        state.socketConnectStarted();
      }
    }

    @Override
    protected void onAfterSocketConnect(HttpContext context, HttpHost host) {
      AttemptState state = state(context);
      if (state != null) {
        state.socketConnected();
      }
    }

    @Override
    protected void onBeforeTlsHandshake(HttpContext context, HttpHost host) {
      AttemptState state = state(context);
      if (state != null) {
        state.tlsHandshakeStarted();
      }
    }

    @Override
    protected void onAfterTlsHandshake(HttpContext context, HttpHost host) {
      AttemptState state = state(context);
      if (state != null) {
        state.connectionEstablished();
      }
    }
  }

  private static final class SchedulerPause implements Pause {
    private final ScheduledThreadPoolExecutor scheduler;

    SchedulerPause(ScheduledThreadPoolExecutor scheduler) {
      this.scheduler = scheduler;
    }

    @Override
    public Handle schedule(Duration delay, Runnable task) {
      long nanos = delay == null ? 0L : Math.max(0L, delay.toNanos());
      ScheduledFuture<?> future = scheduler.schedule(task, nanos, TimeUnit.NANOSECONDS);
      return () -> future.cancel(false);
    }
  }

  private static final class AttemptHandle {
    private Future<?> future;
    private boolean cancelled;

    synchronized void attach(Future<?> future) {
      this.future = future;
      if (cancelled) {
        future.cancel(true);
      }
    }

    synchronized void cancel() {
      cancelled = true;
      if (future != null) {
        future.cancel(true);
      }
    }
  }

  private static final class OperationFuture<T> extends CompletableFuture<T> {
    private final AtomicReference<AttemptHandle> currentAttempt = new AtomicReference<>();
    private final AtomicReference<Pause.Handle> currentTimer = new AtomicReference<>();

    void stopPendingWork() {
      Pause.Handle timer = currentTimer.getAndSet(null);
      if (timer != null) {
        timer.cancel();
      }
      AttemptHandle attempt = currentAttempt.getAndSet(null);
      if (attempt != null) {
        attempt.cancel();
      }
    }

    void setAttempt(AttemptHandle handle) {
      currentAttempt.set(handle);
      if (isDone()) {
        handle.cancel();
      }
    }

    void clearAttempt(AttemptHandle handle) {
      currentAttempt.compareAndSet(handle, null);
    }

    void setTimer(Pause.Handle handle) {
      if (handle == null) {
        return;
      }
      if (isDone()) {
        handle.cancel();
        return;
      }
      Pause.Handle previous = currentTimer.getAndSet(handle);
      if (previous != null && previous != handle) {
        previous.cancel();
      }
      if (isDone()) {
        handle.cancel();
      }
    }
  }
}
