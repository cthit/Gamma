package it.chalmers.gamma.signin;

import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.testing.Browser;
import it.chalmers.gamma.testing.GammaTest;
import it.chalmers.gamma.testing.Given;
import it.chalmers.gamma.testing.Page;
import it.chalmers.gamma.testing.Person;
import it.chalmers.gamma.testing.Refused;
import it.chalmers.gamma.testing.StoredMasterSecret;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.HexFormat;
import org.springframework.jdbc.core.JdbcTemplate;

/** The sign-in forms, and ways to make what they stored old or broken. */
abstract class SignInTest extends GammaTest {

  static Page enterPassword(Browser browser, Person person) {
    return browser.enterPassword(person.cid(), Given.PASSWORD);
  }

  /** A new browser where the person has only entered their password. */
  final Browser withPassword(Person person) {
    var browser = browser();
    assertThat(enterPassword(browser, person).path()).isEqualTo("/");
    return browser;
  }

  static Page enterEmailCode(Browser browser, String code) {
    return browser.post("/login/email", "code", code);
  }

  static Page enterTotp(Browser browser, String code) {
    return browser.post("/login/totp", "code", code);
  }

  final Person memberWithTotp(String cid) {
    var person = given.member(cid);
    given.authenticatorApp(person);
    return person;
  }

  final void forgetUsedTotpCodes(Person person) {
    db.update("UPDATE g_user_totp SET last_used_time_step=0 WHERE user_id=?", person.uuid());
  }

  final void passwordless(Person person) {
    given.passkey(person);
    given.noPassword(person);
  }

  /** Ends all sessions of the person, as changing the password and the like does. */
  final void revokeSessions(Person person) {
    db.update(
        "UPDATE g_user SET sessions_revoked_at=clock_timestamp() WHERE user_id=?", person.uuid());
  }

  /**
   * The same in a database from before sessions had generations, where every factor from before the
   * time is refused.
   */
  static void revokedBeforeGenerations(JdbcTemplate db, Person person) {
    db.update(
        "UPDATE g_user SET sessions_revoked_at=clock_timestamp() WHERE user_id=?", person.uuid());
    db.update("UPDATE g_user SET session_generation=0 WHERE user_id=?", person.uuid());
  }

  /**
   * Decides the next code that this browser is mailed, and when it says it was mailed. Two requests
   * at the same time share a code through this key.
   */
  final void nextEmailCode(Browser browser, Person person, String code, Duration ago) {
    String email =
        db.queryForObject("SELECT email FROM g_user WHERE user_id=?", String.class, person.uuid());
    redis
        .opsForValue()
        .set(
            "issued-code:"
                + sha256("sign-in:" + person.uuid() + ":" + browser.sessionId() + ":" + email),
            code + ":" + Instant.now().minus(ago).toEpochMilli(),
            Duration.ofSeconds(25));
  }

  /** As if 25 seconds passed, after which another request gets another code. */
  final void forgetIssuedCodes() {
    redis.delete(redis.keys("issued-code:*"));
  }

  final StoredSession stored(Browser browser) {
    return new StoredSession(redis.getConnectionFactory(), browser.sessionId());
  }

  final StoredSecrets secrets() {
    return new StoredSecrets(StoredMasterSecret.of(db));
  }

  final String throttle(String key) {
    return redis.opsForValue().get("throttle:" + key);
  }

  final void throttle(String key, int count) {
    redis.opsForValue().set("throttle:" + key, Integer.toString(count), Duration.ofDays(1));
  }

  /** The page an RPC was refused with, without the random id that remembers where it came from. */
  static String step(Refused refused) {
    return refused.location().replaceFirst("[?&]return-to=[\\w-]{24}$", "");
  }

  static String sha256(String value) {
    try {
      return HexFormat.of()
          .formatHex(
              MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8)));
    } catch (GeneralSecurityException error) {
      throw new IllegalStateException(error);
    }
  }
}
