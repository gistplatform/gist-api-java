package com.getgist.api;

import com.github.tomakehurst.wiremock.WireMockServer;
import com.github.tomakehurst.wiremock.core.WireMockConfiguration;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

final class TestSupport {
  static final String TOKEN = "tok";

  private TestSupport() {
  }

  static ClientConfig config(String baseUrl, int maxRetries) {
    return config(TOKEN, baseUrl, Duration.ofSeconds(2), Duration.ofSeconds(2), maxRetries);
  }

  static ClientConfig config(String token, String baseUrl, int maxRetries) {
    return config(token, baseUrl, Duration.ofSeconds(2), Duration.ofSeconds(2), maxRetries);
  }

  static ClientConfig config(
      String token, String baseUrl, Duration openTimeout, Duration readTimeout, int maxRetries) {
    return new ClientConfig(token, baseUrl, openTimeout, readTimeout, maxRetries);
  }

  static Transport transport(ClientConfig config, RecordingPause pause) {
    return transport(config, Clock.systemUTC(), 0.0, pause);
  }

  static Transport transport(
      ClientConfig config, Clock clock, double jitter, Transport.Pause pause) {
    return new Transport(config, new Transport.Hooks(clock, () -> jitter, pause));
  }

  static Transport.Hooks hooks(RecordingPause pause) {
    return new Transport.Hooks(Clock.systemUTC(), () -> 0.0, pause);
  }

  static GistClient.Builder clientBuilder(
      String baseUrl, int maxRetries, RecordingPause pause) {
    return GistClient.builder()
        .accessToken(TOKEN)
        .baseUrl(baseUrl)
        .openTimeout(Duration.ofSeconds(2))
        .readTimeout(Duration.ofSeconds(2))
        .maxRetries(maxRetries)
        .hooks(hooks(pause));
  }

  static Map<String, Object> map(Object... keyValues) {
    if (keyValues.length % 2 != 0) {
      throw new IllegalArgumentException("map requires key/value pairs");
    }
    Map<String, Object> result = new LinkedHashMap<>();
    for (int i = 0; i < keyValues.length; i += 2) {
      result.put((String) keyValues[i], keyValues[i + 1]);
    }
    return result;
  }

  static WireMockServer startServer() {
    WireMockServer server = new WireMockServer(
        WireMockConfiguration.options().dynamicPort().bindAddress("127.0.0.1"));
    server.start();
    return server;
  }

  static final class RecordingPause implements Transport.Pause {
    final List<Duration> delays = Collections.synchronizedList(new ArrayList<>());
    final List<Runnable> queued = Collections.synchronizedList(new ArrayList<>());
    final List<PauseHandle> handles = Collections.synchronizedList(new ArrayList<>());
    private final CountDownLatch scheduled = new CountDownLatch(1);
    volatile boolean inline = true;

    @Override
    public Handle schedule(Duration delay, Runnable task) {
      delays.add(delay);
      PauseHandle handle = new PauseHandle();
      handles.add(handle);
      if (inline) {
        task.run();
      } else {
        queued.add(task);
      }
      scheduled.countDown();
      return handle;
    }

    boolean awaitScheduled(long timeout, TimeUnit unit) throws InterruptedException {
      return scheduled.await(timeout, unit);
    }

    void clear() {
      delays.clear();
      queued.clear();
      handles.clear();
    }

    void runQueued() {
      List<Runnable> snapshot;
      synchronized (queued) {
        snapshot = new ArrayList<>(queued);
        queued.clear();
      }
      for (Runnable runnable : snapshot) {
        runnable.run();
      }
    }

    boolean allHandlesCancelled() {
      synchronized (handles) {
        for (PauseHandle handle : handles) {
          if (!handle.cancelled.get()) {
            return false;
          }
        }
        return true;
      }
    }
  }

  static final class PauseHandle implements Transport.Pause.Handle {
    final AtomicBoolean cancelled = new AtomicBoolean();

    @Override
    public void cancel() {
      cancelled.set(true);
    }
  }
}
