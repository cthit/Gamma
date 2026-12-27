package it.chalmers.gamma.signin.methods;

import static org.assertj.core.api.Assertions.assertThat;

import com.google.zxing.qrcode.decoder.Decoder;
import it.chalmers.gamma.rpc.v1.QrCode;
import it.chalmers.gamma.rpc.v1.RecoveryKeyPurpose;
import it.chalmers.gamma.testing.Browser;
import it.chalmers.gamma.testing.Given;
import it.chalmers.gamma.testing.PasskeyDevice;
import java.time.Duration;
import java.util.Map;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

class AuthenticatorAppTest extends SignInMethodsFixture {

  private static final String PAGE = "/me/security";
  private static final String APP = "/me/security/totp";
  private static final String RECOVERY_KEY = "/me/security/recovery-key";
  private static final String ENABLED = "/me/security?done=totp-enabled";
  private static final String UNAVAILABLE = "/me/security?error=totp-unavailable";

  @Test
  void theSecretIsShownInGroupsOfFourWithAQrCode() {
    var page = securityPage(given.member("alice"));

    assertThat(page.startApp()).isEqualTo(APP);

    var shown = page.showApp();
    assertThat(shown.getSecret()).matches("([A-Z2-7]{4} ){7}[A-Z2-7]{4}");
    assertThat(shown.getQrCode().getSize()).isPositive();
    assertThat(shown.getQrCode().getPath()).isNotEmpty();
    assertThat(page.showApp()).isEqualTo(shown);
  }

  @Test
  void nothingIsShownBeforeASetupIsStarted() {
    var page = securityPage(given.member("alice"));

    var shown = page.showApp();

    assertThat(shown.getLocation()).isEqualTo(PAGE);
    assertThat(shown.getSecret()).isEmpty();
    assertThat(shown.hasQrCode()).isFalse();
    assertThat(page.confirmApp("123456")).isEqualTo(PAGE);
  }

  @Test
  void startingAgainGivesAnotherSecret() {
    var alice = given.member("alice");
    given.recoveryKey(alice);
    var page = securityPage(alice);
    String first = page.newAppSecret();
    String second = page.newAppSecret();

    assertThat(second).isNotEqualTo(first);
    assertThat(refused(() -> page.confirmApp(totp(first))).fields()).containsKey("code");
    assertThat(page.confirmApp(totp(second))).isEqualTo(ENABLED);
  }

  @Test
  void aWrongCodeCanBeCorrected() {
    var alice = given.member("alice");
    given.recoveryKey(alice);
    var page = securityPage(alice);
    String secret = page.newAppSecret();

    var refused = refused(() -> page.confirmApp("not it"));

    assertThat(refused.fields())
        .isEqualTo(
            Map.of(
                "code",
                "That code wasn't right. Check that the app shows Gamma, wait for a new code and"
                    + " try again."));
    assertThat(stored(alice).app()).isNull();
    assertThat(page.confirmApp(totp(secret))).isEqualTo(ENABLED);
  }

  @Test
  void aCodeMayBeTypedWithSpaces() {
    var alice = given.member("alice");
    given.recoveryKey(alice);
    var page = securityPage(alice);

    String code = totp(page.newAppSecret());

    assertThat(page.confirmApp(code.substring(0, 3) + " " + code.substring(3) + " "))
        .isEqualTo(ENABLED);
  }

  @Test
  void theAppIsNotEnabledUntilARecoveryKeyIsSaved() {
    var alice = given.member("alice");
    var browser = signIn(alice);
    var page = new SecurityPage(browser);

    assertThat(page.confirmApp(totp(page.newAppSecret()))).isEqualTo(RECOVERY_KEY);
    assertThat(stored(alice).app()).isNull();
    var key = page.showRecoveryKey();
    assertThat(key.getPurpose()).isEqualTo(RecoveryKeyPurpose.RECOVERY_KEY_PURPOSE_ENABLE_TOTP);
    assertThat(stored(alice).recoveryKey()).isNull();

    assertThat(page.confirmRecoveryKey(key.getRecoveryKey())).isEqualTo(ENABLED);
    assertThat(stored(alice).app()).isNotNull();
    assertThat(browser.isSignedIn()).isTrue();
    assertThat(useRecoveryKey(browser(), "alice", key.getRecoveryKey()).location())
        .endsWith("/sign-in-setup");
  }

  @Test
  void withARecoveryKeyTheRightCodeIsEnough() {
    var alice = given.member("alice");
    given.recoveryKey(alice);
    var browser = signIn(alice);
    var page = new SecurityPage(browser);
    var key = stored(alice).recoveryKey();

    assertThat(page.confirmApp(totp(page.newAppSecret()))).isEqualTo(ENABLED);

    assertThat(page.show().getTotpEnabled()).isTrue();
    assertThat(stored(alice).recoveryKey()).isEqualTo(key);
    assertThat(page.showApp().getLocation()).isEqualTo(PAGE);
    assertThat(notices(alice)).containsExactly("Your authenticator app was set up or replaced.");
  }

