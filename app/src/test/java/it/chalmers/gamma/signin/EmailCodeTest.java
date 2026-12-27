package it.chalmers.gamma.signin;

import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.rpc.v1.GetEmailCodeStepRequest;
import it.chalmers.gamma.rpc.v1.GetEmailCodeStepResponse;
import it.chalmers.gamma.rpc.v1.SignInStepServiceRpc;
import it.chalmers.gamma.testing.Browser;
import it.chalmers.gamma.testing.Person;
import java.time.Duration;
import org.junit.jupiter.api.Test;

class EmailCodeTest extends SignInTest {

  @Test
  void theMailedCodeFinishesTheSignIn() {
    var alice = given.member("alice");
    var browser = withPassword(alice);

    assertThat(browser.get("/login/email").status()).isEqualTo(200);
    var answer = enterEmailCode(browser, lastMailTo(alice.email()).code());

    assertThat(answer.path()).isEqualTo("/");
    assertThat(browser.session().getUser().getCid()).isEqualTo("alice");
    assertThat(mailTo(alice.email())).hasSize(1);
    var mail = lastMailTo(alice.email());
    assertThat(mail.subject()).isEqualTo("Your sign-in code for the IT division of Chalmers");
    assertThat(mail.body())
        .startsWith("Use this code to finish signing in to the account alice:")
        .contains("The code is valid for 10 minutes. Never share it with anyone.")
        .contains("If that wasn't you, someone knows your password.");
  }

  @Test
  void theCodeMayBeTypedWithSpaces() {
    var alice = given.member("alice");
    var browser = mailed(alice, "482913", Duration.ZERO);

    enterEmailCode(browser, " 482 913 ");

    assertThat(browser.isSignedIn()).isTrue();
  }

  @Test
  void aWrongCodeDoesNotSignIn() {
    var alice = given.member("alice");
    var browser = mailed(alice, "482913", Duration.ZERO);

    var answer = enterEmailCode(browser, "482914");

    assertThat(answer.path()).isEqualTo("/login/email?error");
    assertThat(browser.isSignedIn()).isFalse();
    assertThat(enterEmailCode(browser, "482913").path()).isEqualTo("/");
  }

  @Test
  void thePageSaysWhereTheCodeWasMailed() {
    var alice = given.member("alice");
    var browser = withPassword(alice);

    assertThat(step(browser).getSent()).isFalse();
    browser.get("/login/email");

    var step = step(browser);
    assertThat(step.getSent()).isTrue();
    assertThat(step.getMaskedEmail()).isEqualTo("a***e@example.org");
    assertThat(step.getTrustedDays()).isEqualTo(30);
  }

  @Test
  void anAddressOfTwoLettersIsNotShownWhole() {
    var alice = given.member("alice");
    db.update("UPDATE g_user SET email='ab@example.org' WHERE user_id=?", alice.uuid());

    assertThat(step(withPassword(alice)).getMaskedEmail()).isEqualTo("a***@example.org");
  }

  @Test
  void openingThePageAgainKeepsTheCode() {
    var alice = given.member("alice");
    var browser = withPassword(alice);

    browser.get("/login/email");
    browser.get("/login/email");

    assertThat(mailTo(alice.email())).hasSize(1);
    assertThat(throttle("sign-in-email-mail:" + alice.id())).isEqualTo("1");
    enterEmailCode(browser, lastMailTo(alice.email()).code());
    assertThat(browser.isSignedIn()).isTrue();
  }

  @Test
  void twoRequestsAtOnceMailOneCode() {
    var alice = given.member("alice");
    var browser = withPassword(alice);
    var sameSession = browser().setCookie("gamma", browser.cookie("gamma"));

    var calls =
        hold("LOCK TABLE g_notification_outbox")
            .inOrder(() -> browser.get("/login/email"), () -> sameSession.get("/login/email"));

    assertThat(calls).extracting(call -> call.answer().status()).containsExactly(200, 200);
    assertThat(redis.getExpire(redis.keys("issued-code:*").iterator().next()))
        .as("Seconds until another request gets another code")
        .isBetween(1L, 25L);
    assertThat(mailTo(alice.email())).hasSize(1);
    assertThat(throttle("sign-in-email-mail:" + alice.id())).isEqualTo("1");
    enterEmailCode(browser, lastMailTo(alice.email()).code());
    assertThat(browser.isSignedIn()).isTrue();
  }

  @Test
  void aCodeWorksOnlyInTheBrowserItWasMadeFor() {
    var alice = given.member("alice");
    var first = mailed(alice, "111111", Duration.ZERO);
    var second = mailed(alice, "222222", Duration.ZERO);

    assertThat(enterEmailCode(second, "111111").path()).isEqualTo("/login/email?error");
    assertThat(enterEmailCode(first, "111111").path()).isEqualTo("/");
    assertThat(enterEmailCode(second, "222222").path()).isEqualTo("/");
    assertThat(mailTo(alice.email())).hasSize(2);
  }

