package it.chalmers.gamma.signin;

import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.rpc.v1.GetConfirmStepRequest;
import it.chalmers.gamma.rpc.v1.GetConfirmStepResponse;
import it.chalmers.gamma.rpc.v1.GetSignInMethodsRequest;
import it.chalmers.gamma.rpc.v1.SignInMethodsServiceRpc;
import it.chalmers.gamma.rpc.v1.SignInStepServiceRpc;
import it.chalmers.gamma.testing.Browser;
import it.chalmers.gamma.testing.Given;
import it.chalmers.gamma.testing.Page;
import it.chalmers.gamma.testing.Person;
import it.chalmers.gamma.testing.Refused;
import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/** Showing again who you are, before a page that asks for a recent sign-in. */
class ConfirmTest extends SignInTest {

  private static final Duration TOO_LONG_AGO = Duration.ofMinutes(10).plusSeconds(1);

  @Test
  void aMemberConfirmsWithThePasswordAndAMailedCode() {
    var alice = given.member("alice");
    var browser = signedInEarlier(alice);

    assertThat(path(browser.get("/me/security"))).isEqualTo("/login/confirm");
    assertThat(browser.get("/login/confirm").status()).isEqualTo(200);
    assertThat(path(confirm(browser, alice))).isEqualTo("/me/security");
    assertThat(path(browser.get("/me/security"))).isEqualTo("/login/email");
    nextEmailCode(browser, alice, "482913", Duration.ZERO);
    browser.get("/login/email");
    assertThat(path(enterEmailCode(browser, "482913"))).isEqualTo("/me/security");

    assertThat(browser.get("/me/security").status()).isEqualTo(200);
    assertThat(methods(browser)).isEqualTo("ok");
  }

  @Test
  void aMemberWithAnAppConfirmsWithItsCode() {
    var alice = memberWithTotp("alice");
    var browser = signedInEarlier(alice);

    confirm(browser, alice);
    assertThat(methods(browser)).isEqualTo("/login/totp");
    enterTotp(browser, totp(TOTP_SECRET));

    assertThat(methods(browser)).isEqualTo("ok");
  }

  @Test
  void aPasskeyConfirmsAlone() {
    var alice = given.admin("alice");
    var phone = given.passkey(alice);
    var browser = signedInEarlier(alice);
    assertThat(path(browser.get("/admins"))).isEqualTo("/login/confirm");

    assertThat(phone.signIn(browser).body()).contains("/admins");

    assertThat(browser.get("/admins").status()).isEqualTo(200);
  }

  @Test
  void aConfirmationIsValidForTenMinutes() {
    var browser = signIn(given.member("alice"), Duration.ofMinutes(9).plusSeconds(30));
    assertThat(methods(browser)).isEqualTo("ok");

    stored(browser).makeOlder(Duration.ofSeconds(31));

    assertThat(methods(browser)).isEqualTo("/login/confirm");
    assertThat(isSignedIn(browser)).isTrue();
  }

  @Test
  void bothThePasswordAndTheCodeHaveToBeRecent() {
    var alice = given.member("alice");
    var oldCode = signIn(alice, TOO_LONG_AGO, Factor.EMAIL);
    enterPassword(oldCode, alice);

    assertThat(isSignedIn(oldCode)).isTrue();
    assertThat(methods(oldCode)).isEqualTo("/login/email");
  }

  @Test
  void aCodeThatWasJustGivenIsNotAskedForAgain() {
    var alice = given.member("alice");
    var browser = signedInEarlier(alice);
    nextEmailCode(browser, alice, "482913", Duration.ZERO);
    browser.get("/login/email");
    enterEmailCode(browser, "482913");

    assertThat(path(browser.get("/login/email"))).isEqualTo("/");

    assertThat(mailTo(alice.email())).hasSize(1);
  }

  @Test
  void aWrongPasswordGoesBackToTheConfirmPage() {
    var alice = given.member("alice");
    var browser = signedInEarlier(alice);

    var answer = browser.post("/login", "username", "alice", "password", "wrong", "confirming", "");

    assertThat(path(answer)).isEqualTo("/login/confirm?error");
    assertThat(isSignedIn(browser)).isTrue();
    assertThat(methods(browser)).isEqualTo("/login/confirm");
  }

  @ParameterizedTest
  @ValueSource(strings = {"/me/security", "/me/security/totp", "/delete-your-account"})
  void someoneWithoutAPasswordConfirmsBeforeSensitivePages(String page) {
    var alice = given.member("alice");
    passwordless(alice);

    assertThat(path(signIn(alice, TOO_LONG_AGO).get(page))).isEqualTo("/login/confirm");
    assertThat(signIn(alice).get(page).status()).isEqualTo(200);
  }

