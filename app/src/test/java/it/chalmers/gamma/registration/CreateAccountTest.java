package it.chalmers.gamma.registration;

import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.rpc.v1.CreateAccountRequest;
import it.chalmers.gamma.rpc.v1.GetSignInSetupRequest;
import it.chalmers.gamma.rpc.v1.SignInSetupReason;
import it.chalmers.gamma.rpc.v1.SignInSetupServiceRpc;
import it.chalmers.gamma.testing.PasskeyDevice;
import java.time.Year;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

class CreateAccountTest extends RegistrationSteps {

  @Test
  void theAccountGetsTheInvitedCidTheConfirmedAddressAndWhatWasTyped() {
    String token = given.activationLink("newbie");
    var browser = confirmed(token, "New.Person@Example.org");

    var answer = create(browser, details(token));

    assertThat(answer.getLocation()).isEqualTo("/login?account-created");
    assertThat(
            db.queryForMap(
                """
                SELECT cid,nick,first_name,last_name,email,language,acceptance_year,locked,email_recovery
                FROM g_user
                """))
        .isEqualTo(
            Map.of(
                "cid", "newbie",
                "nick", "Newbie",
                "first_name", "New",
                "last_name", "Person",
                "email", "New.Person@Example.org",
                "language", "SV",
                "acceptance_year", 2020,
                "locked", false,
                "email_recovery", true));
    assertThat(passwordWorks("newbie", PASSWORD)).isTrue();
    assertThat(passwordWorks("NEW.person@example.ORG", PASSWORD)).isTrue();
    assertThat(browser.session().hasUser()).isFalse();
  }

  @Test
  void theLinkAndTheRegistrationAreUsedUp() {
    String token = given.activationLink("newbie");
    var browser = confirmed(token, EMAIL);
    create(browser, details(token));

    assertThat(create(browser, details(token)).hasBadLink()).isTrue();
    assertThat(open(browser(), token).hasBadLink()).isTrue();
    assertThat(confirmationStep(browser).getLocation()).isEqualTo("/activate-cid");
    assertThat(pendingRegistrations()).isZero();
    assertThat(count("g_allow_list")).isZero();
    assertThat(count("g_user_activation")).isZero();
    assertThat(count("g_user")).isEqualTo(1);
  }

  @Test
  void undeliveredMailAboutTheRegistrationIsWithdrawn() {
    String token = inviteWithUndeliveredMail("newbie");
    var browser = confirmed(token, EMAIL);
    inviteWithUndeliveredMail("other");
    assertThat(waitingMail()).isEqualTo(3);

    create(browser, details(token));

    assertThat(mailTo(EMAIL)).isEmpty();
    assertThat(mailTo("newbie@chalmers.se")).isEmpty();
    assertThat(mailTo("other@chalmers.se")).hasSize(1);
  }

  @Test
  void aRememberedBrowserIsNotAskedForACodeByEmail() {
    String token = given.activationLink("newbie");
    var browser = confirmed(token, EMAIL);

    create(browser, details(token).setRemember(true));

    browser.enterPassword("newbie", PASSWORD);
    browser.get("/login/email");
    assertThat(browser.session().getUser().getCid()).isEqualTo("newbie");
  }

  @Test
  void aBrowserThatIsNotRememberedIsAskedForACodeByEmail() {
    String token = given.activationLink("newbie");
    var browser = confirmed(token, EMAIL);

    create(browser, details(token));

    browser.enterPassword("newbie", PASSWORD);
    browser.get("/login/email");
    assertThat(browser.session().hasUser()).isFalse();
    assertThat(lastMailTo(EMAIL).subject())
        .isEqualTo("Your sign-in code for the IT division of Chalmers");
  }

  @Test
  void anAccountWithAPasskeyHasNoPasswordAndGoesOnToSetItUp() {
    String token = given.activationLink("newbie");
    var browser = confirmed(token, EMAIL);
    String session = browser.sessionId();

    var answer =
        create(
            browser,
            details(token).setSignInMethod("passkey").setPassword("x").setConfirmPassword(""));

    assertThat(answer.getLocation()).isEqualTo("/sign-in-setup");
    assertThat(browser.sessionId()).isNotEqualTo(session);
    assertThat(count("g_user WHERE cid='newbie' AND password IS NULL")).isEqualTo(1);
    var setup =
        browser
            .rpc(SignInSetupServiceRpc.class)
            .getSignInSetup(GetSignInSetupRequest.getDefaultInstance());
    assertThat(setup.getReason()).isEqualTo(SignInSetupReason.SIGN_IN_SETUP_REASON_NEW_ACCOUNT);
    assertThat(setup.getCid()).isEqualTo("newbie");
    assertThat(setup.getDone()).isFalse();
    assertThat(setup.getCanAddPasskey()).isTrue();
    var phone = new PasskeyDevice();
    assertThat(phone.register(browser, "Phone").status()).isEqualTo(200);
    var signedIn = browser();
    phone.signIn(signedIn);
    assertThat(signedIn.session().getUser().getCid()).isEqualTo("newbie");
  }

