package it.chalmers.gamma.accounts;

import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.testing.Browser;
import it.chalmers.gamma.testing.GammaTest;
import it.chalmers.gamma.testing.Given;
import it.chalmers.gamma.testing.Person;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class DeletingOwnAccountTest extends GammaTest {

  private Person bob;
  private Browser browser;
  private OwnAccountDeletion deletion;

  @BeforeEach
  void someoneIsSignedIn() {
    this.bob = given.member("bobby");
    this.browser = signIn(bob);
    this.deletion = new OwnAccountDeletion(browser);
  }

  @Test
  void theAccountIsGoneAndNobodyIsSignedInToIt() {
    var other = signIn(bob);

    deletion.delete(Given.PASSWORD);

    assertThat(browser.session().hasUser()).isFalse();
    assertThat(other.session().hasUser()).isFalse();
    assertThat(Passwords.accepted(browser(), "bobby", Given.PASSWORD)).isFalse();
    assertThat(Stored.tablesWith(db, bob.id())).containsExactly("g_session_cleanup");
    assertThat(mailTo("bobby@example.org")).isEmpty();
  }

  @Test
  void aWrongPasswordDeletesNothing() {
    var before = Stored.everything(db);

    for (String wrong : new String[] {"", "wrong horse battery"}) {
      var refused = refused(() -> deletion.delete(wrong));

      assertThat(refused.code()).isEqualTo("invalid_argument");
      assertThat(refused.fields()).isEqualTo(Map.of("password", "Incorrect password"));
    }
    assertThat(Stored.everything(db)).isEqualTo(before);
    assertThat(browser.session().hasUser()).isTrue();
  }

  @Test
  void whoeverRunsClientsHasToHaveDeletedTheirData() {
    given.clientOf(bob, "of bobby");

    var refused = refused(() -> deletion.delete(Given.PASSWORD));

    assertThat(refused.code()).isEqualTo("invalid_argument");
    assertThat(refused.fields())
        .isEqualTo(
            Map.of(
                "clientDataDeleted",
                "Confirm that you have deleted the personal data collected through your clients."));
    assertThat(browser.session().hasUser()).isTrue();
    deletion.deleteWithClients(Given.PASSWORD);
    assertThat(db.queryForList("SELECT 1 FROM g_client")).isEmpty();
    assertThat(browser.session().hasUser()).isFalse();
  }

  @Test
  void thePasswordIsCheckedBeforeAnythingIsSaidAboutClients() {
    given.clientOf(bob, "of bobby");

    var refused = refused(() -> deletion.delete("wrong horse battery"));

    assertThat(refused.fields()).containsOnlyKeys("password");
  }

  @Test
  void whoeverRunsAnOfficialClientIsAskedToDeleteTheDataAsWell() {
    given.approval(bob, given.officialClient("wiki"));

    deletion.delete(Given.PASSWORD);

    assertThat(
            db.queryForList(
                "SELECT cid,client_name,reason,cleared_at FROM g_data_deletion_request"))
        .singleElement()
        .satisfies(request ->
            assertThat(request)
                .containsEntry("cid", "bobby")
                .containsEntry("client_name", "wiki")
                .containsEntry("reason", "ACCOUNT_DELETED")
                .containsEntry("cleared_at", null));
  }

  @Test
  void aSessionThatIsRevokedMeanwhileDeletesNothing() throws Exception {
    try (var lock = hold("SELECT 1 FROM g_user WHERE user_id=? FOR UPDATE", bob.uuid())) {
      var deleting = deletingInBackground(deletion, Given.PASSWORD);
      lock.awaitWaiter()
          .db()
          .update("UPDATE g_user SET sessions_revoked_at=now() WHERE user_id=?", bob.uuid());
      lock.commit();

      assertThat(refused(deleting::answer).code()).isEqualTo("permission_denied");
    }
    assertThat(db.queryForList("SELECT cid FROM g_user", String.class)).containsExactly("bobby");
  }

  @Test
  void whenTheMailCannotBeWithdrawnTheAccountStays() {
    given.approval(bob, given.officialClient("wiki"));
    var before = Stored.everything(db);

    try (var broken = new Broken(db, "DELETE", "g_notification_outbox")) {
      assertThat(refused(() -> deletion.delete(Given.PASSWORD)).code()).isEqualTo("internal");
    }

    assertThat(Stored.everything(db)).isEqualTo(before);
    assertThat(browser.session().hasUser()).isTrue();
  }

  @Test
  void someoneWithoutAPasswordHasToHaveShownTheirPasskeyJustNow() {
    given.passkey(bob);
    given.noPassword(bob);
    var earlier = new OwnAccountDeletion(signIn(bob, Duration.ofMinutes(15)));

    var refused = refused(() -> earlier.delete(""));

    assertThat(refused.code()).isEqualTo("unauthenticated");
    assertThat(refused.location()).startsWith("/login/confirm?return-to=");
    assertThat(db.queryForList("SELECT 1 FROM g_user")).hasSize(1);
    new OwnAccountDeletion(signIn(bob)).delete("");
    assertThat(db.queryForList("SELECT 1 FROM g_user")).isEmpty();
  }

  @Test
  void someoneWhoLosesTheirPasswordMeanwhileHasToShowTheirPasskeyInstead() throws Exception {
    given.passkey(bob);
    var earlier = new OwnAccountDeletion(signIn(bob, Duration.ofMinutes(15), Factor.PASSKEY));
    try (var lock = hold("SELECT 1 FROM g_user WHERE user_id=? FOR UPDATE", bob.uuid())) {
      var deleting = deletingInBackground(earlier, Given.PASSWORD);
      lock.awaitWaiter().db().update("UPDATE g_user SET password=NULL WHERE user_id=?", bob.uuid());
      lock.commit();

      var refused = refused(deleting::answer);
      assertThat(refused.code()).isEqualTo("unauthenticated");
      assertThat(refused.location()).startsWith("/login/confirm?return-to=");
    }
    assertThat(db.queryForList("SELECT 1 FROM g_user")).hasSize(1);
  }

  @Test
  void thePageSaysWhichClientsKnowThePerson() {
    var alice = given.member("alice");
    given.clientOf(bob, "zebra of bobby");
    given.clientOf(bob, "Ape of bobby");
    given.approval(bob, given.officialClient("wiki"));
    given.approval(bob, given.officialClient("Bookings"));
    given.approval(bob, given.clientOf(alice, "of alice"));
    given.approval(bob, given.clientOf(alice, "Another of alice"));
    given.approval(alice, given.officialClient("only alice"));

    var page = deletion.show();

    assertThat(page.getOwnedClientsList()).containsExactly("Ape of bobby", "zebra of bobby");
    assertThat(page.getOfficialClientsList()).containsExactly("Bookings", "wiki");
    assertThat(page.getHasClearedDeletionRecords()).isFalse();
    assertThat(page.getClientOwnersList())
        .singleElement()
        .satisfies(owner -> {
          assertThat(owner.getName()).isEqualTo("Test 'alice' Person");
          assertThat(owner.getEmail()).isEqualTo("alice@example.org");
          assertThat(owner.getClientsList()).containsExactly("Another of alice", "of alice");
          assertThat(URLDecoder.decode(owner.getMailto(), StandardCharsets.UTF_8))
              .isEqualTo(
                  """
                  mailto:alice@example.org?subject=Delete my data from Another of alice, of alice\
                  &body=Hi Test,

                  Please delete all personal data you have about me in Another of alice, of alice.

                  My Gamma user id is %s and my cid is bobby.

                  Thanks,
                  Test
                  """
                      .formatted(bob.id())
                      .replace("\n", "\r\n"));
        });
  }

  @Test
  void thePageAlsoSaysWhichClientsWereAskedBefore() {
    var wiki = given.officialClient("wiki");
    var old = given.officialClient("old");
    db.update(
        """
        INSERT INTO g_data_deletion_request(data_deletion_request_id,user_id,client_uid,cid,client_name,reason,created_at)
        VALUES(gen_random_uuid(),?,?,'bobby','wiki','APPROVAL_REVOKED',now())
        """,
        bob.uuid(),
        wiki.uuid());
    db.update(
        """
        INSERT INTO g_data_deletion_request(data_deletion_request_id,user_id,client_uid,reason,created_at,cleared_at)
        VALUES(gen_random_uuid(),?,?,'APPROVAL_REVOKED',now(),now())
        """,
        bob.uuid(),
        old.uuid());

    var page = deletion.show();

    assertThat(page.getOfficialClientsList()).isEqualTo(List.of("wiki"));
    assertThat(page.getHasClearedDeletionRecords()).isTrue();
  }

  private static Background<Void> deletingInBackground(
      OwnAccountDeletion deletion, String password) {
    return inBackground(() -> {
      deletion.delete(password);
      return null;
    });
  }
}
