package it.chalmers.gamma.accounts;

import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.rpc.v1.AdminRecoveryServiceRpc;
import it.chalmers.gamma.rpc.v1.GetAdminRecoveryRequest;
import it.chalmers.gamma.rpc.v1.ResetSignInRequest;
import it.chalmers.gamma.testing.Browser;
import it.chalmers.gamma.testing.GammaTest;
import it.chalmers.gamma.testing.Given;
import it.chalmers.gamma.testing.Person;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class ResettingSignInTest extends GammaTest {

  private Person alice;
  private Person bob;
  private Browser admin;
  private Users users;

  @BeforeEach
  void anAdminIsSignedIn() {
    this.alice = given.admin("alice");
    this.bob = given.member("bobby");
    this.admin = signIn(alice);
    this.users = Users.of(admin);
  }

  @Test
  void theAdminGetsALinkThatWorksUntilTheNextOneIsMade() {
    var first = users.resetSignIn(bob);
    assertThat(first).startsWith(Browser.ORIGIN + "/admin-recovery?token=");
    assertThat(works(first)).isTrue();

    var second = users.resetSignIn(bob);

    assertThat(works(first)).isFalse();
    assertThat(works(second)).isTrue();
  }

  @Test
  void everyOldWayToSignInIsGone() {
    given.passkey(bob);
    db.update(
        "INSERT INTO g_user_totp(user_id,secret,last_used_time_step,created_at) VALUES(?,'x',0,now())",
        bob.uuid());
    db.update(
        "INSERT INTO g_user_recovery_key(user_id,key_hash,created_at) VALUES(?,'hash',now())",
        bob.uuid());
    var phone = signIn(bob);

    users.resetSignIn(bob);

    var signIn = users.account(bob).getSignInMethods();
    assertThat(signIn.getHasPassword()).isFalse();
    assertThat(signIn.getPasskeys()).isZero();
    assertThat(signIn.getAuthenticatorApp()).isFalse();
    assertThat(signIn.getRecoveryKey()).isFalse();
    assertThat(signIn.getEmailRecovery()).isFalse();
    assertThat(phone.session().hasUser()).isFalse();
    assertThat(Passwords.accepted(browser(), "bobby", Given.PASSWORD)).isFalse();
  }

  @Test
  void thePersonIsToldButDoesNotGetTheLink() {
    var link = users.resetSignIn(bob);

    assertThat(mailTo("bobby@example.org"))
        .singleElement()
        .satisfies(mail -> {
          assertThat(mail.subject())
              .isEqualTo("Your sign-in security at the IT division of Chalmers changed");
          assertThat(mail.body())
              .isEqualTo(
                  """
                  The sign-in security of account bobby changed.

                  An admin reset how you sign in. Your old credentials and sessions were revoked. \
                  Email recovery is off until you verify a current email address.

                  If you did not do this, contact ita@chalmers.it immediately.\
                  """)
              .doesNotContain(link);
        });
  }

  @Test
  void theLinkIsStoredNeitherByBrowsersNorInTheDatabase() {
    var request =
        admin
            .rpcRequest(
                "gamma.web.v1.PeopleService/ResetSignIn",
                ResetSignInRequest.newBuilder().setId(bob.id()).build().toByteArray(),
                "application/proto")
            .build();

    var answer = admin.send(request);

    assertThat(answer.status()).isEqualTo(200);
    assertThat(answer.header("Cache-Control")).isEqualTo("no-store");
    assertThat(answer.header("Referrer-Policy")).isEqualTo("no-referrer");
    var token = answer.body().substring(answer.body().indexOf("token=") + 6);
    assertThat(token).hasSizeGreaterThan(20);
    assertThat(Stored.tablesWith(db, token)).isEmpty();
  }

  @Test
  void adminsCannotResetThemselves() {
    refusesToReset(alice, "Admins can't reset how they sign in themselves.");
  }

  @Test
  void anotherAdminHasToLoseTheirRightsFirst() {
    refusesToReset(
        given.admin("carol"),
        "Remove this user's admin rights first, recover their account, and give the rights back"
            + " once they have set up a new passkey.");
  }

  @Test
  void aLockedPersonHasToBeUnlockedFirst() {
    refusesToReset(
        given.lockedMember("carol"), "Unlock this user before resetting how they sign in.");
  }

  private void refusesToReset(Person person, String reason) {
    var before = Stored.everything(db);

    var refused = refused(() -> users.resetSignIn(person));

    assertThat(refused.code()).isEqualTo("failed_precondition");
    assertThat(refused.text()).isEqualTo(reason);
    assertThat(Stored.everything(db)).isEqualTo(before);
  }

  @Test
  void someoneWhoDoesNotExistIsNotFound() {
    var refused = refused(() -> users.resetSignIn(new Person(UUID.randomUUID(), "nobody", "")));

    assertThat(refused.code()).isEqualTo("not_found");
    assertThat(refused.text()).isEqualTo("The user was not found.");
  }

  @Test
  void whenThePersonCannotBeToldEverythingStaysAsItWas() {
    given.passkey(bob);
    db.update(
        "INSERT INTO g_user_recovery_key(user_id,key_hash,created_at) VALUES(?,'hash',now())",
        bob.uuid());
    var phone = signIn(bob);
    new OwnAccount(phone).changeEmail("new@example.org", Given.PASSWORD);
    redis.opsForValue().set("throttle:totp:" + bob.id(), "10");
    var before = Stored.everything(db);

    try (var broken = new Broken(db, "INSERT", "g_notification_outbox")) {
      assertThat(refused(() -> users.resetSignIn(bob)).code()).isEqualTo("internal");
    }

    assertThat(Stored.everything(db)).isEqualTo(before);
    assertThat(phone.session().hasUser()).isTrue();
    assertThat(redis.opsForValue().get("throttle:totp:" + bob.id())).isEqualTo("10");
    assertThat(works(users.resetSignIn(bob))).isTrue();
    assertThat(redis.keys("throttle:totp:*")).isEmpty();
  }

  @Test
  void aCorrectedEmailDoesNotStopTheLink() {
    var link = users.resetSignIn(bob);

    users.save(users.open(bob).setEmail("right@example.org"));

    assertThat(works(link)).isTrue();
  }

  @Test
  void aPersonWhoIsLockedOrMadeAdminMeanwhileCannotUseTheLink() {
    var carol = given.member("carol");
    var ofBob = users.resetSignIn(bob);
    var ofCarol = users.resetSignIn(carol);

    users.lock(bob);
    given.adminRights(carol);

    assertThat(works(ofBob)).isFalse();
    assertThat(works(ofCarol)).isFalse();
  }

  private boolean works(String link) {
    return browser()
        .rpc(AdminRecoveryServiceRpc.class)
        .getAdminRecovery(
            GetAdminRecoveryRequest.newBuilder()
                .setToken(link.substring(link.indexOf("token=") + 6))
                .build())
        .getValid();
  }
}