  @Test
  void noAccountIsCreatedBeforeTheAddressIsConfirmed() {
    String token = given.activationLink("newbie");
    var browser = browser();
    giveEmail(browser, token, EMAIL);

    assertThat(create(browser, details(token)).getLocation()).isEqualTo("/register/confirm-email");
    confirm(browser, not(currentCode()));
    assertThat(create(browser, details(token)).getLocation()).isEqualTo("/register/confirm-email");

    assertThat(count("g_user")).isZero();
    confirm(browser, currentCode());
    assertThat(open(browser, token).hasDetails()).isTrue();
  }

  @Test
  void allMistakesAreShownAtTheirFieldsAndCanBeCorrected() {
    String token = given.activationLink("newbie");
    var browser = confirmed(token, EMAIL);

    var refused =
        refused(() ->
            create(
                browser,
                CreateAccountRequest.newBuilder()
                    .setToken(token)
                    .setSignInMethod("password")
                    .setPassword("short")
                    .setLastName("<b>")
                    .setFirstName("x".repeat(51))
                    .setAcceptanceYear(2000)));

    assertThat(refused.code()).isEqualTo("invalid_argument");
    assertThat(refused.fields())
        .containsOnly(
            Map.entry("nick", "Cannot be empty"),
            Map.entry("firstName", "Must be between 1 and 50"),
            Map.entry("lastName", "Cannot have illegal html characters"),
            Map.entry("acceptanceYear", "Acceptance year must be between 2001 and current year"),
            Map.entry("language", "Choose Swedish or English"),
            Map.entry("password", "Must be at least 12"),
            Map.entry("confirmPassword", "Cannot be empty"));
    assertThat(count("g_user")).isZero();
    assertThat(create(browser, details(token)).getLocation()).isEqualTo("/login?account-created");
  }

  @Test
  void aYearInTheFutureAndAnUnknownLanguageAreRefused() {
    String token = given.activationLink("newbie");
    var browser = confirmed(token, EMAIL);
    int nextYear = Year.now().getValue() + 1;

    var year = refused(() -> create(browser, details(token).setAcceptanceYear(nextYear)));
    assertThat(year.fields()).containsOnlyKeys("acceptanceYear");
    for (String language : new String[] {"", "DE", "en", "SV "}) {
      var refused = refused(() -> create(browser, details(token).setLanguage(language)));
      assertThat(refused.fields()).containsOnlyKeys("language");
    }

    create(browser, details(token).setAcceptanceYear(nextYear - 1).setLanguage("EN"));
    assertThat(count("g_user WHERE language='EN'")).isEqualTo(1);
  }

  @Test
  void thePasswordMustBeTypedTwiceTheSameAndTheAgreementAccepted() {
    String token = given.activationLink("newbie");
    var browser = confirmed(token, EMAIL);

    var differs = refused(() -> create(browser, details(token).setConfirmPassword(PASSWORD + "x")));
    var notAccepted = refused(() -> create(browser, details(token).setAcceptUserAgreement(false)));

    assertThat(differs.code()).isEqualTo("failed_precondition");
    assertThat(differs.text()).isEqualTo("Password not confirmed");
    assertThat(notAccepted.code()).isEqualTo("failed_precondition");
    assertThat(notAccepted.text()).isEqualTo("Must accept user agreement");
    assertThat(count("g_user")).isZero();
    assertThat(open(browser, token).hasDetails()).isTrue();
  }

  /** An address that was confirmed for one invitation is not used for another. */
  @Test
  void aConfirmedEmailCannotBeReusedWithAnotherRegistrationLink() {
    String token = given.activationLink("newbie");
    String other = given.activationLink("other");
    var browser = confirmed(token, EMAIL);

    assertThat(create(browser, details(other)).hasBadLink()).isTrue();

    assertThat(count("g_user")).isZero();
    assertThat(pendingRegistrations()).isZero();
    assertThat(waitingMail()).isZero();
    assertThat(confirmationStep(browser).getLocation()).isEqualTo("/activate-cid");
    assertThat(open(browser(), token).hasEmail()).isTrue();
    assertThat(open(browser(), other).hasEmail()).isTrue();
  }

