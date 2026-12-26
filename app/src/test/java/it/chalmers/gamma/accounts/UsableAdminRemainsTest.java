package it.chalmers.gamma.accounts;

import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.rpc.v1.AccountDeletionServiceRpc;
import it.chalmers.gamma.rpc.v1.DeleteAccountRequest;
import it.chalmers.gamma.rpc.v1.RemovePasskeyRequest;
import it.chalmers.gamma.rpc.v1.SignInMethodsServiceRpc;
import it.chalmers.gamma.testing.Browser;
import it.chalmers.gamma.testing.GammaTest;
import it.chalmers.gamma.testing.Given;
import it.chalmers.gamma.testing.Person;
import it.chalmers.gamma.testing.Refused;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;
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
    assertThat(db.queryForList("SELECT 1 FROM user_credentials")).hasSize(1);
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
  void whenTheLastTwoDeleteTheirAccountsTogetherOneStays() throws Exception {
    var browsers = Stream.of("alice", "bobby").map(given::admin).map(this::signIn).toList();

    var answers = together(browsers.stream().map(b -> (Runnable) () -> deleteOwnAccount(b)));

    assertThat(answers).containsExactlyInAnyOrder("done", "failed_precondition");
    assertThat(db.queryForList("SELECT 1 FROM g_admin_user")).hasSize(1);
  }

  @Test
  void whenTheLastTwoRemoveTheirPasskeysTogetherOneIsKept() throws Exception {
    var removals =
        Stream.of("alice", "bobby")
            .map(cid -> {
              var admin = given.member(cid);
              given.adminRights(admin);
              var passkey = given.passkey(admin).credentialId();
              var browser = signIn(admin);
              return (Runnable) () -> removePasskey(browser, passkey);
            })
            .toList();

    var answers = together(removals.stream());

    assertThat(answers).containsExactlyInAnyOrder("done", "failed_precondition");
    assertThat(db.queryForList("SELECT 1 FROM user_credentials")).hasSize(1);
  }

  @Test
  void whenTheLastTwoLockEachOtherOneStays() throws Exception {
    var alice = given.admin("alice");
    var bob = given.admin("bobby");
    var ofAlice = Users.of(signIn(alice));
    var ofBob = Users.of(signIn(bob));

    var answers = together(Stream.of(() -> ofAlice.lock(bob), () -> ofBob.lock(alice)));

    assertThat(answers).containsExactlyInAnyOrder("done", "permission_denied");
    assertThat(db.queryForList("SELECT 1 FROM g_user WHERE NOT locked")).hasSize(1);
  }

  private void refusesAndKeepsEverything(Runnable change) {
    var before = Stored.everything(db);

    var refused = refused(change);

    assertThat(refused.code()).isEqualTo("failed_precondition");
    assertThat(refused.text()).isEqualTo(REFUSED);
    assertThat(Stored.everything(db)).isEqualTo(before);
  }

  /** Makes all changes wait for the lock of the admins, so that none sees another one's result. */
  private List<String> together(Stream<Runnable> changes) throws Exception {
    try (var lock = hold("SELECT pg_advisory_xact_lock(7102463)")) {
      var calls =
          changes
              .map(change ->
                  inBackground(() -> {
                    change.run();
                    return "done";
                  }))
              .toList();
      lock.awaitWaiters(calls.size()).commit();
      return calls.stream()
          .map(call -> {
            try {
              return call.answer();
            } catch (Refused refused) {
              return refused.sessionEnded() ? "done" : refused.code();
            }
          })
          .toList();
    }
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