  @Test
  void aCodeOfTheLastPersonInTheBrowserIsNotTheNextPersons() {
    var alice = given.member("alice");
    var bruno = given.member("bruno");
    var browser = mailed(alice, "111111", Duration.ZERO);

    enterPassword(browser, bruno);

    assertThat(step(browser).getSent()).isFalse();
    assertThat(step(browser).getMaskedEmail()).isEqualTo("b***o@example.org");
    assertThat(enterEmailCode(browser, "111111").path()).isEqualTo("/login/email?expired");
    nextEmailCode(browser, bruno, "222222", Duration.ZERO);
    browser.get("/login/email");
    enterEmailCode(browser, "222222");
    assertThat(browser.session().getUser().getCid()).isEqualTo("bruno");
  }

  @Test
  void aCodeIsUsedOnce() {
    var alice = given.member("alice");
    var browser = mailed(alice, "482913", Duration.ZERO);
    enterEmailCode(browser, "482913");

    var again = enterEmailCode(browser, "482913");

    assertThat(again.path()).isEqualTo("/login/email?expired");
  }

  @Test
  void aCodeExpiresAfterTenMinutesAndANewOneIsMailed() {
    var alice = given.member("alice");
    var browser = mailed(alice, "482913", Duration.ofMinutes(9).plusSeconds(30));
    stored(browser).makeOlder(Duration.ofSeconds(30));
    forgetIssuedCodes();

    assertThat(enterEmailCode(browser, "482913").path()).isEqualTo("/login/email?expired");
    assertThat(step(browser).getSent()).isFalse();

    nextEmailCode(browser, alice, "555555", Duration.ZERO);
    browser.get("/login/email?expired");
    assertThat(lastMailTo(alice.email()).code()).isEqualTo("555555");
    assertThat(enterEmailCode(browser, "555555").path()).isEqualTo("/");
  }

  @Test
  void aCodeWithoutOneBeingMailedIsExpired() {
    var browser = withPassword(given.member("alice"));

    assertThat(enterEmailCode(browser, "482913").path()).isEqualTo("/login/email?expired");
  }

  @Test
  void aCodeWithoutAPasswordFirstIsWrong() {
    assertThat(enterEmailCode(browser(), "482913").path()).isEqualTo("/login/email?error");
  }

  @Test
  void aCodeToAnAddressTheAccountNoLongerHasDoesNotCount() {
    var alice = given.member("alice");
    var browser = mailed(alice, "482913", Duration.ZERO);

    db.update("UPDATE g_user SET email='new@example.org' WHERE user_id=?", alice.uuid());

    assertThat(enterEmailCode(browser, "482913").path()).isEqualTo("/login/email?expired");
    assertThat(step(browser).getSent()).isFalse();
    browser.get("/login/email");
    assertThat(enterEmailCode(browser, lastMailTo("new@example.org").code()).path()).isEqualTo("/");
  }

  @Test
  void anotherCodeCanBeAskedForAfterHalfAMinute() {
    var alice = given.member("alice");
    var browser = mailed(alice, "111111", Duration.ofSeconds(1));

    assertThat(browser.post("/login/email/resend").path()).isEqualTo("/login/email?wait");
    assertThat(mailTo(alice.email())).hasSize(1);

    stored(browser).makeOlder(Duration.ofSeconds(30));
    nextEmailCode(browser, alice, "222222", Duration.ZERO);
    assertThat(browser.post("/login/email/resend").path()).isEqualTo("/login/email?resent");
    assertThat(lastMailTo(alice.email()).code()).isEqualTo("222222");
    assertThat(enterEmailCode(browser, "111111").path()).isEqualTo("/login/email?error");
    assertThat(enterEmailCode(browser, "222222").path()).isEqualTo("/");
  }

  @Test
  void aCorrectedAddressGetsItsCodeWithoutWaiting() {
    var alice = given.member("alice");
    var browser = mailed(alice, "111111", Duration.ofSeconds(1));
    db.update("UPDATE g_user SET email='new@example.org' WHERE user_id=?", alice.uuid());

    var answer = browser.post("/login/email/resend");

    assertThat(answer.path()).isEqualTo("/login/email?resent");
    assertThat(enterEmailCode(browser, lastMailTo("new@example.org").code()).path()).isEqualTo("/");
  }

  @Test
  void onceTenCodesWereMailedTodayTheLastOneStillWorks() {
    var alice = given.member("alice");
    var browser = mailed(alice, "482913", Duration.ofMinutes(1));
    forgetIssuedCodes();
    throttle("sign-in-email-mail:" + alice.id(), 10);

    var answer = browser.post("/login/email/resend");

    assertThat(answer.path()).isEqualTo("/login/email?not-sent");
    assertThat(mailTo(alice.email())).hasSize(1);
    assertThat(enterEmailCode(browser, "482913").path()).isEqualTo("/");
  }

