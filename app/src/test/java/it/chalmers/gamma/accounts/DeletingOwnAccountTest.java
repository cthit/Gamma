package it.chalmers.gamma.accounts;

import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.testing.Browser;
import it.chalmers.gamma.testing.GammaTest;
import it.chalmers.gamma.testing.Given;
import it.chalmers.gamma.testing.Person;
import java.time.Duration;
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
    assertThat(passwordWorks("bobby", Given.PASSWORD)).isFalse();
    assertThat(tablesWith(bob.id())).containsExactly("g_session_cleanup");
    assertThat(mailTo("bobby@example.org")).isEmpty();
  }

  @Test
  void deletingAnAccountWithSeveralAvatarsRecordsOneRequestPerOfficialClient() {
    given.avatar(bob, "old.png");
    given.avatar(bob, "new.png");
    var wiki = given.officialClient("wiki");
    given.approval(bob, wiki);

    deletion.delete(Given.PASSWORD);

    assertThat(count("g_user")).isZero();
    assertThat(count("g_user_avatar_uri")).isZero();
    assertThat(db.queryForList("SELECT image_uri FROM g_image_removal", String.class))
        .containsExactlyInAnyOrder("old.png", "new.png");
    assertThat(
            count(
                "g_data_deletion_request WHERE user_id=? AND client_uid=?",
                bob.uuid(),
                wiki.uuid()))
        .isOne();
  }

  @Test
  void aWrongPasswordDeletesNothing() {
    var before = everythingStored();

    for (String wrong : new String[] {"", "wrong horse battery"}) {
      var refused = refused(() -> deletion.delete(wrong));

      assertThat(refused.code()).isEqualTo("invalid_argument");
      assertThat(refused.fields()).isEqualTo(Map.of("password", "Incorrect password"));
    }
    assertThat(everythingStored()).isEqualTo(before);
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
    assertThat(count("g_client")).isZero();
    assertThat(browser.session().hasUser()).isFalse();
  }

  @Test
  void aClientWithNoDescriptionStillRequiresConfirmation() {
    var client = given.clientOf(bob, "legacy");
    db.update("UPDATE g_client SET description=NULL WHERE client_uid=?", client.uuid());

    var refused = refused(() -> deletion.delete(Given.PASSWORD));

    assertThat(refused.fields()).containsOnlyKeys("clientDataDeleted");
    assertThat(count("g_client WHERE created_by=?", bob.uuid())).isOne();
    assertThat(browser.session().hasUser()).isTrue();
  }

  @Test
  void thePasswordIsCheckedBeforeAnythingIsSaidAboutClients() {
    given.clientOf(bob, "of bobby");

    var refused = refused(() -> deletion.delete("wrong horse battery"));

    assertThat(refused.fields()).containsOnlyKeys("password");
  }

  @Test
  void aSessionThatIsRevokedMeanwhileDeletesNothing() {
    var refused =
        refused(() ->
            hold(bob)
                .during(
                    () -> deletion.delete(Given.PASSWORD),
                    other ->
                        other.update(
                            "UPDATE g_user SET sessions_revoked_at=now() WHERE user_id=?",
                            bob.uuid())));

    assertThat(refused.code()).isEqualTo("permission_denied");
    assertThat(db.queryForList("SELECT cid FROM g_user", String.class)).containsExactly("bobby");
  }

  @Test
  void theAccountIsNotHeldWhileTheDeletionWaitsForAChangeByAnAdmin() {
    var refused =
        refused(() ->
            holdAdminChanges()
                .during(
                    () -> deletion.delete(Given.PASSWORD),
                    other ->
                        other.update("UPDATE g_user SET locked=true WHERE user_id=?", bob.uuid())));

    assertThat(refused.code()).isEqualTo("permission_denied");
    assertThat(count("g_user WHERE locked")).isOne();
  }

  @Test
  void whenTheMailCannotBeWithdrawnTheAccountStays() {
    given.approval(bob, given.officialClient("wiki"));
    var before = everythingStored();

    try (var _ = failing("DELETE ON g_notification_outbox")) {
      assertThat(refused(() -> deletion.delete(Given.PASSWORD)).code()).isEqualTo("internal");
    }

    assertThat(everythingStored()).isEqualTo(before);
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
    assertThat(count("g_user")).isOne();
    new OwnAccountDeletion(signIn(bob)).delete("");
    assertThat(count("g_user")).isZero();
  }

  @Test
  void someoneWhoLosesTheirPasswordMeanwhileHasToShowTheirPasskeyInstead() {
    given.passkey(bob);
    var earlier = new OwnAccountDeletion(signIn(bob, Duration.ofMinutes(15), Factor.PASSKEY));

    var refused =
        refused(() ->
            hold(bob)
                .during(
                    () -> earlier.delete(Given.PASSWORD),
                    other ->
                        other.update(
                            "UPDATE g_user SET password=NULL WHERE user_id=?", bob.uuid())));

    assertThat(refused.code()).isEqualTo("unauthenticated");
    assertThat(refused.location()).startsWith("/login/confirm?return-to=");
    assertThat(count("g_user")).isOne();
  }
}
