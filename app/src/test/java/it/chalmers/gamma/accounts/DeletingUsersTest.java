package it.chalmers.gamma.accounts;

import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.testing.GammaTest;
import it.chalmers.gamma.testing.Given;
import it.chalmers.gamma.testing.Person;
import it.chalmers.gamma.testing.Picture;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class DeletingUsersTest extends GammaTest {

  private Person alice;
  private Person bob;
  private Users users;

  @BeforeEach
  void anAdminIsSignedIn() {
    this.alice = given.admin("alice");
    this.bob = given.member("bobby");
    this.users = Users.of(signIn(alice));
  }

  @Test
  void nothingAboutThePersonIsLeft() {
    given.passkey(bob);
    given.membership(
        bob,
        given.group("digit-25", given.superGroup("digit", "committee")),
        given.post("Chairman"));
    var client = given.clientOf(alice, "of alice");
    for (var person : List.of(alice, bob)) {
      given.approval(person, client);
      given.contactReminder(person, client);
      given.grant(person, client);
      given.authority(client, "staff", person);
    }
    given.adminRecoveryLink(bob);
    var own = new OwnAccount(signIn(bob));
    own.setAvatar(Picture.png(0));
    own.changeEmail("new@example.org", Given.PASSWORD);
    given.gdprTraining(bob);
    given.authenticatorApp(bob);
    given.recoveryKey(bob);
    assertThat(tablesWith(bob.id())).hasSizeGreaterThan(12);
    var ofAlice = tablesWith(alice.id());

    users.delete(bob);

    assertThat(tablesWith(bob.id())).containsExactly("g_session_cleanup");
    jobs.removeSessionsOfDeletedAccounts();
    assertThat(tablesWith(bob.id())).isEmpty();
    assertThat(tablesWith("bobby")).isEmpty();
    assertThat(tablesWith(alice.id())).isEqualTo(ofAlice);
    assertThat(count("g_image_removal")).isOne();
    assertThat(count("g_membership")).isZero();
    assertThat(refused(() -> users.account(bob)).code()).isEqualTo("not_found");
  }

  @Test
  void theClientsOfThePersonGoWithTheirKeysAndTexts() {
    var client = given.clientOf(bob, "of bobby");
    var key = given.keyOf(client);
    var kept = given.clientOf(alice, "of alice");
    given.approval(alice, client);
    int texts = count("g_text");

    users.delete(bob);

    assertThat(db.queryForList("SELECT client_uid FROM g_client", UUID.class))
        .containsExactly(kept.uuid());
    assertThat(tablesWith(client.id())).isEmpty();
    assertThat(tablesWith(key.id())).isEmpty();
    assertThat(count("g_text")).isEqualTo(texts - 2);
  }

  @Test
  void whatSomeoneClearedStaysClearedWithoutTheirName() {
    db.update(
        """
        INSERT INTO g_data_deletion_request(data_deletion_request_id,user_id,client_uid,reason,cleared_by,cleared_at,created_at)
        VALUES(gen_random_uuid(),gen_random_uuid(),gen_random_uuid(),'ACCOUNT_DELETED',?,now(),now())
        """,
        bob.uuid());

    users.delete(bob);

    assertThat(count("g_data_deletion_request WHERE cleared_by IS NULL AND cleared_at IS NOT NULL"))
        .isOne();
  }

  @Test
  void theCidAndEmailCanBeUsedByANewAccount() {
    users.delete(bob);

    var id = users.create(Users.form("bobby").setEmail(bob.email()));

    assertThat(id).isNotEqualTo(bob.id());
    assertThat(users.account(id).getCid()).isEqualTo("bobby");
  }

  @Test
  void adminsMayDeleteThemselvesWhenAnotherAdminCanSignIn() {
    given.admin("carol");
    var browser = signIn(alice);

    Users.of(browser).delete(alice);

    assertThat(browser.session().hasUser()).isFalse();
    assertThat(db.queryForList("SELECT cid FROM g_user", String.class))
        .containsExactlyInAnyOrder("bobby", "carol");
  }

  @Test
  void deletingSomeoneWhoIsAlreadyGoneChangesNothing() {
    users.delete(bob);
    var before = everythingStored();

    users.delete(bob);
    var refused = refused(() -> users.delete("bobby"));

    assertThat(refused.code()).isEqualTo("not_found");
    assertThat(refused.text()).isEqualTo("The user was not found.");
    assertThat(everythingStored()).isEqualTo(before);
  }

  @Test
  void nothingIsDeletedWhenTheMailToThePersonCannotBeWithdrawn() {
    given.approval(bob, given.officialClient("wiki"));
    var before = everythingStored();

    try (var _ = failing("DELETE ON g_notification_outbox")) {
      assertThat(refused(() -> users.delete(bob)).code()).isEqualTo("internal");
    }

    assertThat(everythingStored()).isEqualTo(before);
    users.delete(bob);
    assertThat(db.queryForList("SELECT cid FROM g_user", String.class)).containsExactly("alice");
  }
}
