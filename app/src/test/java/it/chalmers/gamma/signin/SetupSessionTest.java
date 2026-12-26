package it.chalmers.gamma.signin;

import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.rpc.v1.ConfirmRegistrationEmailRequest;
import it.chalmers.gamma.rpc.v1.ConfirmSignInSetupRecoveryKeyRequest;
import it.chalmers.gamma.rpc.v1.CreateAccountRequest;
import it.chalmers.gamma.rpc.v1.CreateSignInSetupRecoveryKeyRequest;
import it.chalmers.gamma.rpc.v1.GetSignInSetupRecoveryKeyRequest;
import it.chalmers.gamma.rpc.v1.GetSignInSetupRequest;
import it.chalmers.gamma.rpc.v1.RegistrationServiceRpc;
import it.chalmers.gamma.rpc.v1.SetSignInSetupPasswordRequest;
import it.chalmers.gamma.rpc.v1.SignInSetupReason;
import it.chalmers.gamma.rpc.v1.SignInSetupServiceRpc;
import it.chalmers.gamma.rpc.v1.StartRegistrationRequest;
import it.chalmers.gamma.testing.Browser;
import it.chalmers.gamma.testing.PasskeyDevice;
import it.chalmers.gamma.testing.Person;
import java.time.Duration;
import java.util.function.BiConsumer;
import java.util.function.Function;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

/** The session of someone without a way to sign in, who may only choose a new one. */
class SetupSessionTest extends SignInTest {

  private static final Duration TOO_LONG = Duration.ofMinutes(15).plusSeconds(1);

  /** What ends a setup before it is done. */
  enum End {
    EXPIRED((test, setup) -> test.stored(setup.browser()).makeOlder(TOO_LONG)),
    LOCKED((test, setup) -> test.lock(setup.person())),
    REVOKED((test, setup) -> test.revokeSessions(setup.person())),
    ADMIN((test, setup) -> test.given.adminRights(setup.person()));

    private final BiConsumer<SetupSessionTest, Setup> happen;

    End(BiConsumer<SetupSessionTest, Setup> happen) {
      this.happen = happen;
    }
  }

  /** Everything that leads to a setup. */
  enum Start {
    ADMIN_RECOVERY(SetupSessionTest::byAdmin),
    EMAIL(SetupSessionTest::byEmail),
    RECOVERY_KEY(SetupSessionTest::byRecoveryKey),
    NEW_ACCOUNT(SetupSessionTest::byRegistration);

    private final Function<SetupSessionTest, Browser> begin;

    Start(Function<SetupSessionTest, Browser> begin) {
      this.begin = begin;
    }
  }

  private record Setup(Person person, Browser browser) {}

  @ParameterizedTest
  @EnumSource
  void aSetupThatEndedDoesNotStandInTheWayOfANewLink(End end) {
    var setup = setup();
    end.happen.accept(this, setup);

    assertThat(setup.browser().get("/admin-recovery").status()).isEqualTo(200);

    assertThat(path(setup.browser().get("/sign-in-setup"))).isEqualTo("/login");
  }

  @ParameterizedTest
  @EnumSource
  void thePageOfASetupThatEndedSaysSo(End end) {
    var setup = setup();
    end.happen.accept(this, setup);

    assertThat(path(setup.browser().get("/sign-in-setup")))
        .isEqualTo("/login?sign-in-setup-expired");

    assertThat(setup.browser().get("/login?sign-in-setup-expired").status()).isEqualTo(200);
  }

  @ParameterizedTest
  @EnumSource
  void aCallOfASetupThatEndedChangesNothing(End end) {
    var setup = setup();
    end.happen.accept(this, setup);

    var refused = refused(() -> setPassword(setup.browser()));

    assertThat(refused.code()).isEqualTo("unauthenticated");
    assertThat(refused.location()).isEqualTo("/login?sign-in-setup-expired");
    assertThat(db.queryForObject("SELECT password IS NULL FROM g_user", Boolean.class)).isTrue();
  }

  @Test
  void aSetupLeadsEveryOtherPageBackToItself() {
    var browser = setup().browser();

    for (String page : new String[] {"/admin-recovery", "/", "/me/security", "/login/confirm"}) {
      assertThat(path(browser.get(page))).isEqualTo("/sign-in-setup");
    }
    assertThat(isSignedIn(browser)).isFalse();
    assertThat(browser.get("/sign-in-setup").status()).isEqualTo(200);
  }

