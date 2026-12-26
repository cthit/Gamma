package it.chalmers.gamma.signin.methods;

import static org.assertj.core.api.Assertions.assertThat;

import com.google.protobuf.Empty;
import it.chalmers.gamma.rpc.v1.GetEmailChangeRequest;
import it.chalmers.gamma.rpc.v1.MeServiceRpc;
import it.chalmers.gamma.rpc.v1.PasswordResetServiceRpc;
import it.chalmers.gamma.rpc.v1.PeopleServiceRpc;
import it.chalmers.gamma.rpc.v1.RequestEmailChangeRequest;
import it.chalmers.gamma.rpc.v1.RequestPasswordResetRequest;
import it.chalmers.gamma.rpc.v1.ResetSignInRequest;
import it.chalmers.gamma.testing.Browser;
import it.chalmers.gamma.testing.Given;
import it.chalmers.gamma.testing.Mailbox.Mail;
import it.chalmers.gamma.testing.Person;
import it.chalmers.gamma.testing.Refused;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** "Reset sign-in" on the page of a user, for someone who can no longer sign in. */
class ResettingAUsersSignInTest extends SignInMethodsFixture {

  @Test
  void theAdminGetsALinkThatStartsASetup() {
    var alice = given.member("alice");

    String link = reset(signIn(given.admin("bruno")), alice);

    assertThat(link).matches("http://localhost:8081/admin-recovery\\?token=[A-Za-z1-9]{72}");
    var browser = browser();
    assertThat(browser.post("/admin-recovery", "token", link.split("token=")[1]).location())
        .endsWith("/sign-in-setup");
    assertThat(new SetupPage(browser).show().getCid()).isEqualTo("alice");
  }

  @Test
  void theLinkIsNotKeptByTheBrowserOrInTheDatabase() {
    var alice = given.member("alice");
    var browser = signIn(given.admin("bruno"));
    var request =
        browser
            .rpcRequest(
                "gamma.web.v1.PeopleService/ResetSignIn",
                request(alice).toByteArray(),
                "application/proto")
            .build();

    var answer = browser.send(request);

    assertThat(answer.header("Cache-Control")).contains("no-store");
    assertThat(answer.header("Referrer-Policy")).isEqualTo("no-referrer");
    assertThat(answer.body()).contains("/admin-recovery?token=");
    String token = answer.body().split("token=")[1];
    assertThat(token).hasSizeGreaterThan(20);
    assertThat(tablesWith(token)).isEmpty();
  }

  @Test
  void everyOldWayInIsClosed() {
    var alice = given.member("alice");
    given.passkey(alice);
    given.authenticatorApp(alice);
    given.recoveryKey(alice);
    givenGrant(alice);
    String mailedLink = given.passwordResetLink(alice);
    var elsewhere = signIn(alice);
    var before = stored(alice);

    reset(signIn(given.admin("bruno")), alice);

    assertThat(stored(alice))
        .isEqualTo(new Stored(null, List.of(), null, null, false, true, before.generation() + 1));
    assertThat(elsewhere.isSignedIn()).isFalse();
    assertThat(hasGrant(alice)).isFalse();
    assertThat(browser().post("/forgot-password/finalize/passkey", "token", mailedLink).location())
        .isNull();
    assertThat(notices(alice))
        .containsExactly(
            "An admin reset how you sign in. Your old credentials and sessions were revoked. Email"
                + " recovery is off until you verify a current email address.");
  }

  @Test
  void thePersonIsToldButDoesNotGetTheLink() {
    var alice = given.member("alice");

    String link = reset(signIn(given.admin("bruno")), alice);

    assertThat(mailTo(alice.email()))
        .singleElement()
        .extracting(Mail::body)
        .asString()
        .isEqualTo(
            """
            The sign-in security of account alice changed.

            An admin reset how you sign in. Your old credentials and sessions were revoked. \
            Email recovery is off until you verify a current email address.

            If you did not do this, contact ita@chalmers.it immediately.\
            """)
        .doesNotContain(link);
  }

  @Test
  void nobodyElseIsAffected() {
    var carol = given.member("carol");
    given.passkey(carol);
    given.authenticatorApp(carol);
    given.recoveryKey(carol);
    givenGrant(carol);
    var elsewhere = signIn(carol);
    var before = stored(carol);

    reset(signIn(given.admin("bruno")), given.member("alice"));

    assertThat(stored(carol)).isEqualTo(before);
    assertThat(elsewhere.isSignedIn()).isTrue();
    assertThat(hasGrant(carol)).isTrue();
    assertThat(mailTo(carol.email())).isEmpty();
  }

