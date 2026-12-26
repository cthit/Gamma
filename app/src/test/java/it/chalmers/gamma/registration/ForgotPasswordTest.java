package it.chalmers.gamma.registration;

import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.testing.Background;
import it.chalmers.gamma.testing.Browser;
import it.chalmers.gamma.testing.Given;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/** Asking for a link that sets a new password. */
class ForgotPasswordTest extends RegistrationSteps {

  @Test
  void aMemberGetsALinkAtTheAddressOfTheAccount() {
    var alice = given.member("alice");

    forgotPassword("alice");
    String token = mailedToken(alice.email());

    var mail = lastMailTo(alice.email());
    assertThat(token).matches("[A-Za-z0-9]{72}");
    assertThat(mail.subject()).isEqualTo("Password reset for Account at IT division of Chalmers");
    assertThat(mail.body())
        .isEqualTo(
            """
            A password reset have been requested for this account, if you have not requested this mail, feel free to ignore it.
            The link is valid for 15 minutes. Click here to reset password:
            %s/forgot-password/finalize?token=%s
            """
                .formatted(Browser.ORIGIN, token));
    var options = openReset(token, browser());
    assertThat(options.getValid()).isTrue();
    assertThat(options.getCanSetUpPasskey()).isTrue();
    assertThat(options.getTrustedDays()).isEqualTo(30);
    assertThat(db.queryForObject("SELECT token FROM g_password_reset", String.class))
        .doesNotContain(token);
    assertThat(passwordWorks("alice", Given.PASSWORD)).isTrue();
  }

  @Test
  void upperAndLowerCaseDoNotMatter() {
    var alice = given.member("alice");
    db.update("UPDATE g_user SET email='Alice@Example.org' WHERE user_id=?", alice.uuid());
    var bruno = given.member("bruno");

    forgotPassword("aLICE@example.ORG");
    forgotPassword("BRUNO");

    assertThat(mailedToken("Alice@Example.org")).isNotEmpty();
    assertThat(mailedToken(bruno.email())).isNotEmpty();
  }

  /** Some were stored before the rules for a cid. */
  @Test
  void someoneWithAnOldCidGetsALink() {
    var bruno = given.member("bruno");
    db.update("UPDATE g_user SET cid='B.1' WHERE user_id=?", bruno.uuid());

    forgotPassword(bruno.email());

    assertThat(openReset(mailedToken(bruno.email()), browser()).getValid()).isTrue();
  }

  /** So nobody learns who has an account, or how they sign in. */
  @Test
  void whoeverMayNotResetAPasswordByEmailGetsTheSameSlowAnswerAndNoMail() {
    given.member("alice");
    given.lockedMember("locked");
    given.admin("admin");
    var recoveryOff = given.member("nomail");
    db.update("UPDATE g_user SET email_recovery=false WHERE user_id=?", recoveryOff.uuid());
    var unverified = given.member("unverified");
    db.update(
        "UPDATE g_user SET email_recovery_requires_verification=true WHERE user_id=?",
        unverified.uuid());

    var answers =
        Stream.of(
                "alice",
                "locked",
                "locked@example.org",
                "admin",
                "nomail",
                "unverified@example.org",
                "stranger",
                "stranger@example.org")
            .map(name -> timeOf(() -> forgotPassword(name)))
            .toList();

    assertThat(answers)
        .allSatisfy(time -> assertThat(time).isGreaterThanOrEqualTo(SHORTEST_SECRET_ANSWER));
    assertThat(waitingMail()).isEqualTo(1);
    assertThat(mailTo("alice@example.org")).hasSize(1);
    assertThat(count("g_password_reset")).isEqualTo(1);
    assertThat(redis.opsForValue().get(redis.keys("throttle:email:*").iterator().next()))
        .as("Mails that this address has caused today")
        .isEqualTo("1");
  }

  @Test
  void whatIsNeitherACidNorAnAddressIsAnErrorOfItsField() {
    var refused = refused(() -> forgotPassword("not valid!"));

    assertThat(refused.code()).isEqualTo("invalid_argument");
    assertThat(refused.fields())
        .containsOnlyKeys("cidOrEmail")
        .containsEntry("cidOrEmail", "Neither a valid cid or email");
  }

