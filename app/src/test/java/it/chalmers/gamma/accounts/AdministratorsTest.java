package it.chalmers.gamma.accounts;

import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.rpc.v1.AdminPageUser;
import it.chalmers.gamma.rpc.v1.SetAdminsRequest;
import it.chalmers.gamma.testing.Background;
import it.chalmers.gamma.testing.Browser;
import it.chalmers.gamma.testing.GammaTest;
import it.chalmers.gamma.testing.Person;
import it.chalmers.gamma.testing.Refused;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class AdministratorsTest extends GammaTest {

  private static final String STALE =
      "Someone else changed who is an admin since this page was loaded, so nothing was saved."
          + " Reload the page to see who is an admin now, then make your changes again.";

  private Person alice;
  private Person bob;
  private Browser browser;
  private Admins admins;

  @BeforeEach
  void anAdminIsSignedIn() {
    this.alice = given.admin("alice");
    this.bob = given.member("bobby");
    this.browser = signIn(alice);
    this.admins = new Admins(browser);
  }

  @Test
  void adminsAreListedFirstAndEveryoneIsSortedByNick() {
    given.admin("zelda");
    given.lockedMember("carol");
    db.update("UPDATE g_user SET nick='Carl' WHERE cid='carol'");

    var listed = admins.list();

    assertThat(listed)
        .extracting(AdminPageUser::getNick)
        .containsExactly("alice", "zelda", "bobby", "Carl");
    assertThat(listed)
        .extracting(AdminPageUser::getChecked)
        .containsExactly(true, true, false, false);
    var listedBob = listed.get(2);
    assertThat(listedBob.getId()).isEqualTo(bob.id());
    assertThat(listedBob.getCid()).isEqualTo("bobby");
    assertThat(listedBob.getFirstName()).isEqualTo("Test");
    assertThat(listedBob.getLastName()).isEqualTo("Person");
  }

  @Test
  void anInvalidAvatarPathDoesNotHideAnyoneFromTheAdminList() {
    given.avatar(bob, "avatar-without-an-extension");

    assertThat(admins.list()).extracting(AdminPageUser::getCid).containsExactly("alice", "bobby");
  }

  @Test
  void aNewAdminLosesTheRecoveryKeyAndOnlyWhoChangedIsTouched() {
    var carol = given.admin("carol");
    for (Person person : new Person[] {alice, bob, carol}) recoveryKey(person);

    admins.replace(List.of(alice, carol), alice, bob, carol, bob);

    assertThat(admins.cids()).containsExactly("alice", "bobby", "carol");
    assertThat(db.queryForList("SELECT user_id FROM g_user_recovery_key", UUID.class))
        .containsExactlyInAnyOrder(alice.uuid(), carol.uuid());
  }

  @Test
  void aNewAdminHasToSignInWithAPasskey() {
    given.passkey(bob);
    var withPassword = signIn(bob);

    admins.replace(List.of(alice), alice, bob);

    assertThat(withPassword.session().hasUser()).isFalse();
    assertThat(signIn(bob).session().getUser().getAdmin()).isTrue();
  }

  @Test
  void theOnlyAdminHandsOverToSomeoneElse() {
    given.passkey(bob);

    admins.replace(List.of(alice), bob);

    assertThat(new Admins(signIn(bob)).cids()).containsExactly("bobby");
    assertThat(browser.session().getUser().getAdmin()).isFalse();
    assertThat(refused(admins::list).code()).isEqualTo("permission_denied");
  }

  @Test
  void aListThatSomeoneElseChangedMeanwhileIsRefused() {
    var carol = given.admin("carol");
    var before = everythingStored();

    var withoutCarol = refused(() -> admins.replace(List.of(alice), alice, bob));
    var withoutKnowing = refused(() -> admins.replace(List.of(), alice, bob));

    for (Refused refused : List.of(withoutCarol, withoutKnowing)) {
      assertThat(refused.code()).isEqualTo("aborted");
      assertThat(refused.text()).isEqualTo(STALE);
    }
    assertThat(everythingStored()).isEqualTo(before);
    admins.replace(List.of(carol, alice), alice, bob, carol);
    assertThat(admins.cids()).containsExactly("alice", "bobby", "carol");
  }

  @Test
  void ofTwoAdminsWhoSaveTheSameListTogetherOneIsRefused() {
    var carol = given.admin("carol");
    var dave = given.member("dave");
    var ofCarol = new Admins(signIn(carol));

    var saves =
        holdAdminChanges()
            .inOrder(
                () -> admins.replace(List.of(alice, carol), alice, carol, bob),
                () -> ofCarol.replace(List.of(alice, carol), carol, alice, dave));

    assertThat(saves).extracting(Background::outcome).containsExactly("done", "aborted");
    assertThat(admins.cids()).containsExactly("alice", "bobby", "carol");
  }

  @Test
  void aHandoverLocksAccountsInTheSameOrderAsARosterSave() {
    var accounts =
        List.of(bob, given.member("carol")).stream()
            .sorted(Comparator.comparing(Person::id))
            .toList();
    var outgoing = accounts.getFirst();
    var incoming = accounts.getLast();
    given.adminRights(outgoing);

    String reference = "SELECT 1 FROM g_user WHERE user_id=? FOR KEY SHARE";
    hold(reference, outgoing.uuid())
        .during(
            () -> admins.replace(List.of(alice, outgoing), alice, incoming),
            other -> other.queryForObject(reference, Integer.class, incoming.uuid()));

    assertThat(admins.cids()).containsExactlyInAnyOrder(alice.cid(), incoming.cid());
  }

  @Test
  void someoneHasToBeAnAdmin() {
    var refused = refused(() -> admins.replace(List.of(alice)));

    assertThat(refused.code()).isEqualTo("failed_precondition");
    assertThat(refused.text()).isEqualTo("There must be at least one admin.");
    assertThat(admins.cids()).containsExactly("alice");
  }

  @Test
  void whatIsNotAnIdIsReportedAtItsField() {
    var chosen =
        refused(() ->
            admins.rpc().setAdmins(SetAdminsRequest.newBuilder().addUserIds("bobby").build()));
    var loaded =
        refused(() ->
            admins
                .rpc()
                .setAdmins(
                    SetAdminsRequest.newBuilder()
                        .addUserIds(alice.id())
                        .addLoadedUserIds("alice")
                        .build()));

    assertThat(chosen.code()).isEqualTo("invalid_argument");
    assertThat(chosen.fields()).isEqualTo(Map.of("userIds", "Not a user"));
    assertThat(loaded.fields()).isEqualTo(Map.of("loadedUserIds", "Not a user"));
  }

  @Test
  void whenOneOfThemNoLongerExistsNobodyIsChanged() {
    var gone = new Person(new UUID(-1, -1), "gone", "");

    var refused = refused(() -> admins.replace(List.of(alice), alice, bob, gone));

    assertThat(refused.code()).isEqualTo("not_found");
    assertThat(refused.text()).isEqualTo("The user was not found.");
    assertThat(admins.cids()).containsExactly("alice");
  }

  private void recoveryKey(Person person) {
    db.update(
        "INSERT INTO g_user_recovery_key(user_id,key_hash,created_at) VALUES(?,'hash',now())",
        person.uuid());
  }
}
