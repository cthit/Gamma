package it.chalmers.gamma.accounts;

import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.rpc.v1.AccountDeletionServiceRpc;
import it.chalmers.gamma.rpc.v1.DeleteAccountRequest;
import it.chalmers.gamma.rpc.v1.RemovePasskeyRequest;
import it.chalmers.gamma.rpc.v1.SignInMethodsServiceRpc;
import it.chalmers.gamma.testing.Background;
import it.chalmers.gamma.testing.Browser;
import it.chalmers.gamma.testing.GammaTest;
import it.chalmers.gamma.testing.Given;
import it.chalmers.gamma.testing.Person;
import it.chalmers.gamma.testing.Refused;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** An admin is usable when they are not locked and have a passkey. */
class UsableAdminRemainsTest extends GammaTest {

  private static final String REFUSED =
      "No admin would be able to sign in after this change, so it was not saved. At least one"
          + " admin who is not locked must have a passkey.";

  @Test
  void theLastOneCannotGiveTheRightsToSomeoneWithoutAPasskey() {
    var alice = given.admin("alice");
    var bob = given.member("bobby");
    var admins = new Admins(signIn(alice));

    refusesAndKeepsEverything(() -> admins.replace(List.of(alice), bob));
  }

  @Test
  void theLastOneCannotGiveTheRightsToSomeoneLocked() {
    var alice = given.admin("alice");
    var bob = given.lockedMember("bobby");
    given.passkey(bob);
    var admins = new Admins(signIn(alice));

    refusesAndKeepsEverything(() -> admins.replace(List.of(alice), bob));
  }

  @Test
  void theLastOneCannotBeLocked() {
    var alice = given.admin("alice");
    var users = Users.of(signIn(adminWithoutPasskey("bobby")));

    refusesAndKeepsEverything(() -> users.lock(alice));
  }

  @Test
  void theLastOneCannotBeDeletedByAnAdmin() {
    var alice = given.admin("alice");
    var bob = adminWithoutPasskey("bobby");

    refusesAndKeepsEverything(() -> Users.of(signIn(bob)).delete(alice));
    refusesAndKeepsEverything(() -> Users.of(signIn(alice)).delete(alice));
  }

  @Test
  void theLastOneCannotDeleteTheirOwnAccount() {
    var alice = given.admin("alice");
    given.member("bobby");
    var browser = signIn(alice);

    refusesAndKeepsEverything(() -> deleteOwnAccount(browser));

    assertThat(browser.session().hasUser()).isTrue();
  }

  @Test
  void theLastOneCannotRemoveTheirLastPasskey() {
    var alice = given.member("alice");
    given.adminRights(alice);
    var passkey = given.passkey(alice).credentialId();
    var browser = signIn(alice);

    refusesAndKeepsEverything(() -> removePasskey(browser, passkey));

    given.passkey(alice);
    removePasskey(browser, passkey);
    assertThat(count("user_credentials")).isOne();
  }

  @Test
  void anyoneCanDeleteTheirAccountBeforeTheFirstAdminHasAPasskey() {
    adminWithoutPasskey("alice");
    var bob = given.member("bobby");

    deleteOwnAccount(signIn(bob));

    assertThat(db.queryForList("SELECT cid FROM g_user", String.class)).containsExactly("alice");
  }

  @Test
  void adminsAreChangedBeforeTheFirstOneHasAPasskey() {
    var alice = adminWithoutPasskey("alice");
    var bob = given.member("bobby");

    new Admins(signIn(alice)).replace(List.of(alice), bob);

    assertThat(db.queryForList("SELECT user_id FROM g_admin_user", UUID.class))
        .containsExactly(bob.uuid());
  }

  @Test
  void whenTheLastTwoDeleteTheirAccountsTogetherOneStays() {
    var alice = signIn(given.admin("alice"));
    var bob = signIn(given.admin("bobby"));

    var answers = queueBehindAdminLock(() -> deleteOwnAccount(alice), () -> deleteOwnAccount(bob));

    assertThat(answers).containsExactlyInAnyOrder("done", "failed_precondition");
    assertThat(count("g_admin_user")).isOne();
  }

  @Test
  void whenTheLastTwoRemoveTheirPasskeysTogetherOneIsKept() {
    var alice = adminWithoutPasskey("alice");
    var bob = adminWithoutPasskey("bobby");
    var ofAlice = given.passkey(alice).credentialId();
    var ofBob = given.passkey(bob).credentialId();
    var asAlice = signIn(alice);
    var asBob = signIn(bob);

    var answers =
        queueBehindAdminLock(
            () -> removePasskey(asAlice, ofAlice), () -> removePasskey(asBob, ofBob));

    assertThat(answers).containsExactlyInAnyOrder("done", "failed_precondition");
    assertThat(count("user_credentials")).isOne();
  }

  @Test
  void whenTheLastTwoLockEachOtherOneStays() {
    var alice = given.admin("alice");
    var bob = given.admin("bobby");
    var ofAlice = Users.of(signIn(alice));
    var ofBob = Users.of(signIn(bob));

    var answers = queueBehindAdminLock(() -> ofAlice.lock(bob), () -> ofBob.lock(alice));

    assertThat(answers).containsExactlyInAnyOrder("done", "permission_denied");
    assertThat(count("g_user WHERE NOT locked")).isOne();
  }

  private void refusesAndKeepsEverything(Runnable change) {
    var before = everythingStored();

    var refused = refused(change);

    assertThat(refused.code()).isEqualTo("failed_precondition");
    assertThat(refused.text()).isEqualTo(REFUSED);
    assertThat(everythingStored()).isEqualTo(before);
  }

  /** Makes all changes wait for the lock of the admins, so that none sees another one's result. */
  private List<String> queueBehindAdminLock(Runnable... changes) {
    return holdAdminChanges().inOrder(changes).stream().map(Background::outcome).toList();
  }

  private Person adminWithoutPasskey(String cid) {
    var person = given.member(cid);
    given.adminRights(person);
    return person;
  }

  private static void deleteOwnAccount(Browser browser) {
    browser
        .rpc(AccountDeletionServiceRpc.class)
        .deleteAccount(DeleteAccountRequest.newBuilder().setPassword(Given.PASSWORD).build());
  }

  private static void removePasskey(Browser browser, String credentialId) {
    try {
      browser
          .rpc(SignInMethodsServiceRpc.class)
          .removePasskey(RemovePasskeyRequest.newBuilder().setCredentialId(credentialId).build());
      throw new AssertionError("Removing a passkey signs out");
    } catch (Refused refused) {
      if (!refused.sessionEnded()) throw refused;
    }
  }
}