  @Test
  void anAccountGetsThreeLinksADayAndTheLastOneKeepsWorking() {
    var alice = given.member("alice");
    forgotPassword("alice");
    String first = mailedToken(alice.email());
    forgotPassword(alice.email());
    mailedToken(alice.email());
    forgotPassword("alice");
    String last = mailedToken(alice.email());

    forgotPassword(alice.email());

    assertThat(mailTo(alice.email())).hasSize(3);
    assertThat(resetWorks(first)).isFalse();
    assertThat(resetWorks(last)).isTrue();
  }

  @Test
  void aLinkThatReplacesAnOldOneWorksAsLongAsAnyOther() {
    var alice = given.member("alice");
    forgotPassword("alice");
    mailedToken(alice.email());
    db.update("UPDATE g_password_reset SET created_at=now()-interval '14 minutes'");

    forgotPassword("alice");
    String token = mailedToken(alice.email());
    db.update("UPDATE g_password_reset SET created_at=created_at-interval '14 minutes'");

    assertThat(resetWorks(token)).isTrue();
  }

  @Test
  void onlyTheNewestLinkIsMailedWhenTheMailServerWasDown() {
    var alice = given.member("alice");
    String first = resetLinkWithUndeliveredMail(alice);

    forgotPassword("alice");
    assertThat(resetWorks(first)).isFalse();

    var mail = mailTo(alice.email());
    assertThat(mail).hasSize(1);
    assertThat(resetWorks(mail.getFirst().find("token=(\\w+)"))).isTrue();
  }

  @Test
  void aLinkWorksForFifteenMinutes() {
    String live = given.passwordResetLink(given.member("alice"));
    String expired = given.passwordResetLink(given.member("bruno"));
    db.update("UPDATE g_password_reset SET created_at=now()-interval '14 minutes 30 seconds'");
    db.update(
        """
        UPDATE g_password_reset SET created_at=now()-interval '15 minutes 1 second'
        WHERE user_id=(SELECT user_id FROM g_user WHERE cid='bruno')
        """);

    assertThat(resetWorks(live)).isTrue();
    assertThat(resetWorks(expired)).isFalse();

    jobs.removeExpiredLinks();
    jobs.removeExpiredLinks();
    assertThat(count("g_password_reset")).isEqualTo(1);
    assertThat(resetWorks(live)).isTrue();
  }

  @Test
  void aNewLinkWorksForItsOwnFifteenMinutes() {
    var alice = given.member("alice");
    given.passwordResetLink(alice);
    db.update("UPDATE g_password_reset SET created_at=now()-interval '16 minutes'");

    forgotPassword("alice");

    assertThat(resetWorks(mailedToken(alice.email()))).isTrue();
  }

  @Test
  void aLinkOfAnEarlierSessionGenerationIsDeadAndCleanedUp() {
    String token = given.passwordResetLink(given.member("alice"));
    db.update("UPDATE g_password_reset SET session_generation=session_generation+1");

    assertThat(resetWorks(token)).isFalse();

    jobs.removeExpiredLinks();
    assertThat(count("g_password_reset")).isZero();
  }

  @Test
  void aLinkIsMadeForTheAccountAsItIsWhenTheRequestGetsToIt() {
    given.member("alice");
    given.member("bruno");
    var cecil = given.member("cecil");

    try (var lock = hold("SELECT 1 FROM g_user FOR UPDATE")) {
      var requests =
          Stream.of("alice", "bruno@example.org", "cecil")
              .map(name -> lock.next(() -> forgotPassword(name)))
              .toList();
      lock.db().update("UPDATE g_user SET locked=true WHERE cid='alice'");
      lock.db().update("UPDATE g_user SET email=cid || '@example.net' WHERE cid<>'alice'");
      lock.commit();
      requests.forEach(Background::answer);
    }

    assertThat(waitingMail()).isEqualTo(1);
    assertThat(mailTo("cecil@example.net")).hasSize(1);
    assertThat(db.queryForList("SELECT user_id::text FROM g_password_reset", String.class))
        .containsExactly(cecil.id());
  }

  @Test
  void theOldLinkStaysWhenTheMailWithANewOneCannotBeQueued() {
    var alice = given.member("alice");
    String token = given.passwordResetLink(alice);

    try (var _ = failing("INSERT ON g_notification_outbox")) {
      var refused = refused(() -> forgotPassword("alice"));
      assertThat(refused.code()).isEqualTo("internal");
      assertThat(refused.text()).isEqualTo("Something went wrong. Try again.");
    }

    assertThat(resetWorks(token)).isTrue();
  }
}