  @Test
  void aPageThatAsksForThePasswordItselfNeedsNoConfirmation() {
    var browser = signedInEarlier(given.member("alice"));

    assertThat(browser.get("/delete-your-account").status()).isEqualTo(200);
  }

  @ParameterizedTest
  @ValueSource(strings = {"/admins", "/users/1/edit"})
  void sensitiveAdminPagesNeedARecentSignIn(String page) {
    var alice = given.admin("alice");

    assertThat(path(signedInEarlier(alice).get(page))).isEqualTo("/login/confirm");
    assertThat(signIn(alice).get(page).status()).isEqualTo(200);
  }

  @Test
  void thePageKnowsHowAMemberCanConfirm() {
    var step = step(signedInEarlier(given.member("alice")));

    assertThat(step.getCid()).isEqualTo("alice");
    assertThat(step.getHasPassword()).isTrue();
    assertThat(step.getHasPasskeys()).isFalse();
    assertThat(step.getTotpEnabled()).isFalse();
    assertThat(step.getAdmin()).isFalse();
    assertThat(step.getPasskeyAdded()).isFalse();
    assertThat(step.getAdminNeedsPasskey()).isFalse();
    assertThat(step.getAdminConfirmsPassword()).isFalse();
  }

  @Test
  void anAdminIsToldToUseThePasskey() {
    var alice = given.admin("alice");
    given.noPassword(alice);

    var withPassword = step(signIn(alice, Duration.ZERO, Factor.PASSWORD));
    var withPasskey = step(signedInEarlier(alice));

    assertThat(withPassword.getAdmin()).isTrue();
    assertThat(withPassword.getHasPasskeys()).isTrue();
    assertThat(withPassword.getHasPassword()).isFalse();
    assertThat(withPassword.getPasskeyAdded()).isTrue();
    assertThat(withPassword.getAdminNeedsPasskey()).isTrue();
    assertThat(withPasskey.getPasskeyAdded()).isFalse();
    assertThat(withPasskey.getAdminNeedsPasskey()).isFalse();
  }

  @Test
  void anAdminWithoutAPasskeyConfirmsThePasswordToAddOne() {
    var alice = given.member("alice");
    given.adminRights(alice);

    var earlier = step(signIn(alice, TOO_LONG_AGO, Factor.PASSWORD));
    var recent = step(signIn(alice, Duration.ZERO, Factor.PASSWORD));

    assertThat(earlier.getAdminNeedsPasskey()).isTrue();
    assertThat(earlier.getAdminConfirmsPassword()).isTrue();
    assertThat(recent.getAdminNeedsPasskey()).isTrue();
    assertThat(recent.getAdminConfirmsPassword()).isFalse();
  }

  @Test
  void someoneBetweenPasswordAndCodeIsSentToTheCodeAndToldNothing() {
    var byEmail = withPassword(given.member("alice"));
    var byApp = withPassword(memberWithTotp("bruno"));

    var email = refused(() -> step(byEmail));
    var app = refused(() -> step(byApp));

    assertThat(email.location()).isEqualTo("/login/email");
    assertThat(app.location()).isEqualTo("/login/totp");
    assertThat(path(byEmail.get("/login/confirm"))).isEqualTo("/login/email");
    assertThat(path(byApp.get("/login/confirm"))).isEqualTo("/login/totp");
  }

  @Test
  void onlySomeoneWithASessionConfirms() {
    assertThat(path(browser().get("/login/confirm"))).isEqualTo("/login");
    assertThat(step(refused(() -> step(browser())))).isEqualTo("/login");
  }

  @Test
  void confirmingAsSomeoneElseLeavesTheFirstSession() {
    var alice = given.admin("alice");
    var bruno = given.member("bruno");
    var browser = signedInEarlier(alice);

    confirm(browser, bruno);

    assertThat(isSignedIn(browser)).isFalse();
    assertThat(path(browser.get("/admins"))).isEqualTo("/login/email");
  }

  private static Page confirm(Browser browser, Person person) {
    return browser.post(
        "/login", "username", person.cid(), "password", Given.PASSWORD, "confirming", "");
  }

  private static GetConfirmStepResponse step(Browser browser) {
    return browser
        .rpc(SignInStepServiceRpc.class)
        .getConfirmStep(GetConfirmStepRequest.getDefaultInstance());
  }

  /** Whether the page with sign-in methods opens, or the step it asks for. */
  private static String methods(Browser browser) {
    try {
      browser
          .rpc(SignInMethodsServiceRpc.class)
          .getSignInMethods(GetSignInMethodsRequest.getDefaultInstance());
      return "ok";
    } catch (Refused refused) {
      return step(refused);
    }
  }
}
