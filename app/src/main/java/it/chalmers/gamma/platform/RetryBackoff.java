package it.chalmers.gamma.platform;

public final class RetryBackoff {
  private static final int INITIAL_SECONDS = 5;
  private static final int MAX_SECONDS = 15 * 60;

  private RetryBackoff() {}

  public static int secondsAfterFailure(int attempt) {
    int seconds = INITIAL_SECONDS;
    for (int failure = 1; failure < attempt && seconds < MAX_SECONDS; failure++) {
      seconds *= 2;
    }
    return Math.min(seconds, MAX_SECONDS);
  }
}
