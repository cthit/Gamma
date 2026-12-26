package it.chalmers.gamma.accounts;

import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.rpc.v1.PasswordResetServiceRpc;
import it.chalmers.gamma.rpc.v1.RequestPasswordResetRequest;
import it.chalmers.gamma.testing.GammaTest;
import it.chalmers.gamma.testing.Given;
import it.chalmers.gamma.testing.Mailbox;
import it.chalmers.gamma.testing.Person;
import java.time.Instant;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Someone asked for a password reset and for another email, and both mails wait to be sent. When a
 * change to the account makes a link useless, its mail must not be sent any more either.
 */
class OutstandingLinksTest extends GammaTest {

  private static final String RESET = "Password reset for Account at IT division of Chalmers";
  private static final String EMAIL_CHANGE =
      "Confirm your new email at the IT division of Chalmers";

  private Person bob;
  private Users admin;

  @BeforeEach
  void bothMailsWaitToBeSent() {
    this.bob = given.member("bobby");
    this.admin = Users.of(signIn(given.admin("alice")));
    askForPasswordReset();
    new OwnAccount(signIn(bob)).changeEmail("new@example.org", Given.PASSWORD);
  }

  @Test
  void editingSomethingElseKeepsBoth() {
    admin.save(admin.open(bob).setNick("Bobban"));

    assertThat(resetLinkIsKept()).isTrue();
    assertThat(emailLinkIsKept()).isTrue();
  }

  @Test
  void aCorrectedEmailEndsBoth() {
    admin.save(admin.open(bob).setEmail("right@example.org"));

    assertThat(resetLinkIsKept()).isFalse();
    assertThat(emailLinkIsKept()).isFalse();
  }

  @Test
  void evenAnotherSpellingOfTheEmailEndsBoth() {
    admin.save(admin.open(bob).setEmail("Bobby@example.org"));

    assertThat(resetLinkIsKept()).isFalse();
    assertThat(emailLinkIsKept()).isFalse();
  }

  @Test
  void aResetByAnAdminEndsBoth() {
    admin.resetSignIn(bob);

    assertThat(db.queryForObject("SELECT admin_recovery FROM g_password_reset", Boolean.class))
        .isTrue();
    assertThat(mailedToBob(RESET)).isFalse();
    assertThat(emailLinkIsKept()).isFalse();
  }

  @Test
  void deletingTheAccountEndsBoth() {
    admin.delete(bob);

    assertThat(resetLinkIsKept()).isFalse();
    assertThat(emailLinkIsKept()).isFalse();
  }

  @Test
  void lockingEndsOnlyThePasswordReset() {
    admin.lock(bob);

    assertThat(resetLinkIsKept()).isFalse();
    assertThat(emailLinkIsKept()).isTrue();
  }

  @Test
  void aNewPasswordEndsOnlyThePasswordReset() {
    new OwnAccount(signIn(bob)).changePassword(Given.PASSWORD, "another long password");

    assertThat(resetLinkIsKept()).isFalse();
    assertThat(emailLinkIsKept()).isTrue();
  }

  @Test
  void theConfirmedEmailEndsThePasswordResetMailedToTheOldOne() {
    db.update("UPDATE g_email_change SET token_hash=encode(sha256('known'),'hex')");

    new OwnAccount(signIn(bob)).confirmEmail("known");

    assertThat(resetLinkIsKept()).isFalse();
    assertThat(emailLinkIsKept()).isFalse();
  }

  /** The answer takes three seconds, but the mail is queued at once. */
  private void askForPasswordReset() {
    var request = RequestPasswordResetRequest.newBuilder().setCidOrEmail("bobby").build();
    inBackground(() -> browser().rpc(PasswordResetServiceRpc.class).requestPasswordReset(request));
    var deadline = Instant.now().plusSeconds(20);
    while (db.queryForList("SELECT 1 FROM g_notification_outbox").isEmpty()) {
      assertThat(Instant.now()).isBefore(deadline);
    }
  }

  private boolean resetLinkIsKept() {
    return isKept("g_password_reset", mailedToBob(RESET));
  }

  private boolean emailLinkIsKept() {
    return isKept(
        "g_email_change",
        mailTo("new@example.org").stream()
            .map(Mailbox.Mail::subject)
            .anyMatch(EMAIL_CHANGE::equals));
  }

  private boolean mailedToBob(String subject) {
    return mailTo("bobby@example.org").stream()
        .map(Mailbox.Mail::subject)
        .anyMatch(subject::equals);
  }

  private boolean isKept(String table, boolean mailed) {
    assertThat(db.queryForList("SELECT 1 FROM " + table)).hasSize(mailed ? 1 : 0);
    return mailed;
  }
}