  @Test
  void linksThatWaitToBeMailedAreNeverSent() {
    var alice = given.member("alice");
    var admin = signIn(given.admin("bruno"));
    queueEmailChange(alice, "new@example.org");
    queuePasswordReset(alice);

    reset(admin, alice);

    assertThat(mailTo(alice.email()))
        .extracting(Mail::subject)
        .containsExactly("Your sign-in security at the IT division of Chalmers changed");
    assertThat(mailTo("new@example.org")).isEmpty();
  }

  @Test
  void aStartedEmailChangeIsCancelled() {
    var alice = given.member("alice");
    given.passkey(alice);
    queueEmailChange(alice, "new@example.org");
    String token = lastMailTo("new@example.org").link().split("token=")[1];
    assertThat(isValidEmailChange(alice, token)).isTrue();

    reset(signIn(given.admin("bruno")), alice);

    given.passkey(alice);
    assertThat(isValidEmailChange(alice, token)).isFalse();
  }

  @Test
  void theWrongCodesOfTheDayAreForgiven() {
    var alice = given.member("alice");
    for (String limit : List.of("totp:", "sign-in-email-code:", "sign-in-email-mail:")) {
      redis.opsForValue().set("throttle:" + limit + alice.id(), "10");
    }

    reset(signIn(given.admin("bruno")), alice);

    assertThat(redis.keys("throttle:*" + alice.id())).isEmpty();
  }

  @Test
  void aNewLinkReplacesTheOldOne() {
    var alice = given.member("alice");
    var admin = signIn(given.admin("bruno"));
    String first = reset(admin, alice);

    String second = reset(admin, alice);

    assertThat(redeem(first)).isNull();
    assertThat(redeem(second)).endsWith("/sign-in-setup");
  }

  @Test
  void aNewLinkEndsASetupThatTheOldOneStarted() {
    var alice = given.member("alice");
    var setup = setUpWithAdminLink(alice);
    setup.show();

    reset(signIn(given.admin("bruno")), alice);

    assertThat(refused(setup::show).location()).isEqualTo("/login?sign-in-setup-expired");
  }

  @Test
  void adminsAndLockedAccountsAreNotReset() {
    var bruno = given.admin("bruno");
    var otherAdmin = given.admin("carol");
    var locked = given.lockedMember("alice");
    var browser = signIn(bruno);
    var before = everythingStored();

    assertRefused(browser, bruno, "Admins can't reset how they sign in themselves.");
    assertRefused(
        browser,
        otherAdmin,
        "Remove this user's admin rights first, recover their account, and give the rights back"
            + " once they have set up a new passkey.");
    assertRefused(browser, locked, "Unlock this user before resetting how they sign in.");

    assertThat(everythingStored()).isEqualTo(before);
  }

  @Test
  void anUnknownUserIsNotFound() {
    var browser = signIn(given.admin("bruno"));

    for (String id : List.of(UUID.randomUUID().toString(), "no id", "")) {
      var refused =
          refused(() ->
              browser.call(
                  "gamma.web.v1.PeopleService/ResetSignIn",
                  ResetSignInRequest.newBuilder().setId(id).build(),
                  Empty.getDefaultInstance()));
      assertThat(refused.code()).isEqualTo("not_found");
      assertThat(refused.text()).isEqualTo("The user was not found.");
    }
  }

  @Test
  void anAdminWhoIsDemotedLockedOrSignedOutMeanwhileGetsNoLink() {
    var alice = given.member("alice");
    var before = stored(alice);

    assertDeniedAfter("DELETE FROM g_admin_user WHERE user_id=?", given.admin("bruno"), alice);
    assertDeniedAfter("UPDATE g_user SET locked=true WHERE user_id=?", given.admin("carol"), alice);
    assertDeniedAfter(
        "UPDATE g_user SET sessions_revoked_at=now() WHERE user_id=?", given.admin("david"), alice);

    assertThat(stored(alice)).isEqualTo(before);
    assertThat(notices(alice)).isEmpty();
  }