  @Test
  void onceTenCodesWereMailedTodayThePageOpensWithoutOne() {
    var alice = given.member("alice");
    var browser = withPassword(alice);
    throttle("sign-in-email-mail:" + alice.id(), 9);
    browser.get("/login/email");
    var other = withPassword(alice);

    assertThat(other.get("/login/email").status()).isEqualTo(200);

    assertThat(mailTo(alice.email())).hasSize(1);
    assertThat(step(other).getSent()).isFalse();
  }

  @Test
  void afterTenWrongCodesTheRightOneIsRefusedToo() {
    var alice = given.member("alice");
    var browser = mailed(alice, "482913", Duration.ZERO);
    for (int i = 0; i < 10; i++) {
      assertThat(enterEmailCode(browser, "000000").path()).isEqualTo("/login/email?error");
    }

    var answer = enterEmailCode(browser, "482913");

    assertThat(answer.path()).isEqualTo("/login/email?too-many-codes");
    assertThat(browser.isSignedIn()).isFalse();
    assertThat(throttle("sign-in-email-code:" + alice.id())).isEqualTo("10");
    throttle("sign-in-email-code:" + alice.id(), 9);
    assertThat(enterEmailCode(browser, "482913").path()).isEqualTo("/");
  }

  @Test
  void onlyWrongCodesCountTowardsTheLimit() {
    var alice = given.member("alice");
    throttle("sign-in-email-code:" + alice.id(), 9);

    var expired = enterEmailCode(withPassword(alice), "482913");
    var right = enterEmailCode(mailed(alice, "482913", Duration.ZERO), "482913");

    assertThat(expired.path()).isEqualTo("/login/email?expired");
    assertThat(right.path()).isEqualTo("/");
    assertThat(throttle("sign-in-email-code:" + alice.id())).isEqualTo("9");
  }

  @Test
  void thePageThatSaysThereWereTooManyCodesMailsNone() {
    var alice = given.member("alice");
    var browser = withPassword(alice);

    browser.get("/login/email?too-many-codes");

    assertThat(mailTo(alice.email())).isEmpty();
  }

  @Test
  void onlyAPasswordThatNeedsTheCodeOpensThePage() {
    var admin = given.admin("adam");
    var withApp = memberWithTotp("tina");
    var passwordless = given.member("paul");
    passwordless(passwordless);
    for (var browser :
        new Browser[] {
          withPassword(admin), withPassword(withApp), signIn(passwordless), signIn(withApp)
        }) {

      assertThat(browser.get("/login/email").path()).isEqualTo("/");
      assertThat(browser.post("/login/email/resend").path()).isEqualTo("/");
      assertThat(refused(() -> step(browser)).location()).isEqualTo("/");
    }
    assertThat(redis.keys("throttle:sign-in-email-mail:*")).isEmpty();
  }

  @Test
  void aCodeIsMailedOnReloadWhenItsMailCouldNotBeQueued() {
    var alice = given.member("alice");
    var browser = withPassword(alice);
    try (var _ = failing("INSERT ON g_notification_outbox")) {
      assertThat(browser.get("/login/email").status()).isEqualTo(500);
    }

    assertThat(browser.get("/login/email").status()).isEqualTo(200);

    assertThat(mailTo(alice.email())).hasSize(1);
    assertThat(throttle("sign-in-email-mail:" + alice.id())).isEqualTo("1");
    enterEmailCode(browser, lastMailTo(alice.email()).code());
    assertThat(browser.isSignedIn()).isTrue();
  }

  @Test
  void lockingTheAccountEndsTheSignIn() {
    var alice = given.member("alice");
    var browser = mailed(alice, "482913", Duration.ZERO);

    given.locked(alice);

    assertThat(enterEmailCode(browser, "482913").path()).isEqualTo("/login/email?error");
    assertThat(browser.get("/login/email").path()).isEqualTo("/login");
  }

  @Test
  void revokingTheSessionsEndsTheSignIn() {
    var alice = given.member("alice");
    var browser = mailed(alice, "482913", Duration.ZERO);

    revokeSessions(alice);

    assertThat(enterEmailCode(browser, "482913").path()).isEqualTo("/login/email?error");
    assertThat(browser.get("/login/email").path()).isEqualTo("/login");
  }

  private Browser mailed(Person person, String code, Duration ago) {
    var browser = withPassword(person);
    nextEmailCode(browser, person, code, ago);
    browser.get("/login/email");
    assertThat(lastMailTo(person.email()).code()).isEqualTo(code);
    return browser;
  }

  private static GetEmailCodeStepResponse step(Browser browser) {
    return browser
        .rpc(SignInStepServiceRpc.class)
        .getEmailCodeStep(GetEmailCodeStepRequest.getDefaultInstance());
  }
}
