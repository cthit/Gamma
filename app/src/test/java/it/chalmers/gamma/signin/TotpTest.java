package it.chalmers.gamma.signin;

import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.rpc.v1.ConfirmTotpRequest;
import it.chalmers.gamma.rpc.v1.GetTotpSetupRequest;
import it.chalmers.gamma.rpc.v1.SignInMethodsServiceRpc;
import it.chalmers.gamma.rpc.v1.StartTotpSetupRequest;
import it.chalmers.gamma.testing.Background;
import it.chalmers.gamma.testing.Browser;
import it.chalmers.gamma.testing.Given;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

class TotpTest extends SignInTest {

  private static final String WRONG = "not it";
  private static final String NEW_SECRET = "KRSXG5CTMVRXEZLUKRSXG5CTMVRXEZLU";

  @Test
  void theCodeOfTheAppFinishesTheSignIn() {
    var alice = memberWithTotp("alice");
    var browser = withPassword(alice);

    assertThat(browser.get("/").path()).isEqualTo("/login/totp");
    assertThat(browser.get("/login/totp").status()).isEqualTo(200);
    var answer = enterTotp(browser, totp(Given.TOTP_SECRET));

    assertThat(answer.path()).isEqualTo("/");
    assertThat(browser.session().getUser().getCid()).isEqualTo("alice");
    assertThat(mailTo(alice.email())).isEmpty();
  }

  @Test
  void theCodeMayBeTypedInGroups() {
    var browser = withPassword(memberWithTotp("alice"));
    String code = totp(Given.TOTP_SECRET);

    enterTotp(browser, " " + code.substring(0, 3) + " " + code.substring(3) + " ");

    assertThat(browser.isSignedIn()).isTrue();
  }

  @Test
  void aWrongCodeDoesNotSignIn() {
    var browser = withPassword(memberWithTotp("alice"));

    var wrong = enterTotp(browser, WRONG);
    var tooOld = enterTotp(browser, totp(Given.TOTP_SECRET, Instant.now().minusSeconds(90)));

    assertThat(wrong.path()).isEqualTo("/login/totp?error");
    assertThat(tooOld.path()).isEqualTo("/login/totp?error");
    assertThat(browser.isSignedIn()).isFalse();
  }

  @Test
  void aWrongCodeOrRecoveryKeyIsNotKeptInTheSession() {
    var browser = withPassword(memberWithTotp("alice"));

    browser.post("/login/recovery", "username", "alicia", "recoveryKey", Given.RECOVERY_KEY);
    enterTotp(browser, WRONG);

    assertThat(stored(browser).text()).doesNotContain(Given.RECOVERY_KEY).doesNotContain(WRONG);
  }

  @Test
  void aCodeWorksOnce() {
    var alice = memberWithTotp("alice");
    String code = totp(Given.TOTP_SECRET);
    enterTotp(withPassword(alice), code);
    var other = withPassword(alice);

    var again = enterTotp(other, code);

    assertThat(again.path()).isEqualTo("/login/totp?error");
    assertThat(other.isSignedIn()).isFalse();
    assertThat(throttle("totp:" + alice.id())).isEqualTo("1");
  }

  @Test
  void aCodeThatCouldNotBeCheckedIsNotAWrongOne() {
    var alice = memberWithTotp("alice");
    var browser = withPassword(alice);
    String code = totp(Given.TOTP_SECRET);

    try (var _ = failing("UPDATE ON g_user_totp")) {
      assertThat(enterTotp(browser, code).status()).isEqualTo(500);
    }

    assertThat(throttle("totp:" + alice.id())).isNull();
    assertThat(enterTotp(browser, code).path()).isEqualTo("/");
  }

  @Test
  void twoSignInsAtOnceCanNotShareACode() {
    var alice = memberWithTotp("alice");
    var one = withPassword(alice);
    var other = withPassword(alice);
    one.csrf();
    other.csrf();
    String code = totp(Given.TOTP_SECRET);

    var calls =
        hold("SELECT 1 FROM g_user_totp FOR UPDATE")
            .inOrder(() -> enterTotp(one, code), () -> enterTotp(other, code));

    calls.forEach(Background::answer);
    assertThat(one.isSignedIn()).isNotEqualTo(other.isSignedIn());
  }

  @Test
  void aCodeByEmailDoesNotReplaceTheOneOfTheApp() {
    var browser = signIn(memberWithTotp("alice"), Duration.ZERO, Factor.PASSWORD, Factor.EMAIL);

    assertThat(browser.isSignedIn()).isFalse();
    assertThat(browser.get("/").path()).isEqualTo("/login/totp");
  }

  @Test
  void someoneSignedInStaysSoWhenTheAppIsRemoved() {
    var alice = memberWithTotp("alice");
    var browser = signIn(alice);

    db.update("DELETE FROM g_user_totp WHERE user_id=?", alice.uuid());

    assertThat(browser.isSignedIn()).isTrue();
    assertThat(browser.get("/").status()).isEqualTo(200);
  }

