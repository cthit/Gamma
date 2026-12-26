package it.chalmers.gamma.testing;

import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/** A call that runs at the same time as the test. Start one with {@link GammaTest#inBackground}. */
public record Background<T>(CompletableFuture<T> future) {

  private static final Executor THREADS = Executors.newVirtualThreadPerTaskExecutor();
  private static final Set<Background<?>> RUNNING = ConcurrentHashMap.newKeySet();

  static <T> Background<T> start(Callable<? extends T> call) {
    var future = new CompletableFuture<T>();
    var started = new Background<T>(future);
    RUNNING.add(started);
    THREADS.execute(() -> {
      try {
        future.complete(call.call());
      } catch (Throwable error) {
        future.completeExceptionally(error);
      } finally {
        RUNNING.remove(started);
      }
    });
    return started;
  }

  /** Nothing that one test started may go on during the next. */
  static void awaitAll() {
    RUNNING.forEach(Background::await);
  }

  /** What the call returned. Throws what the call threw. */
  public T answer() {
    try {
      return this.future.orTimeout(30, TimeUnit.SECONDS).join();
    } catch (CompletionException error) {
      if (error.getCause() instanceof RuntimeException cause) throw cause;
      if (error.getCause() instanceof Error cause) throw cause;
      throw error;
    }
  }

  /** "done", or the code of the refusal, for calls of which only some may succeed. */
  public String outcome() {
    try {
      answer();
      return "done";
    } catch (Refused refused) {
      return refused.code();
    }
  }

  public boolean isDone() {
    return this.future.isDone();
  }

  void await() {
    this.future.exceptionally(error -> null).orTimeout(30, TimeUnit.SECONDS).join();
  }
}
