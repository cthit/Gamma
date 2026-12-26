package it.chalmers.gamma.accounts;

import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.testing.Browser;
import it.chalmers.gamma.testing.GammaTest;
import it.chalmers.gamma.testing.Given;
import it.chalmers.gamma.testing.Person;
import java.time.Duration;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Asking for a new email. {@link ConfirmingEmailTest} is about the link that is mailed. */
class ChangingEmailTest extends GammaTest {

  private static final String NEW = "new@example.org";
  private static final Map<String, String> TAKEN =
      Map.of("newEmail", "Another account already uses this email");
  private static final Map<String, String> TOO_MANY =
      Map.of("newEmail", "Too many email change requests, please try again tomorrow");

  private Person bob;
  private OwnAccount own;

  @BeforeEach
  void someoneIsSignedIn() {
    this.bob = given.member("bobby");
    this.own = new OwnAccount(signIn(bob));
  }

  @Test
  void aLinkIsMailedToTheNewAddressAndTheOldOneStaysUntilItIsUsed() {
    own.changeEmail(NEW, Given.PASSWORD);

    var mail = lastMailTo(NEW);
    var token = mail.find("token=(\\S+)");
    assertThat(mail.subject()).isEqualTo("Confirm your new email at the IT division of Chalmers");
    assertThat(mail.body())
        .isEqualTo(
            """
            Someone asked to use this email for an account at the IT division of Chalmers.
            If that was you, open the link below while signed in to confirm it. The link is valid for 60 minutes.
            %s/me/confirm-email?token=%s

            If you didn't ask for this, you can ignore this mail and nothing will change.
            """
                .formatted(Browser.ORIGIN, token));
    assertThat(tablesWith(token)).isEmpty();
    assertThat(own.show().getEmail()).isEqualTo("bobby@example.org");
    assertThat(mailTo("bobby@example.org")).isEmpty();
  }

  @Test
  void aWrongPasswordMailsNothing() {
    for (String wrong : new String[] {"", "wrong horse battery"}) {
      var refused = refused(() -> own.changeEmail(NEW, wrong));

      assertThat(refused.code()).isEqualTo("invalid_argument");
      assertThat(refused.fields()).isEqualTo(Map.of("currentPassword", "Password is not correct"));
    }
    assertThat(mailTo(NEW)).isEmpty();
  }

  @Test
  void withoutThePasswordNobodyLearnsWhichAddressesHaveAnAccount() {
    given.member("carol");

    for (String email : new String[] {"carol@example.org", "bobby@example.org", NEW}) {
      var refused = refused(() -> own.changeEmail(email, "wrong horse battery"));

      assertThat(refused.fields()).isEqualTo(Map.of("currentPassword", "Password is not correct"));
    }
  }

  @Test
  void whatIsNotAnEmailIsRefusedBeforeThePasswordIsLookedAt() {
    var refused = refused(() -> own.changeEmail("new@example", "wrong"));

    assertThat(refused.fields()).isEqualTo(Map.of("newEmail", "Does not look like a valid email"));
    assertThat(redis.keys("throttle:*")).isEmpty();
  }

  @Test
  void theSameAddressIsNoNewAddressHoweverItIsSpelled() {
    for (String same : new String[] {"bobby@example.org", "Bobby@Example.ORG"}) {
      var refused = refused(() -> own.changeEmail(same, Given.PASSWORD));

      assertThat(refused.fields()).isEqualTo(Map.of("newEmail", "This is already your email"));
    }
  }

  @Test
  void theSameAddressCanBeVerifiedAfterAnAdminSetIt() {
    var admin = Users.of(signIn(given.admin("alice")));
    admin.save(admin.open(bob).setEmail("right@example.org"));

    own.changeEmail("right@example.org", Given.PASSWORD);
    own.confirmEmail(lastMailTo("right@example.org").find("token=(\\S+)"));

    assertThat(own.show().getRecoveryEmailUnverified()).isFalse();
    assertThat(admin.account(bob).getSignInMethods().getEmailRecovery()).isTrue();
  }

  @Test
  void theAddressOfALockedAccountIsTakenAndCostsNoMail() {
    given.lockedMember("carol");

    var refused = refused(() -> own.changeEmail("CAROL@example.org", Given.PASSWORD));

    assertThat(refused.fields()).isEqualTo(TAKEN);
    assertThat(mailTo("CAROL@example.org")).isEmpty();
    assertThat(redis.keys("throttle:email:*")).isEmpty();
    assertThat(redis.hasKey("throttle:" + bob.id() + "-email-change")).isFalse();
    assertThat(count("g_email_change")).isZero();
  }

  @Test
  void onlyTheLastLinkWorks() {
    own.changeEmail("first@example.org", Given.PASSWORD);
    var first = lastMailTo("first@example.org").find("token=(\\S+)");

    own.changeEmail("second@example.org", Given.PASSWORD);

    assertThat(own.openEmailLink(first).getValid()).isFalse();
    var second = lastMailTo("second@example.org").find("token=(\\S+)");
    assertThat(own.openEmailLink(second).getNewEmail()).isEqualTo("second@example.org");
  }

  @Test
  void aLinkThatReplacesAnOldOneWorksAsLongAsAnyOther() {
    own.changeEmail(NEW, Given.PASSWORD);
    db.update("UPDATE g_email_change SET created_at=now()-INTERVAL '59 minutes'");

    own.changeEmail(NEW, Given.PASSWORD);
    db.update("UPDATE g_email_change SET created_at=created_at-INTERVAL '59 minutes'");

    var link = lastMailTo(NEW).find("token=(\\S+)");
    assertThat(own.openEmailLink(link).getNewEmail()).isEqualTo(NEW);
  }