  @Test
  void correctCodesDoNotCountTowardsTheLimit() {
    var alice = memberWithTotp("alice");
    var browser = withPassword(alice);
    for (int i = 0; i < 9; i++) enterTotp(browser, WRONG);

    for (int i = 0; i < 12; i++) {
      assertThat(enterTotp(browser, totp(Given.TOTP_SECRET)).path()).isEqualTo("/");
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

    assertThat(enterTotp(browser, WRONG).path()).isEqualTo("/login/totp?error");
    assertThat(enterTotp(browser, WRONG).path()).isEqualTo("/login/totp?too-many-codes");
    String code = totp(Given.TOTP_SECRET);
    assertThat(enterTotp(browser, code).path()).isEqualTo("/login/totp?too-many-codes");

    assertThat(browser.isSignedIn()).isFalse();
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
    assertThat(enterTotp(browser, code).path()).isEqualTo("/");
  }

  @Test
  void aCodeWithoutAPasswordFirstIsWrong() {
    memberWithTotp("alice");

    assertThat(enterTotp(browser(), totp(Given.TOTP_SECRET)).path()).isEqualTo("/login/totp?error");
  }

  @Test
  void onlyAPasswordThatNeedsTheAppOpensThePage() {
    var admin = given.admin("adam");
    given.authenticatorApp(admin, Given.TOTP_SECRET);
    var member = given.member("mona");
    var passwordless = memberWithTotp("paul");
    passwordless(passwordless);

    for (var browser : new Browser[] {withPassword(member), signIn(admin), signIn(passwordless)}) {
      assertThat(browser.get("/login/totp").path()).isEqualTo("/");
    }
  }

  @Test
  void anAccountWithoutAnAppHasNoRightCode() {
    var alice = given.member("alice");
    var browser = withPassword(alice);

    assertThat(enterTotp(browser, totp(Given.TOTP_SECRET)).path()).isEqualTo("/login/totp?error");
    assertThat(throttle("totp:" + alice.id())).isNull();
  }

  @Test
  void aCodeOfAnAppThatIsReplacedMeanwhileIsWrong() {
    var alice = memberWithTotp("alice");
    var browser = withPassword(alice);
    browser.csrf();

    var answer =
        hold("SELECT 1 FROM g_user_totp WHERE user_id=? FOR UPDATE", alice.uuid())
            .during(
                () -> enterTotp(browser, totp(Given.TOTP_SECRET)),
                other -> new Given(other).authenticatorApp(alice, NEW_SECRET));

    assertThat(answer.path()).isEqualTo("/login/totp?error");

    assertThat(browser.isSignedIn()).isFalse();
    assertThat(enterTotp(browser, totp(NEW_SECRET)).path()).isEqualTo("/");
  }

  @Test
  void aCodeThatIsCheckedWhileTheSessionsAreRevokedDoesNotSignIn() {
    var alice = memberWithTotp("alice");
    var browser = withPassword(alice);
    browser.csrf();

    var answer =
        hold("SELECT 1 FROM g_user_totp WHERE user_id=? FOR UPDATE", alice.uuid())
            .during(
                () -> enterTotp(browser, totp(Given.TOTP_SECRET)),
                other ->
                    other.update(
                        "UPDATE g_user SET sessions_revoked_at=clock_timestamp() WHERE user_id=?",
                        alice.uuid()));

    assertThat(answer.path()).isEqualTo("/");

    assertThat(browser.isSignedIn()).isFalse();
    enterPassword(browser, alice);
    assertThat(browser.isSignedIn()).isFalse();
    assertThat(browser.get("/").path()).isEqualTo("/login/totp");
  }

  @Test
  void aCodeCountsFromWhenItsCheckBegan() {
    var alice = memberWithTotp("alice");
    var browser = withPassword(alice);
    browser.csrf();
    var checking = new AtomicReference<Instant>();

    hold("SELECT 1 FROM g_user_totp WHERE user_id=? FOR UPDATE", alice.uuid())
        .during(
            () -> enterTotp(browser, totp(Given.TOTP_SECRET)),
            other -> checking.set(Instant.now()));

    assertThat(stored(browser).shownAt("FACTOR_TOTP")).isBefore(checking.get());
  }

  @Test
  void theCodeOfANewAppCountsFromWhenItsCheckBegan() {
    var alice = given.member("alice");
    given.recoveryKey(alice);
    var browser = signIn(alice);
    var methods = browser.rpc(SignInMethodsServiceRpc.class);
    methods.startTotpSetup(StartTotpSetupRequest.getDefaultInstance());
    String secret =
        methods.getTotpSetup(GetTotpSetupRequest.getDefaultInstance()).getSecret().replace(" ", "");
    var checking = new AtomicReference<Instant>();

    hold(alice)
        .during(
            () ->
                methods.confirmTotp(ConfirmTotpRequest.newBuilder().setCode(totp(secret)).build()),
            other -> checking.set(Instant.now()));

    assertThat(count("g_user_totp")).isOne();
    assertThat(stored(browser).shownAt("FACTOR_TOTP")).isBefore(checking.get());
  }

  @Test
  void lockingTheAccountEndsTheSignIn() {
    var alice = memberWithTotp("alice");
    var browser = withPassword(alice);

    given.locked(alice);

    assertThat(enterTotp(browser, totp(Given.TOTP_SECRET)).path()).isEqualTo("/login/totp?error");
    assertThat(browser.get("/login/totp").path()).isEqualTo("/login");
  }

  @Test
  void revokingTheSessionsEndsTheSignIn() {
    var alice = memberWithTotp("alice");
    var browser = withPassword(alice);

    revokeSessions(alice);

    assertThat(enterTotp(browser, totp(Given.TOTP_SECRET)).path()).isEqualTo("/login/totp?error");
    assertThat(browser.get("/login/totp").path()).isEqualTo("/login");
  }
}
