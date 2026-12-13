package it.chalmers.gamma.adapter.secondary.jdbc;

import java.util.Arrays;
import java.util.Locale;
import java.util.function.IntConsumer;

public final class Benchmark {
  private Benchmark() {}

  public static void measure(String name, Runnable operation) {
    measure(name, ignored -> operation.run());
  }

  public static void measure(String name, IntConsumer operation) {
    int warmups = 5;
    for (int i = 0; i < warmups; i++) operation.accept(i);
    long[] samples = new long[40];
    for (int i = 0; i < samples.length; i++) {
      long start = System.nanoTime();
      operation.accept(i + warmups);
      samples[i] = System.nanoTime() - start;
    }
    Arrays.sort(samples);
    System.out.printf(
        Locale.ROOT, "%s p50 %.2f ms p95 %.2f ms%n", name, samples[19] / 1e6, samples[37] / 1e6);
  }
}