  @Test
  void theSessionThatEnabledTheAppHasPassedItsStep() {
    var alice = given.member("alice");
    given.recoveryKey(alice);
    var browser = signIn(alice, Duration.ZERO, Factor.PASSWORD, Factor.EMAIL);
    var other = signIn(alice, Duration.ZERO, Factor.PASSWORD, Factor.EMAIL);

    enableApp(browser);

    assertThat(browser.isSignedIn()).isTrue();
    assertThat(refused(() -> new SecurityPage(other).show()).location()).startsWith("/login/totp?");
  }

  @Test
  void theNextSignInAsksForACodeThatWasNotUsedBefore() {
    var alice = given.member("alice");
    given.recoveryKey(alice);
    var page = securityPage(alice);
    String secret = page.newAppSecret();
    String code = totp(secret);
    page.confirmApp(code);
    var browser = browser();
    browser.enterPassword(alice.cid(), Given.PASSWORD);

    assertThat(enterCode(browser, code)).endsWith("/login/totp?error");
    assertThat(browser.isSignedIn()).isFalse();
    db.update("UPDATE g_user_totp SET last_used_time_step=0");
    assertThat(enterCode(browser, totp(secret))).doesNotContain("error");
    assertThat(browser.isSignedIn()).isTrue();
  }

  @Test
  void theSecretIsNotReadableInTheDatabase() {
    var alice = given.member("alice");
    given.recoveryKey(alice);

    String secret = enableApp(signIn(alice));

    assertThat(stored(alice).app()).startsWith("v1:").doesNotContain(secret.replace(" ", ""));
  }

  @Test
  void replacingTheAppSignsOutAndStopsTheOldCodes() {
    var alice = given.member("alice");
    given.recoveryKey(alice);
    String old = enableApp(signIn(alice));
    var browser = signIn(alice);

    var refused = refused(() -> enableApp(browser));

    assertSignedOut(refused, browser);
    assertThat(notices(alice)).hasSize(2);
    var next = browser();
    next.enterPassword(alice.cid(), Given.PASSWORD);
    db.update("UPDATE g_user_totp SET last_used_time_step=0");
    assertThat(enterCode(next, totp(old))).endsWith("/login/totp?error");
  }

  @Test
  void theCodeThatConfirmedAReplacementDoesNotSignIn() {
    var alice = given.member("alice");
    given.authenticatorApp(alice);
    given.recoveryKey(alice);
    var page = securityPage(alice);
    String code = totp(page.newAppSecret());
    refused(() -> page.confirmApp(code));
    var browser = browser();
    browser.enterPassword(alice.cid(), Given.PASSWORD);

    assertThat(enterCode(browser, code)).endsWith("/login/totp?error");

    assertThat(browser.isSignedIn()).isFalse();
  }

  @Test
  void cancellingForgetsTheSecretAndItsRecoveryKey() {
    var alice = given.member("alice");
    var page = securityPage(alice);
    String secret = page.newAppSecret();
    page.confirmApp(totp(secret));
    String key = page.showRecoveryKey().getRecoveryKey();

    assertThat(page.cancelApp()).isEqualTo(PAGE);

    assertThat(page.showApp().getLocation()).isEqualTo(PAGE);
    assertThat(page.confirmApp(totp(secret))).isEqualTo(PAGE);
    assertThat(page.showRecoveryKey().getLocation()).isEqualTo(PAGE);
    assertThat(page.confirmRecoveryKey(key)).isEqualTo(PAGE);
    assertThat(stored(alice).app()).isNull();
    assertThat(stored(alice).recoveryKey()).isNull();
  }

  @Test
  void cancellingLeavesARecoveryKeyThatWasStartedForSomethingElse() {
    var page = securityPage(given.member("alice"));
    page.startApp();
    page.startRecoveryKey();

    page.cancelApp();

    assertThat(page.showRecoveryKey().getPurpose())
        .isEqualTo(RecoveryKeyPurpose.RECOVERY_KEY_PURPOSE_REPLACE);
  }

  @Test
  void aSetupThatAnotherUserStartedInTheSameBrowserIsForgotten() {
    var alice = given.member("alice");
    var browser = signIn(alice);
    var page = new SecurityPage(browser);
    String secret = page.newAppSecret();
    var bruno = given.member("bruno");
    given.recoveryKey(bruno);
    given.passkey(bruno).signIn(browser);
    assertThat(browser.session().getUser().getCid()).isEqualTo("bruno");

    var shown = page.showApp();

    assertThat(shown.getLocation()).isEqualTo(PAGE);
    assertThat(shown.getSecret()).isEmpty();
    assertThat(page.confirmApp(totp(secret))).isEqualTo(PAGE);
    assertThat(stored(bruno).app()).isNull();
  }