  @Test
  void passwordsCanBeGuessedOnlyTenTimesADay() {
    var attempts = "throttle:" + bob.id() + "-email-change-attempt";
    refused(() -> own.changeEmail(NEW, "wrong"));
    assertThat(redis.opsForValue().get(attempts)).isEqualTo("1");
    assertThat(redis.getExpire(attempts)).isBetween(86_000L, 86_400L);
    redis.opsForValue().set(attempts, "9");

    assertThat(refused(() -> own.changeEmail(NEW, "wrong")).fields())
        .containsOnlyKeys("currentPassword");
    var refused = refused(() -> own.changeEmail(NEW, Given.PASSWORD));

    assertThat(refused.fields()).isEqualTo(TOO_MANY);
    assertThat(mailTo(NEW)).isEmpty();
  }

  @Test
  void fiveLinksADayAreMailedToOnePersonAndTheLastOneStaysUsable() {
    own.changeEmail(NEW, Given.PASSWORD);
    var link = lastMailTo(NEW).find("token=(\\S+)");
    var requests = "throttle:" + bob.id() + "-email-change";
    assertThat(redis.opsForValue().get(requests)).isEqualTo("1");
    redis.opsForValue().set(requests, "5");

    var refused = refused(() -> own.changeEmail("other@example.org", Given.PASSWORD));

    assertThat(refused.fields()).isEqualTo(TOO_MANY);
    assertThat(redis.opsForValue().get(redis.keys("throttle:email:*").iterator().next()))
        .as("Mails that this address has caused today")
        .isEqualTo("1");
    assertThat(own.openEmailLink(link).getNewEmail()).isEqualTo(NEW);
  }

  @Test
  void fiveLinksADayAreMailedForOneAddressOnTheInternet() {
    own.changeEmail(NEW, Given.PASSWORD);
    var link = lastMailTo(NEW).find("token=(\\S+)");
    var ofThisComputer = redis.keys("throttle:email:*");
    assertThat(ofThisComputer).hasSize(1);
    redis.opsForValue().set(ofThisComputer.iterator().next(), "5");
    var carol = new OwnAccount(signIn(given.member("carol")));

    var ofCarol = refused(() -> carol.changeEmail("carola@example.org", Given.PASSWORD));
    var ofBob = refused(() -> own.changeEmail("other@example.org", Given.PASSWORD));

    assertThat(ofCarol.fields()).isEqualTo(TOO_MANY);
    assertThat(ofBob.fields()).isEqualTo(TOO_MANY);
    assertThat(own.openEmailLink(link).getValid()).isTrue();
  }

  @Test
  void whenTheMailCannotBeQueuedTheOldLinkStaysUsable() {
    own.changeEmail(NEW, Given.PASSWORD);
    var link = lastMailTo(NEW).find("token=(\\S+)");

    try (var _ = failing("INSERT ON g_notification_outbox")) {
      var refused = refused(() -> own.changeEmail("other@example.org", Given.PASSWORD));

      assertThat(refused.code()).isEqualTo("internal");
    }

    assertThat(own.openEmailLink(link).getNewEmail()).isEqualTo(NEW);
  }

  @Test
  void aPasswordChangedMeanwhileStopsTheRequest() {
    refusedWhenMeanwhile("UPDATE g_user SET password=NULL,version=version+1 WHERE user_id=?");
  }

  @Test
  void anAdminWhoCorrectsTheAccountMeanwhileStopsTheRequest() {
    refusedWhenMeanwhile(
        "UPDATE g_user SET email='corrected@example.org',version=version+1 WHERE user_id=?");
  }

  @Test
  void aSessionThatIsRevokedMeanwhileStopsTheRequest() {
    refusedWhenMeanwhile("UPDATE g_user SET sessions_revoked_at=now() WHERE user_id=?");
  }

  @Test
  void anAccountThatIsLockedMeanwhileStopsTheRequest() {
    refusedWhenMeanwhile("UPDATE g_user SET locked=true WHERE user_id=?");
  }

  private void refusedWhenMeanwhile(String change) {
    var refused =
        refused(() ->
            hold(bob)
                .during(
                    () -> own.changeEmail(NEW, Given.PASSWORD),
                    other -> other.update(change, bob.uuid())));

    assertThat(refused.code()).isEqualTo("permission_denied");
    assertThat(count("g_email_change")).isZero();
    assertThat(mailTo(NEW)).isEmpty();
  }

  @Test
  void someoneWithoutAPasswordHasToHaveShownTheirPasskeyJustNow() {
    given.passkey(bob);
    given.noPassword(bob);
    var earlier = new OwnAccount(signIn(bob, Duration.ofMinutes(15)));

    var refused = refused(() -> earlier.changeEmail(NEW, ""));

    assertThat(refused.code()).isEqualTo("unauthenticated");
    assertThat(refused.location()).startsWith("/login/confirm?return-to=");
    assertThat(redis.keys("throttle:*")).isEmpty();
    new OwnAccount(signIn(bob)).changeEmail(NEW, "");
    assertThat(mailTo(NEW)).hasSize(1);
  }

  @Test
  void someoneWithAPasswordMayHaveSignedInEarlier() {
    new OwnAccount(signedInEarlier(bob)).changeEmail(NEW, Given.PASSWORD);

    assertThat(mailTo(NEW)).hasSize(1);
  }
}
