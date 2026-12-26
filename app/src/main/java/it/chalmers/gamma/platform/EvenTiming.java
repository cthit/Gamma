package it.chalmers.gamma.platform;

import java.security.SecureRandom;
import java.time.Duration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Makes an answer take about as long whatever happened, so that its time does not tell whether an
 * account exists.
 */
@Component
public class EvenTiming {

  private static final Logger LOGGER = LoggerFactory.getLogger(EvenTiming.class);
  private static final SecureRandom RANDOM = new SecureRandom();

  private final Duration shortest;

  EvenTiming(@Value("${application.shortest-secret-answer:3s}") Duration shortest) {
    this.shortest = shortest;
  }

  public void run(Runnable work) {
    long start = System.nanoTime();
    try {
      work.run();
    } finally {
      waitUntil(start + this.shortest.toNanos() + RANDOM.nextLong(this.shortest.toNanos() / 2));
    }
  }

  private static void waitUntil(long end) {
    long left = end - System.nanoTime();
    if (left <= 0) {
      LOGGER.warn("An answer took longer than the time that hides what it did");
      return;
    }
    try {
      Thread.sleep(Duration.ofNanos(left));
    } catch (InterruptedException interrupted) {
      Thread.currentThread().interrupt();
      LOGGER.warn("An answer was sent before the time that hides what it did");
    }
  }
}
