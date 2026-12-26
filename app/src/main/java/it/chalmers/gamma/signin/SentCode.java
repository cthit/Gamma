package it.chalmers.gamma.signin;

import java.io.Serializable;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import org.jspecify.annotations.Nullable;

/** Six digits that are mailed to someone, who enters them to show that the address is theirs. */
public record SentCode(String code, Instant sentAt) implements Serializable {

  public static final Duration VALIDITY = Duration.ofMinutes(10);

  static final Duration RESEND_AFTER = Duration.ofSeconds(30);

  private static final SecureRandom RANDOM = new SecureRandom();

  public static SentCode generate() {
    return new SentCode(
        "%06d".formatted(RANDOM.nextInt(1_000_000)), Instant.now().truncatedTo(ChronoUnit.MILLIS));
  }

  public Duration usableFor(Instant now) {
    return Duration.between(now, this.sentAt.plus(VALIDITY));
  }

  public boolean isExpired(Instant now) {
    return !now.isBefore(this.sentAt.plus(VALIDITY));
  }

  public boolean canResend(Instant now) {
    return isExpired(now) || !now.isBefore(this.sentAt.plus(RESEND_AFTER));
  }

  public boolean matches(@Nullable String typed) {
    String digits = typed == null ? "" : typed.replace(" ", "");
    return MessageDigest.isEqual(
        this.code.getBytes(StandardCharsets.US_ASCII), digits.getBytes(StandardCharsets.US_ASCII));
  }

  /** Must not end up in a log. */
  @Override
  public String toString() {
    return "SentCode[sentAt=" + this.sentAt + "]";
  }
}