  @Test
  void anotherBrowserCannotFinishTheRegistration() {
    String token = given.activationLink("newbie");
    var browser = confirmed(token, EMAIL);

    assertThat(create(browser(), details(token)).hasBadLink()).isTrue();

    assertThat(count("g_user")).isZero();
    assertThat(create(browser, details(token)).getLocation()).isEqualTo("/login?account-created");
  }

  @Test
  void anExpiredLinkCreatesNoAccountAndForgetsTheAddress() {
    String token = given.activationLink("newbie");
    var browser = confirmed(token, EMAIL);
    db.update("UPDATE g_user_activation SET created_at=now()-interval '16 minutes'");

    assertThat(create(browser, details(token)).hasBadLink()).isTrue();

    assertThat(count("g_user")).isZero();
    assertThat(pendingRegistrations()).isZero();
  }

  @Test
  void anAddressThatSomeoneElseTookMeanwhileKeepsTheLink() {
    String token = given.activationLink("newbie");
    var browser = confirmed(token, "ALICE@example.org");
    given.member("alice");

    assertThat(create(browser, details(token)).hasEmailTaken()).isTrue();

    assertThat(count("g_user")).isEqualTo(1);
    assertThat(confirmationStep(browser).getLocation()).isEqualTo("/activate-cid");
    confirmEmail(browser, token, EMAIL);
    create(browser, details(token));
    assertThat(count("g_user")).isEqualTo(2);
  }

  @Test
  void aCidThatGotAnAccountMeanwhileIsAnsweredLikeATakenAddress() {
    String token = given.activationLink("newbie");
    var browser = confirmed(token, EMAIL);
    given.member("newbie");

    assertThat(create(browser, details(token)).hasEmailTaken()).isTrue();

    assertThat(count("g_user")).isEqualTo(1);
    assertThat(open(browser(), token).hasEmail()).isTrue();
  }

  @Test
  void nothingIsSavedWhenOneStepFailsAndTheSameFormWorksLater() {
    String token = inviteWithUndeliveredMail("newbie");
    var browser = confirmed(token, EMAIL);

    try (var _ = failing("DELETE ON g_notification_outbox")) {
      var refused = refused(() -> create(browser, details(token)));
      assertThat(refused.code()).isEqualTo("internal");
      assertThat(refused.text()).isEqualTo("Something went wrong. Try again.");
    }

    assertThat(count("g_user")).isZero();
    assertThat(count("g_allow_list")).isEqualTo(1);
    assertThat(waitingMail()).isEqualTo(2);
    assertThat(open(browser, token).hasDetails()).isTrue();
    assertThat(create(browser, details(token)).getLocation()).isEqualTo("/login?account-created");
    assertThat(waitingMail()).isZero();
  }

  @Test
  @ExtendWith(OutputCaptureExtension.class)
  void theLogTellsNoSecretsOfARegistration(CapturedOutput log) {
    mailServer.breakDown();
    String token = inviteWithUndeliveredMail("newbie");
    var browser = browser();
    giveEmail(browser, token, EMAIL);
    String code = currentCode();
    jobs.deliverMail();
    confirm(browser, not(code));
    confirm(browser, code);
    try (var _ = failing("DELETE ON g_notification_outbox")) {
      refused(() -> create(browser, details(token)));
    }

    assertThat(log).contains("broken by a test");
    assertThat(log).doesNotContain(token, EMAIL, PASSWORD);
    assertThat(log.toString()).doesNotContainPattern("\\b" + code + "\\b");
  }

  @Test
  void aRegistrationLeftBehindInRedisCreatesNoSecondAccount() {
    String token = given.activationLink("newbie");
    var browser = confirmed(token, EMAIL);
    var before = new HashMap<String, byte[]>();
    redis.keys("*").forEach(key -> before.put(key, redis.dump(key)));
    create(browser, details(token));
    before.forEach((key, value) -> redis.restore(key, value, 0, TimeUnit.MILLISECONDS, true));
    assertThat(pendingRegistrations()).isEqualTo(1);

    assertThat(create(browser, details(token)).hasBadLink()).isTrue();

    assertThat(count("g_user")).isEqualTo(1);
    assertThat(pendingRegistrations()).isZero();
  }
}
