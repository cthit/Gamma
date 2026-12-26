package it.chalmers.gamma.accounts;

import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.testing.GammaTest;
import it.chalmers.gamma.testing.Given;
import it.chalmers.gamma.testing.Person;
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
    given.approval(bob, given.clientOf(alice, "of alice"));
    given.adminRecoveryLink(bob);
    var own = new OwnAccount(signIn(bob));
    own.setAvatar(Pictures.png());
    own.changeEmail("new@example.org", Given.PASSWORD);
    db.update("INSERT INTO g_gdpr_trained(user_id,created_at) VALUES(?,now())", bob.uuid());
    db.update(
        "INSERT INTO g_user_totp(user_id,secret,last_used_time_step,created_at) VALUES(?,'x',0,now())",
        bob.uuid());
    db.update(
        "INSERT INTO g_user_recovery_key(user_id,key_hash,created_at) VALUES(?,'hash',now())",
        bob.uuid());
    assertThat(Stored.tablesWith(db, bob.id())).hasSizeGreaterThan(8);

    users.delete(bob);

    assertThat(Stored.tablesWith(db, bob.id())).containsExactly("g_session_cleanup");
    jobs.removeSessionsOfDeletedAccounts();
    assertThat(Stored.tablesWith(db, bob.id())).isEmpty();
    assertThat(Stored.tablesWith(db, "bobby")).isEmpty();
    assertThat(db.queryForList("SELECT 1 FROM g_image_removal")).hasSize(1);
    assertThat(db.queryForList("SELECT 1 FROM g_membership")).isEmpty();
    assertThat(refused(() -> users.account(bob)).code()).isEqualTo("not_found");
  }

  @Test
  void theClientsOfThePersonGoWithTheirKeysAndTexts() {
    var client = given.clientOf(bob, "of bobby");
    var key = given.keyOf(client);
    var kept = given.clientOf(alice, "of alice");
    given.approval(alice, client);
    int texts = db.queryForObject("SELECT count(*) FROM g_text", Integer.class);

    users.delete(bob);

    assertThat(db.queryForList("SELECT client_uid FROM g_client", UUID.class))
        .containsExactly(kept.uuid());
    assertThat(Stored.tablesWith(db, client.id())).isEmpty();
    assertThat(Stored.tablesWith(db, key.id())).isEmpty();
    assertThat(db.queryForObject("SELECT count(*) FROM g_text", Integer.class))
        .isEqualTo(texts - 2);
  }

  @Test
  void whoeverRunsAnOfficialClientIsAskedToDeleteTheDataAsWell() {
    var wiki = given.officialClient("wiki");
    given.approval(bob, wiki);
    given.approval(bob, given.clientOf(alice, "of alice"));
    given.officialClient("never used");

    users.delete(bob);

    assertThat(
            db.queryForList(
                "SELECT cid,client_name,reason,cleared_at,user_id::text,client_uid::text FROM g_data_deletion_request"))
        .singleElement()
        .satisfies(request ->
            assertThat(request)
                .containsEntry("cid", "bobby")
                .containsEntry("client_name", "wiki")
                .containsEntry("reason", "ACCOUNT_DELETED")
                .containsEntry("cleared_at", null)
                .containsEntry("user_id", bob.id())
                .containsEntry("client_uid", wiki.id()));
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
    var before = Stored.everything(db);

    users.delete(bob);
    var refused = refused(() -> users.delete("bobby"));

    assertThat(refused.code()).isEqualTo("not_found");
    assertThat(refused.text()).isEqualTo("The user was not found.");
    assertThat(Stored.everything(db)).isEqualTo(before);
  }

  @Test
  void nothingIsDeletedWhenTheMailToThePersonCannotBeWithdrawn() {
    given.approval(bob, given.officialClient("wiki"));
    var before = Stored.everything(db);

    try (var broken = new Broken(db, "DELETE", "g_notification_outbox")) {
      assertThat(refused(() -> users.delete(bob)).code()).isEqualTo("internal");
    }

    assertThat(Stored.everything(db)).isEqualTo(before);
    users.delete(bob);
    assertThat(db.queryForList("SELECT cid FROM g_user", String.class)).containsExactly("alice");
  }
}
