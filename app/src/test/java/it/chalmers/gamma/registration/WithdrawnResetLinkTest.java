package it.chalmers.gamma.registration;

import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.rpc.v1.ConfirmRecoveryKeyRequest;
import it.chalmers.gamma.rpc.v1.DisableEmailRecoveryRequest;
import it.chalmers.gamma.rpc.v1.EnableEmailRecoveryRequest;
import it.chalmers.gamma.rpc.v1.GetRecoveryKeyRequest;
import it.chalmers.gamma.rpc.v1.PeopleServiceRpc;
import it.chalmers.gamma.rpc.v1.RemovePasswordRequest;
import it.chalmers.gamma.rpc.v1.SetUserLockedRequest;
import it.chalmers.gamma.rpc.v1.SignInMethodsServiceRpc;
import it.chalmers.gamma.rpc.v1.UpdateUserRequest;
import it.chalmers.gamma.testing.Browser;
import it.chalmers.gamma.testing.Person;
import org.junit.jupiter.api.Test;

/** What makes a link to reset a password stop working before it is used. */
class WithdrawnResetLinkTest extends RegistrationSteps {

  @Test
  void lockingAnAccountWithdrawsItsLinkAndUnlockingDoesNotBringItBack() {
    var alice = given.member("alice");
    var bruno = given.member("bruno");
    clientAccess(alice);
    clientAccess(bruno);
    String token = resetLinkWithUndeliveredMail(alice);
    String other = resetLinkWithUndeliveredMail(bruno);
    var admin = adminBrowser();

    setLocked(admin, alice, true);
    assertThat(clientsHaveAccess(alice)).isFalse();
    clientAccess(alice);
    setLocked(admin, alice, false);

    assertThat(resetWorks(token)).isFalse();
    assertThat(mailTo(alice.email())).isEmpty();
    assertThat(clientsHaveAccess(alice)).isTrue();
    assertThat(resetWorks(other)).isTrue();
    assertThat(mailTo(bruno.email())).hasSize(1);
    assertThat(clientsHaveAccess(bruno)).isTrue();
  }

  @Test
  void revokingTheSessionsWithdrawsTheLink() {
    var alice = given.member("alice");
    given.passkey(alice);
    clientAccess(alice);
    var elsewhere = signIn(alice);
    String token = resetLinkWithUndeliveredMail(alice);

    removePassword(signIn(alice));

    assertThat(elsewhere.session().hasUser()).isFalse();
    assertThat(resetWorks(token)).isFalse();
    assertThat(clientsHaveAccess(alice)).isFalse();
    assertThat(mailTo(alice.email()))
        .extracting(mail -> mail.subject())
        .containsExactly("Your sign-in security at the IT division of Chalmers changed");
  }

  @Test
  void turningEmailRecoveryOffWithdrawsTheLinkForGoodButNotTheSessionsOrClients() {
    var alice = given.member("alice");
    clientAccess(alice);
    String token = resetLinkWithUndeliveredMail(alice);
    var browser = signIn(alice);

    turnOffEmailRecovery(browser);
    assertThat(count("g_password_reset")).isZero();
    assertThat(mailTo(alice.email())).noneMatch(mail -> mail.body().contains("token="));
    browser
        .rpc(SignInMethodsServiceRpc.class)
        .enableEmailRecovery(EnableEmailRecoveryRequest.getDefaultInstance());

    assertThat(count("g_user WHERE email_recovery")).isEqualTo(1);
    assertThat(resetWorks(token)).isFalse();
    assertThat(browser.session().hasUser()).isTrue();
    assertThat(clientsHaveAccess(alice)).isTrue();
  }

  @Test
  void turningEmailRecoveryOffKeepsTheRecoveryLinkOfAnAdministrator() {
    var alice = given.member("alice");
    String token = given.adminRecoveryLink(alice);

    turnOffEmailRecovery(signIn(alice));

    assertThat(redeemed(token)).isTrue();
  }

  @Test
  void anAdministratorWhoChangesTheAddressWithdrawsTheLink() {
    var alice = given.member("alice");
    String token = resetLinkWithUndeliveredMail(alice);

    adminBrowser()
        .rpc(PeopleServiceRpc.class)
        .updateUser(
            UpdateUserRequest.newBuilder()
                .setId(alice.id())
                .setNick("alice")
                .setFirstName("Test")
                .setLastName("Person")
                .setEmail("alice@example.net")
                .setAcceptanceYear(2020)
                .setLanguage("EN")
                .build());

    assertThat(resetWorks(token)).isFalse();
    assertThat(mailTo(alice.email())).noneMatch(mail -> mail.body().contains("token="));
    assertThat(mailTo("alice@example.net")).noneMatch(mail -> mail.body().contains("token="));
  }

  /** The clock of the server may have been set back since the sessions were revoked. */
  @Test
  void linksLiveAndDieByTheSessionGenerationAndNotByTheClock() {
    var alice = given.member("alice");
    var bruno = given.member("bruno");
    db.update("UPDATE g_user SET sessions_revoked_at=now()+interval '1 day'");
    String revokedAt =
        "SELECT max(sessions_revoked_at)::text FROM g_user WHERE cid IN ('alice','bruno')";
    var before = db.queryForObject(revokedAt, String.class);
    String emailed = resetLinkWithUndeliveredMail(alice);
    String fromAdmin = given.adminRecoveryLink(bruno);
    assertThat(resetWorks(emailed)).isTrue();
    var admin = adminBrowser();

    for (var person : new Person[] {alice, bruno}) {
      setLocked(admin, person, true);
      setLocked(admin, person, false);
    }

    assertThat(resetWorks(emailed)).isFalse();
    assertThat(redeemed(fromAdmin)).isFalse();
    assertThat(count("g_password_reset")).isZero();
    assertThat(db.queryForObject(revokedAt, String.class)).isEqualTo(before);
  }

  @Test
  void revokingTheSessionsWithdrawsTheRecoveryLinkOfAnAdministratorToo() {
    var alice = given.member("alice");
    given.passkey(alice);
    String token = given.adminRecoveryLink(alice);

    removePassword(signIn(alice));

    assertThat(redeemed(token)).isFalse();
    assertThat(count("g_password_reset")).isZero();
  }

  private boolean redeemed(String adminRecoveryToken) {
    return browser().post("/admin-recovery", "token", adminRecoveryToken).location() != null;
  }

  private static void setLocked(Browser admin, Person person, boolean locked) {
    admin
        .rpc(PeopleServiceRpc.class)
        .setUserLocked(
            SetUserLockedRequest.newBuilder().setId(person.id()).setLocked(locked).build());
  }

  private static void removePassword(Browser browser) {
    var methods = browser.rpc(SignInMethodsServiceRpc.class);
    var ended = refused(() -> methods.removePassword(RemovePasswordRequest.getDefaultInstance()));
    assertThat(ended.location()).isEqualTo("/login?security-changed");
  }

  private static void turnOffEmailRecovery(Browser browser) {
    var methods = browser.rpc(SignInMethodsServiceRpc.class);
    methods.disableEmailRecovery(DisableEmailRecoveryRequest.getDefaultInstance());
    String key =
        methods.getRecoveryKey(GetRecoveryKeyRequest.getDefaultInstance()).getRecoveryKey();
    methods.confirmRecoveryKey(ConfirmRecoveryKeyRequest.newBuilder().setRecoveryKey(key).build());
  }
}
