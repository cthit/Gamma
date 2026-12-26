package it.chalmers.gamma.signin.methods;

import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.testing.Browser;
import it.chalmers.gamma.testing.Person;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.data.redis.core.RedisCallback;

class WhenASetupEndsTest extends SignInMethodsFixture {

  private static final String EXPIRED = "/login?sign-in-setup-expired";

  private enum End {
    TOO_LATE,
    LOCKED,
    SESSIONS_REVOKED,
    MADE_ADMIN
  }

  @ParameterizedTest
  @EnumSource
  void aSetupThatEndedChangesNothing(End end) {
    var alice = given.member("alice");
    var setup = setUpWithAdminLink(alice);
    end(setup, alice, end);

    var refused = refused(setup::setPassword);

    assertThat(refused.code()).isEqualTo("unauthenticated");
    assertThat(refused.location()).isEqualTo(EXPIRED);
    assertThat(stored(alice).password()).isNull();
  }

  @ParameterizedTest
  @EnumSource
  void loadingThePageOfASetupThatEndedSaysSo(End end) {
    var alice = given.member("alice");
    var setup = setUpWithAdminLink(alice);
    end(setup, alice, end);

    assertThat(setup.browser().get("/sign-in-setup").path()).isEqualTo(EXPIRED);

    assertThat(setup.browser().get(EXPIRED).status()).isEqualTo(200);
  }

  @ParameterizedTest
  @EnumSource
  void aSetupThatEndedDoesNotStandInTheWayOfANewLink(End end) {
    var alice = given.member("alice");
    var setup = setUpWithAdminLink(alice);
    end(setup, alice, end);

    assertThat(setup.browser().get("/admin-recovery").status()).isEqualTo(200);

    assertThat(setup.browser().get("/sign-in-setup").path()).isEqualTo("/login");
  }

  @Test
  void aSetupLastsFifteenMinutes() {
    var alice = given.member("alice");
    var setup = setUpWithEmail(alice);
    startedAgo(setup.browser(), Duration.ofMinutes(14));
    assertThat(setup.show().getCid()).isEqualTo("alice");

    startedAgo(setup.browser(), Duration.ofMinutes(16));

    assertThat(refused(setup::setPassword).location()).isEqualTo(EXPIRED);
    assertThat(stored(alice).password()).isNull();
    assertThat(refused(setup::show).location()).startsWith("/login?return-to=");
  }

  @Test
  void anExpiredSetupAddsNoPasskey() {
    var alice = given.member("alice");
    var setup = setUpWithEmail(alice);
    setup.show();
    startedAgo(setup.browser(), Duration.ofMinutes(16));

    assertThat(setup.browser().postJson("/webauthn/register/options", "").location())
        .endsWith(EXPIRED);
    assertThat(stored(alice).passkeys()).isEmpty();
  }

  @Test
  void anExpiredSetupIsNotInTheWayOfANewLink() {
    var alice = given.member("alice");
    var setup = setUpWithEmail(alice);
    startedAgo(setup.browser(), Duration.ofMinutes(16));
    String token = given.adminRecoveryLink(alice);

    assertThat(setup.browser().get("/admin-recovery?token=" + token).status()).isEqualTo(200);
    assertThat(setup.browser().post("/admin-recovery", "token", token).location())
        .endsWith("/sign-in-setup");

    assertThat(setup.show().getNeedsRecoveryKey()).isTrue();
  }

  @Test
  void anotherLinkDoesNotEndASetupThatIsStillGood() {
    var alice = given.member("alice");
    var setup = setUpWithEmail(alice);
    String token = given.adminRecoveryLink(given.member("bruno"));

    assertThat(setup.browser().get("/admin-recovery?token=" + token).location())
        .endsWith("/sign-in-setup");

    assertThat(setup.show().getCid()).isEqualTo("alice");
  }

  @Test
  void lockingTheAccountEndsTheSetupForGood() {
    var alice = given.member("alice");
    var setup = setUpWithEmail(alice);
    db.update("UPDATE g_user SET locked=true,sessions_revoked_at=now()");
    db.update("UPDATE g_user SET locked=false");

    assertExpired(setup, alice);
  }

  @Test
  void turningEmailRecoveryOffEndsOnlyASetupThatCameByEmail() {
    var alice = given.member("alice");
    var byEmail = setUpWithEmail(alice);
    var bruno = given.member("bruno");
    given.recoveryKey(bruno);
    var byKey = setUpWithRecoveryKey(bruno);
    db.update("UPDATE g_user SET email_recovery=false");

    assertExpired(byEmail, alice);
    assertThat(byKey.show().getNeedsRecoveryKey()).isTrue();
  }

  @Test
  void aSecondRecoveryEndsTheFirst() {
    var alice = given.member("alice");
    var first = setUpWithEmail(alice);

    var second = setUpWithEmail(alice);

    assertExpired(first, alice);
    second.setPassword();
    assertThat(stored(alice).password()).isNotNull();
  }

  @Test
  void aSetupBelongsToItsGenerationAlsoWhenTheClockOfTheDatabaseWentBack() {
    var alice = given.member("alice");
    db.update("UPDATE g_user SET sessions_revoked_at=now()+INTERVAL '1 day'");
    var first = setUpWithEmail(alice);
    assertThat(first.show().getDone()).isFalse();

    var second = setUpWithEmail(alice);

    assertExpired(first, alice);
    assertThat(second.show().getDone()).isFalse();
  }

  @Test
  void deletingTheAccountEndsTheSetup() {
    var setup = setUpWithEmail(given.member("alice"));
    db.update("DELETE FROM g_user");

    assertThat(refused(setup::show).location()).isEqualTo(EXPIRED);
  }

  private void end(SetupPage setup, Person person, End end) {
    switch (end) {
      case TOO_LATE -> startedAgo(setup.browser(), Duration.ofMinutes(15).plusSeconds(1));
      case LOCKED -> given.locked(person);
      case SESSIONS_REVOKED -> endSessions(person);
      case MADE_ADMIN -> given.adminRights(person);
    }
  }

  private void assertExpired(SetupPage setup, Person person) {
    assertThat(refused(setup::setPassword).location()).isEqualTo(EXPIRED);
    assertThat(stored(person).password()).isNull();
  }

  /**
   * Rewrites the only time in the stored sign-in of a setup. Java serializes an {@link Instant} as
   * a block of 13 bytes: the type 2, the seconds and the nanoseconds.
   */
  private void startedAgo(Browser browser, Duration ago) {
    byte[] session =
        ("spring:session:sessions:" + browser.sessionId()).getBytes(StandardCharsets.UTF_8);
    byte[] field = "sessionAttr:SPRING_SECURITY_CONTEXT".getBytes(StandardCharsets.UTF_8);
    redis.execute(
        (RedisCallback<Boolean>)
            connection -> {
              var stored = ByteBuffer.wrap(connection.hashCommands().hGet(session, field));
              int at = 0;
              while (stored.get(at) != 0x77 || stored.get(at + 1) != 13 || stored.get(at + 2) != 2)
                at++;
              stored.putLong(at + 3, Instant.now().minus(ago).getEpochSecond());
              return connection.hashCommands().hSet(session, field, stored.array());
            });
  }
}
