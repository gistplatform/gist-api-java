package com.getgist.api;

import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.function.Function;

/** CompletableFuture helpers that preserve cancellation propagation to the underlying operation. */
final class Futures {
  private Futures() {
  }

  static <T, R> CompletableFuture<R> map(
      CompletableFuture<T> source, Function<? super T, ? extends R> mapper) {
    CompletableFuture<R> result = new CompletableFuture<>();
    // A caller can also end the mapped operation with orTimeout or completeOnTimeout.
    result.whenComplete((value, error) -> {
      if (!source.isDone()) {
        source.cancel(true);
      }
    });
    source.whenComplete((value, error) -> {
      if (result.isDone()) {
        return;
      }
      if (error != null) {
        Throwable cause = unwrap(error);
        if (cause instanceof CancellationException) {
          result.cancel(true);
        } else {
          result.completeExceptionally(cause);
        }
        return;
      }
      try {
        result.complete(mapper.apply(value));
      } catch (Throwable thrown) {
        result.completeExceptionally(thrown);
      }
    });
    return result;
  }

  private static Throwable unwrap(Throwable error) {
    Throwable current = error;
    int depth = 0;
    while (current instanceof CompletionException
        && current.getCause() != null
        && depth < 32) {
      current = current.getCause();
      depth++;
    }
    return current;
  }
}
