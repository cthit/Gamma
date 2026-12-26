package it.chalmers.gamma.signin.methods;

import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.rpc.v1.AdminRecoveryServiceRpc;
import it.chalmers.gamma.rpc.v1.GetAdminRecoveryRequest;
import it.chalmers.gamma.testing.Browser;
import it.chalmers.gamma.testing.Page;
import it.chalmers.gamma.testing.Person;
import java.net.http.HttpRequest.BodyPublishers;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

/** The page behind the link that an admin gives to someone who cannot sign in. */
class RecoveryLinkTest extends SignInMethodsFixture {

  @Test
  void openingTheLinkDoesNotUseIt() {
    var alice = given.member("alice");
    String token = given.adminRecoveryLink(alice);
    var before = stored(alice);
    var browser = browser();

    var page = browser.get("/admin-recovery?token=" + token);

    assertThat(page.status()).isEqualTo(200);
    assertThat(page.header("Cache-Control")).contains("no-store");
    assertThat(page.header("Referrer-Policy")).isEqualTo("no-referrer");
    assertThat(isValid(browser, token)).isTrue();
    assertThat(isValid(browser, token)).isTrue();
    assertThat(stored(alice)).isEqualTo(before);
  }

  @Test
  void usingTheLinkStartsASetupInANewSession() {
    var alice = given.member("alice");
    given.passkey(alice);
    var elsewhere = signIn(alice);
    givenGrant(alice);
    var browser = browser();
    browser.csrf();
    String anonymousSession = browser.sessionId();

    var page = use(browser, given.adminRecoveryLink(alice));

    assertThat(page.location()).endsWith("/sign-in-setup");
    assertThat(page.header("Cache-Control")).contains("no-store");
    assertThat(browser.sessionId()).isNotEqualTo(anonymousSession);
    assertThat(stored(alice).password()).isNull();
    assertThat(stored(alice).passkeys()).isEmpty();
    assertThat(stored(alice).emailRecovery()).isFalse();
    assertThat(stored(alice).emailUnverified()).isTrue();
    assertThat(isSignedIn(elsewhere)).isFalse();
    assertThat(hasGrant(alice)).isFalse();
    assertThat(notices(alice))
        .containsExactly(
            "An admin-issued recovery link was used to set up new sign-in credentials. Email"
                + " recovery remains off.");
  }

  @Test
  void theLinkWorksOnce() {
    var alice = given.member("alice");
    String token = given.adminRecoveryLink(alice);
    use(browser(), token);
    var after = stored(alice);

    assertBad(token);

    assertThat(stored(alice)).isEqualTo(after);
  }

  @Test
  void twoBrowsersWithTheLinkGetOneSetup() throws Exception {
    var alice = given.member("alice");
    String token = given.adminRecoveryLink(alice);
    var before = stored(alice);

    try (var lock = hold("SELECT 1 FROM g_user WHERE user_id=? FOR UPDATE", alice.uuid())) {
      var one = inBackground(() -> use(browser(), token));
      var two = inBackground(() -> use(browser(), token));
      lock.awaitWaiters(2);
      lock.commit();

      assertThat(Stream.of(one.answer(), two.answer()).map(Page::status))
          .containsExactlyInAnyOrder(302, 200);
    }

    assertThat(stored(alice).generation()).isEqualTo(before.generation() + 1);
  }

  @Test
  void aBadLinkChangesNothing() {
    var alice = given.member("alice");
    given.adminRecoveryLink(alice);
    var before = stored(alice);

    assertBad("");
    assertBad(" ");
    assertBad("unknown");

    assertThat(stored(alice)).isEqualTo(before);
  }

  @Test
  void theLinkWorksForFifteenMinutes() {
    String token = given.adminRecoveryLink(given.member("alice"));
    db.update("UPDATE g_password_reset SET created_at=now()-INTERVAL '14 minutes 30 seconds'");
    assertThat(isValid(browser(), token)).isTrue();

    db.update("UPDATE g_password_reset SET created_at=now()-INTERVAL '15 minutes 1 second'");

    assertBad(token);
  }

  @Test
  void theLinkIsDeadForALockedAccountAndForAnAdmin() {
    var alice = given.member("alice");
    String forLocked = given.adminRecoveryLink(alice);
    db.update("UPDATE g_user SET locked=true WHERE user_id=?", alice.uuid());
    var bruno = given.member("bruno");
    String forAdmin = given.adminRecoveryLink(bruno);
    given.adminRights(bruno);

    assertBad(forLocked);
    assertBad(forAdmin);

    assertThat(stored(alice).password()).isNotNull();
    assertThat(stored(bruno).password()).isNotNull();
  }

  @Test
  void theLinkIsDeadWhenTheAccountIsPromotedWhileItIsUsed() throws Exception {
    var alice = given.member("alice");
    String token = given.adminRecoveryLink(alice);

    try (var lock = hold("SELECT 1 FROM g_user WHERE user_id=? FOR UPDATE", alice.uuid())) {
      var call = inBackground(() -> use(browser(), token));
      lock.awaitWaiter();
      lock.db()
          .update("INSERT INTO g_admin_user(user_id,created_at) VALUES(?,now())", alice.uuid());
      lock.commit();

      assertThat(call.answer().location()).isNull();
    }

    assertThat(stored(alice).password()).isNotNull();
  }

