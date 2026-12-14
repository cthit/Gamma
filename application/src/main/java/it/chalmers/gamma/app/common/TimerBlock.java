package it.chalmers.gamma.app.common;

import java.security.SecureRandom;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class TimerBlock {
  private static final Logger LOGGER = LoggerFactory.getLogger(TimerBlock.class);
  private static final SecureRandom RANDOM = new SecureRandom();

  private final long minExecutionTimeInMillis;

  private TimerBlock(long minExecutionTimeInMillis) {
    this.minExecutionTimeInMillis = minExecutionTimeInMillis;
  }

  public static TimerBlock minimum(long minExecutionTimeInMillis) {
    return new TimerBlock(minExecutionTimeInMillis);
  }

  public void execute(Runnable block) {
    long startTime = System.nanoTime();
    try {
      block.run();
    } finally {
      long actualExecutionTimeInMillis =
          TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startTime);
      long randomDelay = minExecutionTimeInMillis + RANDOM.nextLong(minExecutionTimeInMillis / 2);

      if (actualExecutionTimeInMillis < randomDelay) {
        try {
          long remainingTimeInMillis = randomDelay - actualExecutionTimeInMillis;
          TimeUnit.MILLISECONDS.sleep(remainingTimeInMillis);
        } catch (InterruptedException interrupted) {
          Thread.currentThread().interrupt();
          LOGGER.warn("Exception occurred during delay: {}", interrupted.getMessage());
        }
      } else {
        LOGGER.warn(
            "Block execution took longer than expected: {} milliseconds.",
            actualExecutionTimeInMillis);
      }
    }
  }
}
