package it.chalmers.gamma.signin.methods;

import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.rpc.v1.RecoveryKeyPurpose;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

class EmailRecoveryTest extends SignInMethodsFixture {

  private static final String ENABLED = "/me/security?done=email-recovery-enabled";

  @Test
  void itIsTurnedOffOnlyWhenANewRecoveryKeyIsSaved() {
    var alice = given.member("alice");
    given.recoveryKey(alice);
    var before = stored(alice);
    var page = securityPage(alice);

    assertThat(page.turnOffEmailRecovery()).isEqualTo("/me/security/recovery-key");
    assertThat(page.showRecoveryKey().getPurpose())
        .isEqualTo(RecoveryKeyPurpose.RECOVERY_KEY_PURPOSE_DISABLE_EMAIL_RECOVERY);
    assertThat(stored(alice)).isEqualTo(before);

    assertThat(page.confirmRecoveryKey(page.showRecoveryKey().getRecoveryKey()))
        .isEqualTo("/me/security?done=email-recovery-disabled");
    assertThat(page.show().getEmailRecovery()).isFalse();
    assertThat(stored(alice).recoveryKey()).isNotEqualTo(before.recoveryKey());
    assertThat(notices(alice))
        .containsExactly("Email recovery was turned off and a new recovery key was saved.");
  }

  @Test
  void turningItOffWithdrawsAMailedLink() {
    var alice = given.member("alice");
    var token = given.passwordResetLink(alice);
    assertThat(isValidMailedLink(token)).isTrue();
    var page = securityPage(alice);

    page.turnOffEmailRecovery();
    page.confirmRecoveryKey(page.showRecoveryKey().getRecoveryKey());

    assertThat(isValidMailedLink(token)).isFalse();
    db.update("UPDATE g_user SET email_recovery=true");
    assertThat(isValidMailedLink(token)).isFalse();
  }

  @Test
  void turningItOnRemovesTheRecoveryKey() {
    var alice = given.member("alice");
    given.recoveryKey(alice);
    givenEmailRecoveryOff(alice);
    var page = securityPage(alice);

    assertThat(page.turnOnEmailRecovery()).isEqualTo(ENABLED);

    assertThat(page.show().getEmailRecovery()).isTrue();
    assertThat(page.show().getHasRecoveryKey()).isFalse();
    assertThat(notices(alice)).containsExactly("Email recovery was turned on.");
  }

  @Test
  void theRecoveryKeyStaysForAnAccountWithAnApp() {
    var alice = given.member("alice");
    given.authenticatorApp(alice);
    given.recoveryKey(alice);
    givenEmailRecoveryOff(alice);
    var key = stored(alice).recoveryKey();

    assertThat(securityPage(alice).turnOnEmailRecovery()).isEqualTo(ENABLED);

    assertThat(stored(alice).recoveryKey()).isEqualTo(key);
  }

  @Test
  void itIsNotTurnedOnForAnAddressThatIsNotVerified() {
    var alice = given.member("alice");
    given.recoveryKey(alice);
    db.update("UPDATE g_user SET email_recovery=false,email_recovery_requires_verification=true");
    var before = stored(alice);

    assertThat(securityPage(alice).turnOnEmailRecovery())
        .isEqualTo("/me/security?error=recovery-email-unverified");

    assertThat(stored(alice)).isEqualTo(before);
    assertThat(notices(alice)).isEmpty();
  }

  @Test
  @Tag("known-issue")
  void enablingEmailRecoveryForAnAdminReportsSuccessButItRemainsUnavailable() {
    var alice = given.admin("alice");
    givenEmailRecoveryOff(alice);
    var page = securityPage(alice);

    assertThat(page.turnOnEmailRecovery()).isEqualTo(ENABLED);

    assertThat(page.show().getEmailRecovery()).isFalse();
    assertThat(stored(alice).emailRecovery()).isTrue();
  }
}
