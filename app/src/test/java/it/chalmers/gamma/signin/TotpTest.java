package it.chalmers.gamma.signin;

import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.testing.Browser;
import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.Test;

class TotpTest extends SignInTest {

  private static final String WRONG = "not it";
  private static final String NEW_SECRET = "KRSXG5CTMVRXEZLUKRSXG5CTMVRXEZLU";

  @Test
  void theCodeOfTheAppFinishesTheSignIn() {
    var alice = memberWithTotp("alice");
    var browser = withPassword(alice);

    assertThat(path(browser.get("/"))).isEqualTo("/login/totp");
    assertThat(browser.get("/login/totp").status()).isEqualTo(200);
    var answer = enterTotp(browser, totp(TOTP_SECRET));

    assertThat(path(answer)).isEqualTo("/");
    assertThat(browser.session().getUser().getCid()).isEqualTo("alice");
    assertThat(mailTo(alice.email())).isEmpty();
  }

  @Test
  void theCodeMayBeTypedInGroups() {
    var browser = withPassword(memberWithTotp("alice"));
    String code = totp(TOTP_SECRET);

    enterTotp(browser, " " + code.substring(0, 3) + " " + code.substring(3) + " ");

    assertThat(isSignedIn(browser)).isTrue();
  }

  @Test
  void aWrongCodeDoesNotSignIn() {
    var browser = withPassword(memberWithTotp("alice"));

    var wrong = enterTotp(browser, WRONG);
    var tooOld = enterTotp(browser, totp(TOTP_SECRET, Instant.now().minusSeconds(90)));

    assertThat(path(wrong)).isEqualTo("/login/totp?error");
    assertThat(path(tooOld)).isEqualTo("/login/totp?error");
    assertThat(isSignedIn(browser)).isFalse();
  }

  @Test
  void aCodeWorksOnce() {
    var alice = memberWithTotp("alice");
    String code = totp(TOTP_SECRET);
    enterTotp(withPassword(alice), code);
    var other = withPassword(alice);

    var again = enterTotp(other, code);

    assertThat(path(again)).isEqualTo("/login/totp?error");
    assertThat(isSignedIn(other)).isFalse();
    assertThat(throttle("totp:" + alice.id())).isEqualTo("1");
  }

  @Test
  void twoSignInsAtOnceCanNotShareACode() throws Exception {
    var alice = memberWithTotp("alice");
    var one = withPassword(alice);
    var other = withPassword(alice);
    one.csrf();
    other.csrf();
    String code = totp(TOTP_SECRET);

    try (var lock = hold("SELECT 1 FROM g_user_totp FOR UPDATE")) {
      var first = inBackground(() -> enterTotp(one, code));
      var second = inBackground(() -> enterTotp(other, code));
      lock.awaitWaiters(2);
      lock.commit();
      first.answer();
      second.answer();
    }

    assertThat(isSignedIn(one)).isNotEqualTo(isSignedIn(other));
  }

  @Test
  void aCodeByEmailDoesNotReplaceTheOneOfTheApp() {
    var browser = signIn(memberWithTotp("alice"), Duration.ZERO, Factor.PASSWORD, Factor.EMAIL);

    assertThat(isSignedIn(browser)).isFalse();
    assertThat(path(browser.get("/"))).isEqualTo("/login/totp");
  }

  @Test
  void someoneSignedInStaysSoWhenTheAppIsRemoved() {
    var alice = memberWithTotp("alice");
    var browser = signIn(alice);

    db.update("DELETE FROM g_user_totp WHERE user_id=?", alice.uuid());

    assertThat(isSignedIn(browser)).isTrue();
    assertThat(browser.get("/").status()).isEqualTo(200);
  }

  @Test
  void correctCodesDoNotCountTowardsTheLimit() {
    var alice = memberWithTotp("alice");
    var browser = withPassword(alice);
    for (int i = 0; i < 9; i++) enterTotp(browser, WRONG);

    for (int i = 0; i < 12; i++) {
      assertThat(path(enterTotp(browser, totp(TOTP_SECRET)))).isEqualTo("/");
      forgetUsedTotpCodes(alice);
    }

    assertThat(throttle("totp:" + alice.id())).isEqualTo("9");
    assertThat(mailTo(alice.email())).isEmpty();
  }

  @Test
  void theTenthWrongCodeTellsTheOwnerAndStopsAllCodes() {
    var alice = memberWithTotp("alice");
    var browser = withPassword(alice);
    for (int i = 0; i < 9; i++) enterTotp(browser, WRONG);
    assertThat(mailTo(alice.email())).isEmpty();

    assertThat(path(enterTotp(browser, WRONG))).isEqualTo("/login/totp?error");
    assertThat(path(enterTotp(browser, WRONG))).isEqualTo("/login/totp?too-many-codes");
    String code = totp(TOTP_SECRET);
    assertThat(path(enterTotp(browser, code))).isEqualTo("/login/totp?too-many-codes");

    assertThat(isSignedIn(browser)).isFalse();
    assertThat(throttle("totp:" + alice.id())).isEqualTo("10");
    var mail = mailTo(alice.email());
    assertThat(mail).hasSize(1);
    assertThat(mail.getFirst().subject())
        .isEqualTo("Someone may know your password at the IT division of Chalmers");
    assertThat(mail.getFirst().body())
        .startsWith(
            "Too many wrong authenticator app codes were entered after signing in to the account"
                + " alice with its password.");
    redis.delete("throttle:totp:" + alice.id());
    assertThat(path(enterTotp(browser, code))).isEqualTo("/");
  }

