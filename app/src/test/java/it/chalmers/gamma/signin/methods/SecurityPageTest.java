package it.chalmers.gamma.signin.methods;

import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.rpc.v1.GetUserAccountRequest;
import it.chalmers.gamma.rpc.v1.Passkey;
import it.chalmers.gamma.rpc.v1.PeopleServiceRpc;
import org.junit.jupiter.api.Test;

class SecurityPageTest extends SignInMethodsFixture {

  @Test
  void aNewMemberHasAPasswordAndEmailRecovery() {
    var shown = securityPage(given.member("alice")).show();

    assertThat(shown.getHasPassword()).isTrue();
    assertThat(shown.getEmailRecovery()).isTrue();
    assertThat(shown.getRecoveryEmailUnverified()).isFalse();
    assertThat(shown.getPasskeysList()).isEmpty();
    assertThat(shown.getTotpEnabled()).isFalse();
    assertThat(shown.getHasRecoveryKey()).isFalse();
    assertThat(shown.getRecoveryKeyCreated()).isEmpty();
    assertThat(shown.getAdmin()).isFalse();
  }

  @Test
  void theAppAndTheRecoveryKeyAreShownWithTheDayInSweden() {
    var alice = given.member("alice");
    given.authenticatorApp(alice);
    given.recoveryKey(alice);
    db.update("UPDATE g_user_recovery_key SET created_at='2026-01-31 23:30'");

    var shown = securityPage(alice).show();

    assertThat(shown.getTotpEnabled()).isTrue();
    assertThat(shown.getHasRecoveryKey()).isTrue();
    assertThat(shown.getRecoveryKeyCreated()).isEqualTo("2026-02-01");
  }

  @Test
  void passkeysAreShownOldestFirstWithTimesInSweden() {
    var alice = passwordless("alice");
    var newest = given.passkey(alice).credentialId();
    var oldest = given.passkey(alice).credentialId();
    passkeyTimes(oldest, "2026-01-31 23:30", "2026-07-01 22:15");
    passkeyTimes(newest, "2026-06-01 12:00", "2026-07-02 06:05");

    var shown = securityPage(alice).show();

    assertThat(shown.getHasPassword()).isFalse();
    assertThat(shown.getPasskeysList())
        .containsExactly(
            passkey(oldest, "2026-02-01", "2026-07-02 00:15"),
            passkey(newest, "2026-06-01", "2026-07-02 08:05"));
  }

  @Test
  void passkeysWithoutTimesComeFirst() {
    var alice = passwordless("alice");
    var known = given.passkey(alice).credentialId();
    var unknown = given.passkey(alice).credentialId();
    passkeyTimes(unknown, null, null);

    var shown = securityPage(alice).show();

    assertThat(shown.getPasskeys(0)).isEqualTo(passkey(unknown, "", ""));
    assertThat(shown.getPasskeys(1).getCredentialId()).isEqualTo(known);
  }

  @Test
  void othersPasskeysAreNotShown() {
    var alice = given.member("alice");
    given.passkey(given.member("bruno"));

    assertThat(securityPage(alice).show().getPasskeysList()).isEmpty();
  }

  @Test
  void emailRecoveryIsOffWhileTheAddressIsUnverified() {
    var alice = given.member("alice");
    db.update("UPDATE g_user SET email_recovery_requires_verification=true");

    var shown = securityPage(alice).show();

    assertThat(shown.getEmailRecovery()).isFalse();
    assertThat(shown.getRecoveryEmailUnverified()).isTrue();
  }

  @Test
  void emailRecoveryIsAlwaysOffForAnAdmin() {
    var shown = securityPage(given.admin("alice")).show();

    assertThat(shown.getAdmin()).isTrue();
    assertThat(shown.getEmailRecovery()).isFalse();
    assertThat(shown.getRecoveryEmailUnverified()).isFalse();
  }

  @Test
  void anAdminSeesWhichMethodsAUserHas() {
    var alice = given.member("alice");
    given.passkey(alice);
    given.passkey(alice);
    given.authenticatorApp(alice);
    given.recoveryKey(alice);
    givenEmailRecoveryOff(alice);

    var shown =
        signIn(given.admin("bruno"))
            .rpc(PeopleServiceRpc.class)
            .getUserAccount(GetUserAccountRequest.newBuilder().setId(alice.id()).build())
            .getSignInMethods();

    assertThat(shown.getHasPassword()).isTrue();
    assertThat(shown.getPasskeys()).isEqualTo(2);
    assertThat(shown.getAuthenticatorApp()).isTrue();
    assertThat(shown.getRecoveryKey()).isTrue();
    assertThat(shown.getEmailRecovery()).isFalse();
    assertThat(shown.getAdmin()).isFalse();
  }

  @Test
  void morePasskeysDoNotNeedMoreQueries() {
    var alice = passwordless("alice");
    for (int i = 0; i < 6; i++) given.passkey(alice);
    var page = securityPage(alice);
    page.show();

    var shown = withinQueries(QUERIES, page::show);

    assertThat(shown.getPasskeysList()).hasSize(6);
  }

  /** One for the session and one for the page. */
  private static final int QUERIES = 2;

  private void passkeyTimes(String credentialId, String created, String lastUsed) {
    db.update(
        "UPDATE user_credentials SET created=?::timestamp,last_used=?::timestamp WHERE credential_id=?",
        created,
        lastUsed,
        credentialId);
  }

  private static Passkey passkey(String credentialId, String added, String lastUsed) {
    return Passkey.newBuilder()
        .setCredentialId(credentialId)
        .setLabel("Phone of alice")
        .setAdded(added)
        .setLastUsed(lastUsed)
        .build();
  }
}
