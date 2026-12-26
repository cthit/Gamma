package it.chalmers.gamma.accounts;

import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.testing.Browser;
import it.chalmers.gamma.testing.GammaTest;
import it.chalmers.gamma.testing.Given;
import it.chalmers.gamma.testing.Person;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class ConfirmingEmailTest extends GammaTest {

  private static final String NEW = "new@example.org";
  private static final String BAD_LINK =
      "The confirmation link is invalid, has expired or has already been used. Make sure you are"
          + " signed in to the account that asked for the change, or ask for a new link from your"
          + " account page.";
  private static final String TAKEN =
      "Another account started using this email, so it could not be changed.";

  private Person bob;
  private Browser browser;
  private OwnAccount own;
  private String token;

  @BeforeEach
  void someoneAskedForAnotherEmail() {
    this.bob = given.member("bobby");
    this.browser = signIn(bob);
    this.own = new OwnAccount(browser);
    own.changeEmail(NEW, Given.PASSWORD);
    this.token = lastMailTo(NEW).find("token=(\\S+)");
  }

  @Test
  void theLinkShowsAndThenSetsTheNewEmail() {
    assertThat(own.openEmailLink(token).getNewEmail()).isEqualTo(NEW);
    assertThat(own.show().getEmail()).isEqualTo("bobby@example.org");

    assertThat(own.confirmEmail(token)).isEqualTo(NEW);

    assertThat(own.show().getEmail()).isEqualTo(NEW);
    assertThat(browser.session().hasUser()).isTrue();
    assertThat(Passwords.accepted(browser(), NEW, Given.PASSWORD)).isTrue();
    assertThat(Passwords.accepted(browser(), "bobby@example.org", Given.PASSWORD)).isFalse();
  }

  @Test
  void theOldAddressIsToldOfTheChange() {
    own.confirmEmail(token);

    assertThat(mailTo("bobby@example.org"))
        .singleElement()
        .satisfies(mail -> {
          assertThat(mail.subject())
              .isEqualTo("Your email at the IT division of Chalmers was changed");
          assertThat(mail.body())
              .isEqualTo(
                  """
                  The email for the account bobby at the IT division of Chalmers was changed from this address to new@example.org.
                  If you didn't do this, contact ita@chalmers.it as soon as possible.
                  """);
        });
    assertThat(mailTo(NEW)).hasSize(1);
  }

  @Test
  void theLinkWorksOnce() {
    own.confirmEmail(token);

    refusesTheLink(own);
  }

  @Test
  void theLinkWorksOnlyForWhoAskedForIt() {
    var carol = new OwnAccount(signIn(given.member("carol")));

    refusesTheLink(carol);

    assertThat(carol.show().getEmail()).isEqualTo("carol@example.org");
    assertThat(own.confirmEmail(token)).isEqualTo(NEW);
  }

  @Test
  void theLinkWorksForAnHour() {
    db.update("UPDATE g_email_change SET created_at=now()-INTERVAL '59 minutes'");
    assertThat(own.openEmailLink(token).getValid()).isTrue();

    db.update("UPDATE g_email_change SET created_at=now()-INTERVAL '61 minutes'");

    refusesTheLink(own);
    assertThat(own.show().getEmail()).isEqualTo("bobby@example.org");
  }

  @Test
  void aLinkWithoutATokenIsABadLink() {
    this.token = "";

    refusesTheLink(own);
  }

  @Test
  void whenTheAddressIsTakenMeanwhileTheLinkIsNotUsedUp() {
    var carol = given.lockedMember("carol");
    db.update("UPDATE g_user SET email='NEW@example.org' WHERE user_id=?", carol.uuid());

    var refused = refused(() -> own.confirmEmail(token));

    assertThat(refused.code()).isEqualTo("failed_precondition");
    assertThat(refused.text()).isEqualTo(TAKEN);
    assertThat(own.show().getEmail()).isEqualTo("bobby@example.org");
    db.update("UPDATE g_user SET email='carol@example.org' WHERE user_id=?", carol.uuid());
    assertThat(own.confirmEmail(token)).isEqualTo(NEW);
  }

  @Test
  void oneAddressCannotGoToTwoPeopleAtTheSameTime() throws Exception {
    var carol = given.member("carol");
    try (var lock =
        hold(
            "UPDATE g_user SET email='New@EXAMPLE.org' WHERE user_id=? RETURNING 1",
            carol.uuid())) {
      var confirming = inBackground(() -> own.confirmEmail(token));
      lock.awaitWaiter().commit();

      var refused = refused(confirming::answer);
      assertThat(refused.code()).isEqualTo("failed_precondition");
      assertThat(refused.text()).isEqualTo(TAKEN);
    }
    assertThat(own.show().getEmail()).isEqualTo("bobby@example.org");
    assertThat(own.openEmailLink(token).getValid()).isTrue();
    assertThat(Passwords.accepted(browser(), "new@example.org", Given.PASSWORD)).isTrue();
  }

  @Test
  void aSessionThatIsRevokedMeanwhileConfirmsNothing() throws Exception {
    try (var lock = hold("SELECT 1 FROM g_user WHERE user_id=? FOR UPDATE", bob.uuid())) {
      var confirming = inBackground(() -> own.confirmEmail(token));
      lock.awaitWaiter()
          .db()
          .update("UPDATE g_user SET sessions_revoked_at=now() WHERE user_id=?", bob.uuid());
      lock.commit();

      assertThat(refused(confirming::answer).code()).isEqualTo("permission_denied");
    }
    var again = new OwnAccount(signIn(bob));
    assertThat(again.show().getEmail()).isEqualTo("bobby@example.org");
    assertThat(again.openEmailLink(token).getValid()).isTrue();
  }

  @Test
  void whenTheOldAddressCannotBeToldNothingChanges() {
    var before = Stored.everything(db);

    try (var broken = new Broken(db, "INSERT", "g_notification_outbox")) {
      assertThat(refused(() -> own.confirmEmail(token)).code()).isEqualTo("internal");
    }

    assertThat(Stored.everything(db)).isEqualTo(before);
    assertThat(own.confirmEmail(token)).isEqualTo(NEW);
  }

  @Test
  void aNewPasswordDoesNotEndTheLink() {
    own.changePassword(Given.PASSWORD, "another long password");

    assertThat(new OwnAccount(signIn(bob)).confirmEmail(token)).isEqualTo(NEW);
  }

  private void refusesTheLink(OwnAccount account) {
    assertThat(account.openEmailLink(token).getValid()).isFalse();
    assertThat(account.openEmailLink(token).getNewEmail()).isEmpty();

    var refused = refused(() -> account.confirmEmail(token));

    assertThat(refused.code()).isEqualTo("failed_precondition");
    assertThat(refused.text()).isEqualTo(BAD_LINK);
  }
}