  @ParameterizedTest
  @EnumSource
  void onePasskeyIsAdded(Start start) {
    var browser = start.begin.apply(this);
    assertThat(reason(browser)).isEqualTo("SIGN_IN_SETUP_REASON_" + start);
    var openEarlier = browser.postJson("/webauthn/register/options", "").body();
    var phone = new PasskeyDevice();

    assertThat(phone.register(browser, "Phone").body()).contains("\"success\":true");

    var second =
        browser.postJson(
            "/webauthn/register", new PasskeyDevice().registration(openEarlier, "Second"));
    assertThat(path(second)).isEqualTo("/sign-in-setup");
    assertThat(path(browser.postJson("/webauthn/register/options", "")))
        .isEqualTo("/sign-in-setup");
    assertThat(db.queryForObject("SELECT count(*) FROM user_credentials", Integer.class))
        .isEqualTo(1);
    var signedIn = browser();
    phone.signIn(signedIn);
    assertThat(isSignedIn(signedIn)).isTrue();
  }

  @Test
  void noPasskeyIsAddedWhenAnotherPageChoosesAPasswordMeanwhile() throws Exception {
    var browser = byRecoveryKey();
    var options = browser.postJson("/webauthn/register/options", "").body();
    String request = new PasskeyDevice().registration(options, "Second");

    try (var lock = hold("SELECT 1 FROM g_user FOR UPDATE")) {
      var answer = inBackground(() -> browser.postJson("/webauthn/register", request));
      lock.awaitWaiter();
      lock.db().update("UPDATE g_user SET password='{bcrypt}$2a$04$chosen.in.another.tab'");
      lock.commit();
      assertThat(answer.answer().status()).isEqualTo(500);
    }

    assertThat(db.queryForObject("SELECT count(*) FROM user_credentials", Integer.class)).isZero();
  }

  private Setup setup() {
    var alice = given.member("alice");
    var browser = browser();
    browser.post("/admin-recovery", "token", given.adminRecoveryLink(alice));
    assertThat(browser.get("/sign-in-setup").status()).isEqualTo(200);
    browser.csrf();
    return new Setup(alice, browser);
  }

  private Browser byAdmin() {
    var browser = setup().browser();
    var setup = browser.rpc(SignInSetupServiceRpc.class);
    setup.createSignInSetupRecoveryKey(CreateSignInSetupRecoveryKeyRequest.getDefaultInstance());
    String key =
        setup
            .getSignInSetupRecoveryKey(GetSignInSetupRecoveryKeyRequest.getDefaultInstance())
            .getRecoveryKey();
    setup.confirmSignInSetupRecoveryKey(
        ConfirmSignInSetupRecoveryKeyRequest.newBuilder().setRecoveryKey(key).build());
    return browser;
  }

  private Browser byRecoveryKey() {
    recoveryKey(given.member("alice"));
    var browser = browser();
    browser.post("/login/recovery", "username", "alice", "recoveryKey", RECOVERY_KEY);
    return browser;
  }

  private Browser byEmail() {
    var alice = given.member("alice");
    db.update(
        "INSERT INTO g_password_reset(token,user_id,created_at) VALUES(?,?,now())",
        sha256("reset-token"),
        alice.uuid());
    var browser = browser();
    browser.post("/forgot-password/finalize/passkey", "token", "reset-token");
    return browser;
  }

  private Browser byRegistration() {
    db.update("INSERT INTO g_allow_list(cid,created_at) VALUES('alice',now())");
    db.update(
        "INSERT INTO g_user_activation(cid,token,created_at) VALUES('alice',?,now())",
        sha256("activation-token"));
    var browser = browser();
    var registration = browser.rpc(RegistrationServiceRpc.class);
    registration.startRegistration(
        StartRegistrationRequest.newBuilder()
            .setToken("activation-token")
            .setEmail("alice@example.org")
            .build());
    registration.confirmRegistrationEmail(
        ConfirmRegistrationEmailRequest.newBuilder()
            .setCode(lastMailTo("alice@example.org").code())
            .build());
    registration.createAccount(
        CreateAccountRequest.newBuilder()
            .setToken("activation-token")
            .setSignInMethod("passkey")
            .setNick("Alice")
            .setFirstName("Alice")
            .setLastName("Person")
            .setAcceptanceYear(2020)
            .setLanguage("EN")
            .setAcceptUserAgreement(true)
            .build());
    return browser;
  }

  private static String reason(Browser browser) {
    SignInSetupReason reason =
        browser
            .rpc(SignInSetupServiceRpc.class)
            .getSignInSetup(GetSignInSetupRequest.getDefaultInstance())
            .getReason();
    return reason.name();
  }

  private static void setPassword(Browser browser) {
    browser
        .rpc(SignInSetupServiceRpc.class)
        .setSignInSetupPassword(
            SetSignInSetupPasswordRequest.newBuilder()
                .setNewPassword("another long password")
                .setConfirmPassword("another long password")
                .build());
  }
}