  @Test
  void aCodeWithoutAPasswordFirstIsWrong() {
    memberWithTotp("alice");

    assertThat(path(enterTotp(browser(), totp(TOTP_SECRET)))).isEqualTo("/login/totp?error");
  }

  @Test
  void onlyAPasswordThatNeedsTheAppOpensThePage() {
    var admin = given.admin("adam");
    totp(admin, TOTP_SECRET);
    var member = given.member("mona");
    var passwordless = memberWithTotp("paul");
    passwordless(passwordless);

    for (var browser : new Browser[] {withPassword(member), signIn(admin), signIn(passwordless)}) {
      assertThat(path(browser.get("/login/totp"))).isEqualTo("/");
    }
  }

  @Test
  void anAccountWithoutAnAppHasNoRightCode() {
    var alice = given.member("alice");
    var browser = withPassword(alice);

    assertThat(path(enterTotp(browser, totp(TOTP_SECRET)))).isEqualTo("/login/totp?error");
    assertThat(throttle("totp:" + alice.id())).isNull();
  }

  @Test
  void aCodeOfAnAppThatIsReplacedMeanwhileIsWrong() throws Exception {
    var alice = memberWithTotp("alice");
    var browser = withPassword(alice);
    browser.csrf();

    try (var lock = hold("SELECT 1 FROM g_user_totp WHERE user_id=? FOR UPDATE", alice.uuid())) {
      var answer = inBackground(() -> enterTotp(browser, totp(TOTP_SECRET)));
      lock.awaitWaiter();
      lock.db()
          .update(
              "UPDATE g_user_totp SET secret=? WHERE user_id=?",
              secrets().encryptedTotp(alice, NEW_SECRET),
              alice.uuid());
      lock.commit();
      assertThat(path(answer.answer())).isEqualTo("/login/totp?error");
    }

    assertThat(isSignedIn(browser)).isFalse();
    assertThat(path(enterTotp(browser, totp(NEW_SECRET)))).isEqualTo("/");
  }

  @Test
  void aCodeThatIsCheckedWhileTheSessionsAreRevokedDoesNotSignIn() throws Exception {
    var alice = memberWithTotp("alice");
    var browser = withPassword(alice);
    browser.csrf();

    try (var lock = hold("SELECT 1 FROM g_user_totp WHERE user_id=? FOR UPDATE", alice.uuid())) {
      var answer = inBackground(() -> enterTotp(browser, totp(TOTP_SECRET)));
      lock.awaitWaiter();
      lock.db()
          .update(
              "UPDATE g_user SET sessions_revoked_at=clock_timestamp() WHERE user_id=?",
              alice.uuid());
      lock.commit();
      assertThat(path(answer.answer())).isEqualTo("/");
    }

    assertThat(isSignedIn(browser)).isFalse();
    enterPassword(browser, alice);
    assertThat(isSignedIn(browser)).isFalse();
    assertThat(path(browser.get("/"))).isEqualTo("/login/totp");
  }

  @Test
  void aCodeCountsFromWhenItsCheckBegan() throws Exception {
    var alice = memberWithTotp("alice");
    var browser = withPassword(alice);
    browser.csrf();
    Instant checking;

    try (var lock = hold("SELECT 1 FROM g_user_totp WHERE user_id=? FOR UPDATE", alice.uuid())) {
      var answer = inBackground(() -> enterTotp(browser, totp(TOTP_SECRET)));
      lock.awaitWaiter();
      checking = Instant.now();
      lock.commit();
      answer.answer();
    }

    assertThat(stored(browser).shownAt("FACTOR_TOTP")).isBefore(checking);
  }

  @Test
  void lockingTheAccountEndsTheSignIn() {
    var alice = memberWithTotp("alice");
    var browser = withPassword(alice);

    lock(alice);

    assertThat(path(enterTotp(browser, totp(TOTP_SECRET)))).isEqualTo("/login/totp?error");
    assertThat(path(browser.get("/login/totp"))).isEqualTo("/login");
  }

  @Test
  void revokingTheSessionsEndsTheSignIn() {
    var alice = memberWithTotp("alice");
    var browser = withPassword(alice);

    revokeSessions(alice);

    assertThat(path(enterTotp(browser, totp(TOTP_SECRET)))).isEqualTo("/login/totp?error");
    assertThat(path(browser.get("/login/totp"))).isEqualTo("/login");
  }
}
