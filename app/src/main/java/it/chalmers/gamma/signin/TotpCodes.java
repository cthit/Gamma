package it.chalmers.gamma.signin;

import com.eatthepath.otp.TimeBasedOneTimePasswordGenerator;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.InvalidKeyException;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.OptionalLong;
import javax.crypto.spec.SecretKeySpec;
import org.apache.commons.codec.binary.Base32;

/**
 * The six digits an authenticator app shows (TOTP, RFC 6238).
 *
 * <p>App and Gamma share a secret. Both make a code from it and the time step, which is the number
 * of half minutes since 1970.
 */
public final class TotpCodes {

  private static final String ISSUER = "Gamma";
  private static final int SECRET_BYTES = 20;

  /** How many time steps the clock of the phone may be wrong. */
  private static final int ALLOWED_DRIFT = 1;

  private static final SecureRandom RANDOM = new SecureRandom();
  private static final TimeBasedOneTimePasswordGenerator GENERATOR =
      new TimeBasedOneTimePasswordGenerator();
  private static final long TIME_STEP_SECONDS = GENERATOR.getTimeStep().toSeconds();

  private TotpCodes() {}

  public static TotpSecret generateSecret() {
    byte[] secret = new byte[SECRET_BYTES];
    RANDOM.nextBytes(secret);
    return new TotpSecret(new Base32().encodeToString(secret).replace("=", ""));
  }

  static long timeStep(Instant time) {
    return time.getEpochSecond() / TIME_STEP_SECONDS;
  }

  /** The time step whose code this is, or empty if it is wrong or too old. */
  public static OptionalLong matchingTimeStep(TotpSecret secret, String code, Instant now) {
    String digits = code.replaceAll("\\s", "");
    var key = new SecretKeySpec(new Base32().decode(secret.value()), GENERATOR.getAlgorithm());
    long current = timeStep(now);
    var match = OptionalLong.empty();
    // All are compared, so that the time it takes does not tell which one it was.
    for (long step = current - ALLOWED_DRIFT; step <= current + ALLOWED_DRIFT; step++) {
      if (isCodeOf(step, key, digits) && match.isEmpty()) match = OptionalLong.of(step);
    }
    return match;
  }

  private static boolean isCodeOf(long timeStep, SecretKeySpec key, String digits) {
    try {
      var time = Instant.ofEpochSecond(timeStep * TIME_STEP_SECONDS);
      return GENERATOR.validateOneTimePassword(key, time, digits);
    } catch (InvalidKeyException failure) {
      throw new IllegalStateException("The TOTP secret could not be used as a key", failure);
    }
  }

  /** What the QR code says, for the app to scan. */
  public static String otpauthUri(TotpSecret secret, String accountName) {
    return "otpauth://totp/%s:%s?secret=%s&issuer=%s&algorithm=SHA1&digits=%d&period=%d"
        .formatted(
            encode(ISSUER),
            encode(accountName),
            secret.value(),
            encode(ISSUER),
            GENERATOR.getPasswordLength(),
            TIME_STEP_SECONDS);
  }

  private static String encode(String value) {
    return URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+", "%20");
  }
}