  @Test
  void someoneWithoutAPasswordCannotStart() {
    var alice = passwordless("alice");
    given.passkey(alice);
    var page = securityPage(alice);

    assertThat(page.startApp()).isEqualTo(UNAVAILABLE);
    assertThat(page.showApp().getLocation()).isEqualTo(PAGE);
  }

  @Test
  void anAdminCannotStartEvenWithAPassword() {
    var page = securityPage(given.admin("alice"));

    assertThat(page.startApp()).isEqualTo(UNAVAILABLE);
    assertThat(page.showApp().getLocation()).isEqualTo(PAGE);
  }

  @Test
  void aStartedSetupIsDroppedWhenAPasskeyReplacedThePassword() {
    var alice = given.member("alice");
    given.recoveryKey(alice);
    var browser = signIn(alice);
    var page = new SecurityPage(browser);
    String secret = page.newAppSecret();
    var passkey = new PasskeyDevice();
    passkey.register(browser, "Laptop");
    passkey.signIn(browser);

    assertThat(page.confirmApp(totp(secret))).isEqualTo(UNAVAILABLE);

    assertThat(page.confirmApp(totp(secret))).isEqualTo(PAGE);
    assertThat(stored(alice).app()).isNull();
  }

  @Test
  void aStartedSetupIsDroppedWhenTheUserBecomesAnAdmin() {
    var alice = given.member("alice");
    given.passkey(alice);
    var browser = signIn(alice, Duration.ZERO, Factor.PASSKEY);
    var page = new SecurityPage(browser);
    page.startApp();
    given.adminRights(alice);

    assertThat(page.showApp().getLocation()).isEqualTo(UNAVAILABLE);
  }

  @Test
  void theRecoveryKeyOfASetupIsDroppedWhenTheUserBecomesAnAdmin() {
    var alice = given.member("alice");
    given.passkey(alice);
    var page = new SecurityPage(signIn(alice, Duration.ZERO, Factor.PASSKEY));
    page.confirmApp(totp(page.newAppSecret()));
    String key = page.showRecoveryKey().getRecoveryKey();
    given.adminRights(alice);

    assertThat(page.askForRecoveryKey()).isEqualTo(UNAVAILABLE);

    assertThat(page.confirmRecoveryKey(key)).isEqualTo(PAGE);
    assertThat(stored(alice).app()).isNull();
    assertThat(stored(alice).recoveryKey()).isNull();
  }

  @Test
  void theQrCodeHoldsWhatTheAppNeeds() throws Exception {
    var page = securityPage(given.member("alice"));
    String secret = page.newAppSecret().replace(" ", "");

    assertThat(scan(page.showApp().getQrCode()))
        .isEqualTo(
            "otpauth://totp/Gamma:alice?secret="
                + secret
                + "&issuer=Gamma&algorithm=SHA1&digits=6&period=30");
  }

  @Test
  void theCodeThatWasCheckedBeforeSavingARecoveryKeyIsUsedUp() {
    var alice = given.member("alice");
    var page = securityPage(alice);
    String code = totp(page.newAppSecret());
    page.confirmApp(code);
    page.confirmRecoveryKey(page.showRecoveryKey().getRecoveryKey());
    var browser = browser();
    browser.enterPassword(alice.cid(), Given.PASSWORD);

    assertThat(enterCode(browser, code)).endsWith("/login/totp?error");
  }

  @Test
  void startingASetupForgetsAStartedRecoveryKey() {
    var page = securityPage(given.member("alice"));
    page.startRecoveryKey();

    page.startApp();

    assertThat(page.showRecoveryKey().getLocation()).isEqualTo(PAGE);
  }

  private static String enableApp(Browser browser) {
    var page = new SecurityPage(browser);
    String secret = page.newAppSecret();
    assertThat(page.confirmApp(totp(secret))).isEqualTo(ENABLED);
    return secret;
  }

  private static String enterCode(Browser browser, String code) {
    return browser.post("/login/totp", "code", code).location();
  }

  private static String scan(QrCode code) throws Exception {
    int margin = 4;
    int size = code.getSize() - 2 * margin;
    var dark = new boolean[size][size];
    var squares = Pattern.compile("M(\\d+) (\\d+)h1v1h-1z").matcher(code.getPath());
    while (squares.find()) {
      dark[Integer.parseInt(squares.group(2)) - margin][
              Integer.parseInt(squares.group(1)) - margin] =
          true;
    }
    return new Decoder().decode(dark).getText();
  }
}