  @Test
  void aUserWhoIsPromotedOrLockedMeanwhileIsNotReset() {
    var admin = signIn(given.admin("bruno"));
    var alice = given.member("alice");
    var carol = given.member("carol");

    assertThat(
            resetAfter("INSERT INTO g_admin_user(user_id,created_at) VALUES(?,now())", admin, alice)
                .text())
        .startsWith("Remove this user's admin rights first");
    assertThat(resetAfter("UPDATE g_user SET locked=true WHERE user_id=?", admin, carol).text())
        .startsWith("Unlock this user");

    assertThat(stored(alice).password()).isNotNull();
    assertThat(stored(carol).password()).isNotNull();
  }

  @Test
  void aResetThatCannotBeNotifiedLeavesEverythingAsItWas() {
    var alice = given.member("alice");
    given.passkey(alice);
    given.authenticatorApp(alice);
    given.recoveryKey(alice);
    givenGrant(alice);
    var admin = signIn(given.admin("bruno"));
    queueEmailChange(alice, "new@example.org");
    String mailedLink = given.passwordResetLink(alice);
    redis.opsForValue().set("throttle:totp:" + alice.id(), "10");
    var elsewhere = signIn(alice, Duration.ZERO, Factor.PASSKEY);
    var before = everythingStored();

    try (var _ = failing("INSERT ON g_notification_outbox")) {
      var refused = refused(() -> reset(admin, alice));
      assertThat(refused.code()).isEqualTo("internal");
      assertThat(refused.text()).isEqualTo("Something went wrong. Try again.");
    }

    assertThat(everythingStored()).isEqualTo(before);
    assertThat(elsewhere.isSignedIn()).isTrue();
    assertThat(hasGrant(alice)).isTrue();
    assertThat(redis.hasKey("throttle:totp:" + alice.id())).isTrue();
    assertThat(lastMailTo("new@example.org").link()).startsWith("/me/confirm-email?token=");
    assertThat(notices(alice)).isEmpty();
    assertThat(isValidMailedLink(mailedLink)).isTrue();

    assertThat(redeem(reset(admin, alice))).endsWith("/sign-in-setup");
  }

  private static ResetSignInRequest request(Person person) {
    return ResetSignInRequest.newBuilder().setId(person.id()).build();
  }

  private static String reset(Browser admin, Person person) {
    return admin.rpc(PeopleServiceRpc.class).resetSignIn(request(person)).getRecoveryLink();
  }

  private String redeem(String link) {
    return browser().post("/admin-recovery", "token", link.split("token=")[1]).location();
  }

  private static void assertRefused(Browser admin, Person person, String text) {
    var refused = refused(() -> reset(admin, person));
    assertThat(refused.code()).isEqualTo("failed_precondition");
    assertThat(refused.text()).isEqualTo(text);
  }

  private void assertDeniedAfter(String change, Person admin, Person person) {
    var browser = signIn(admin);
    var call =
        hold("SELECT pg_advisory_xact_lock(7102463)")
            .during(
                () -> refused(() -> reset(browser, person)),
                other -> other.update(change, admin.uuid()));

    assertThat(call.code()).as(change).isEqualTo("permission_denied");
  }

  private Refused resetAfter(String change, Browser admin, Person person) {
    return hold(person)
        .during(
            () -> refused(() -> reset(admin, person)),
            other -> other.update(change, person.uuid()));
  }

  private boolean isValidEmailChange(Person person, String token) {
    return signIn(person, Duration.ZERO, Factor.PASSKEY)
        .rpc(MeServiceRpc.class)
        .getEmailChange(GetEmailChangeRequest.newBuilder().setToken(token).build())
        .getValid();
  }

  private void queueEmailChange(Person person, String address) {
    signIn(person, Duration.ZERO, factors(person))
        .rpc(MeServiceRpc.class)
        .requestEmailChange(
            RequestEmailChangeRequest.newBuilder()
                .setNewEmail(address)
                .setCurrentPassword(Given.PASSWORD)
                .build());
  }

  private Factor[] factors(Person person) {
    return stored(person).passkeys().isEmpty()
        ? new Factor[] {Factor.PASSWORD, Factor.EMAIL}
        : new Factor[] {Factor.PASSKEY};
  }

  private void queuePasswordReset(Person person) {
    browser()
        .rpc(PasswordResetServiceRpc.class)
        .requestPasswordReset(
            RequestPasswordResetRequest.newBuilder().setCidOrEmail(person.cid()).build());
  }
}