  @Test
  void theLinkIsDeadAfterTheSessionsWereEnded() {
    var alice = given.member("alice");
    String token = given.adminRecoveryLink(alice);

    endSessions(alice);

    assertBad(token);
  }

  @Test
  void aCorrectedAddressLeavesTheLinkButNotAMailedOne() {
    var alice = given.member("alice");
    var bruno = given.member("bruno");
    String fromAdmin = given.adminRecoveryLink(alice);
    String mailed = givenEmailedResetLink(bruno);

    db.update("UPDATE g_user SET email=cid || '@new.example.org'");

    assertThat(useMailed(mailed).location()).isNull();
    assertThat(use(browser(), fromAdmin).location()).endsWith("/sign-in-setup");
  }

  @Test
  void linksFromAnAdminAndMailedLinksAreNotInterchangeable() {
    var alice = given.member("alice");
    String fromAdmin = given.adminRecoveryLink(alice);
    var bruno = given.member("bruno");
    String mailed = givenEmailedResetLink(bruno);
    var before = stored(bruno);

    assertThat(useMailed(fromAdmin).location()).isNull();
    assertBad(mailed);

    assertThat(stored(bruno)).isEqualTo(before);
    assertThat(use(browser(), fromAdmin).location()).endsWith("/sign-in-setup");
    assertThat(useMailed(mailed).location()).endsWith("/sign-in-setup");
  }

  @Test
  void theLinkWorksWhenTheClockOfTheDatabaseWentBack() {
    var alice = given.member("alice");
    db.update("UPDATE g_user SET sessions_revoked_at=now()+INTERVAL '1 day'");

    var setup = setUpWithAdminLink(alice);
    setup.saveRecoveryKey();
    setup.setPassword();

    assertThat(setup.show().getDone()).isTrue();
  }

  @Test
  void aLinkThatCouldNotBeUsedWorksAgain() {
    var alice = given.member("alice");
    String token = given.adminRecoveryLink(alice);
    var before = stored(alice);
    var browser = browser();

    whileMailCannotBeQueued(() -> assertThat(use(browser, token).status()).isEqualTo(500));

    assertThat(stored(alice)).isEqualTo(before);
    assertThat(isValid(browser(), token)).isTrue();
    assertThat(use(browser(), token).location()).endsWith("/sign-in-setup");
    assertBad(token);
  }

  @Test
  void someoneWhoIsSignedInIsSentHomeAndTheLinkIsKept() {
    var alice = given.member("alice");
    String token = given.adminRecoveryLink(alice);
    var browser = signIn(alice);

    assertThat(browser.get("/admin-recovery?token=" + token).location()).endsWith("/");
    assertThat(use(browser, token).location()).endsWith("/");

    assertThat(isSignedIn(browser)).isTrue();
    assertThat(isValid(browser(), token)).isTrue();
  }

  @Test
  void expiredLinksAreRemovedByTheJob() {
    Person alice = given.member("alice");
    given.adminRecoveryLink(alice);
    given.adminRecoveryLink(given.member("bruno"));
    db.update(
        "UPDATE g_password_reset SET created_at=now()-INTERVAL '16 minutes' WHERE user_id=?",
        alice.uuid());

    jobs.removeExpiredLinks();

    assertThat(db.queryForObject("SELECT count(*) FROM g_password_reset", Integer.class)).isOne();
  }

  @Test
  void anotherSiteCannotUseTheLink() {
    var alice = given.member("alice");
    String token = given.adminRecoveryLink(alice);
    var browser = browser();
    browser.csrf();
    var withoutCsrfToken =
        browser
            .request("/admin-recovery")
            .header("Content-Type", "application/x-www-form-urlencoded")
            .POST(BodyPublishers.ofString("token=" + token))
            .build();

    assertThat(browser.send(withoutCsrfToken).status()).isEqualTo(403);

    assertThat(isValid(browser(), token)).isTrue();
  }

  private void assertBad(String token) {
    var browser = browser();
    assertThat(isValid(browser, token)).isFalse();
    var page = use(browser, token);
    assertThat(page.status()).isEqualTo(200);
    assertThat(page.location()).isNull();
    assertThat(refused(new SetupPage(browser)::show).location()).startsWith("/login?");
  }

  private static boolean isValid(Browser browser, String token) {
    return browser
        .rpc(AdminRecoveryServiceRpc.class)
        .getAdminRecovery(GetAdminRecoveryRequest.newBuilder().setToken(token).build())
        .getValid();
  }

  private static Page use(Browser browser, String token) {
    return browser.post("/admin-recovery", "token", token);
  }

  private Page useMailed(String token) {
    return browser().post("/forgot-password/finalize/passkey", "token", token);
  }
}
