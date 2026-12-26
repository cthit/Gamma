package it.chalmers.gamma.oauth;

import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.testing.Browser;
import it.chalmers.gamma.testing.Given;
import it.chalmers.gamma.testing.Page;
import java.time.Duration;
import org.junit.jupiter.api.Test;

/** What happens when a client sends someone to Gamma. */
class AuthorizeTest extends OAuthTest {

  @Test
  void aClientIsNotLetInBeforeThePersonHasAnswered() {
    var client = given.officialClient("Wiki");
    var alice = signIn(given.member("alice"));

    var question = app(client).askForConsent(alice);

    assertThat(question)
        .containsOnlyKeys("client_id", "scope", "state")
        .containsEntry("client_id", client.clientId())
        .containsEntry("scope", "openid profile");
    assertThat(question.get("state")).isNotEqualTo(OAuthApp.STATE);
  }

  @Test
  void someoneWhoApprovedTheClientBeforeIsSentStraightBack() {
    var alice = given.member("alice");
    var client = given.officialClient("Wiki");
    given.approval(alice, client);
    var app = app(client);

    var answer = app.authorize(signIn(alice));

    assertThat(app.exchange(app.code(answer)).status()).isEqualTo(200);
  }

  @Test
  void anApprovalOfOneClientSaysNothingAboutAnother() {
    var alice = given.member("alice");
    given.approval(alice, given.officialClient("Wiki"));

    var answer = app(given.officialClient("Calendar")).authorize(signIn(alice));

    assertThat(answer.location()).contains("/oauth2/consent?");
  }

  @Test
  void someoneSignedOutSignsInAndThenContinuesToTheClient() {
    var alice = given.member("alice");
    var client = given.officialClient("Wiki");
    given.approval(alice, client);
    var app = app(client);
    var browser = browser();

    var signIn = app.authorize(browser);
    var emailCode =
        follow(browser, browser.post("/login", "username", "alice", "password", Given.PASSWORD));
    follow(browser, emailCode);
    var signedIn = browser.post("/login/email", "code", lastMailTo(alice.email()).code());

    assertThat(signIn.location()).isEqualTo("/login?authorizing");
    assertThat(emailCode.location()).isEqualTo("/login/email");
    app.code(follow(browser, signedIn));
  }

  @Test
  void someoneHalfwayThroughTheSignInFinishesThatFirst() {
    var alice = given.member("alice");
    var client = given.officialClient("Wiki");
    given.approval(alice, client);

    var answer = app(client).authorize(signIn(alice, Duration.ZERO, Factor.PASSWORD));

    assertThat(answer.location()).isEqualTo("/login/email");
    assertThat(storedGrants()).isZero();
  }

  @Test
  void someoneWhoseAccountWasLockedIsSignedOut() {
    var alice = given.member("alice");
    var client = given.officialClient("Wiki");
    given.approval(alice, client);
    var browser = signIn(alice);
    db.update("UPDATE g_user SET locked=true WHERE user_id=?", alice.uuid());

    var answer = app(client).authorize(browser);

    assertThat(answer.location()).isEqualTo("/login?authorizing");
    assertThat(storedGrants()).isZero();
  }

  @Test
  void anUnknownClientIsNotGivenAnything() {
    var app = app(given.officialClient("Wiki"));

    var answer = app.authorize(signIn(given.member("alice")), "client_id", "UNKNOWN");

    assertRefusedWithoutRedirect(answer);
  }

  /** Version 18 let people save such addresses. */
  @Test
  void aClientWithAnAddressThatOAuthDoesNotAllowIsAsIfItWasUnknown() {
    var client = given.officialClient("Wiki");
    db.update("UPDATE g_client SET redirect_uri='https://wiki.example/#login'");

    var answer = app(client).authorize(signIn(given.member("alice")));

    assertThat(answer.status()).isEqualTo(400);
    assertThat(answer.location()).isNull();
  }

  @Test
  void codesAreOnlySentToTheRegisteredAddress() {
    var alice = given.member("alice");
    var client = given.officialClient("Wiki");
    given.approval(alice, client);

    var answer =
        app(client).authorize(signIn(alice), "redirect_uri", "https://evil.example.org/callback");

    assertRefusedWithoutRedirect(answer);
    assertThat(storedGrants()).isZero();
  }

  @Test
  void onlyCodesAreHandedOut() {
    var answer =
        app(given.officialClient("Wiki"))
            .authorize(signIn(given.member("alice")), "response_type", "token");

    assertRefusedWithoutRedirect(answer);
  }

  @Test
  void aScopeThatTheClientIsNotRegisteredForIsRefused() {
    var app = app(given.officialClient("Wiki")).askingFor("openid profile email");

    var answer = app.authorize(signIn(given.member("alice")));

    assertSentBackWith("invalid_scope", answer);
  }

  @Test
  void aCodeChallengeInPlainTextIsRefused() {
    var answer =
        app(given.officialClient("Wiki"))
            .authorize(
                signIn(given.member("alice")),
                "code_challenge",
                "a".repeat(43),
                "code_challenge_method",
                "plain");

    assertSentBackWith("invalid_request", answer);
  }

  @Test
  void aClientThatMayNotShowAnythingIsToldThatConsentIsMissing() {
    var answer =
        app(given.officialClient("Wiki"))
            .authorize(signIn(given.member("alice")), "prompt", "none");

    assertSentBackWith("consent_required", answer);
  }

  @Test
  void askingForLessThanWasApprovedNeedsNoNewAnswer() {
    var alice = given.member("alice");
    var client = given.officialClient("Wiki");
    given.approval(alice, client);
    var app = app(client).askingFor("openid");

    var tokens = app.tokens(app.exchange(app.code(app.authorize(signIn(alice)))));

    assertThat(tokens.answer()).containsEntry("scope", "openid");
    assertThat(OAuthApp.claims(tokens.id()))
        .containsEntry("sub", alice.id())
        .doesNotContainKeys("cid", "name");
  }

  /** Spring asks nobody about the scope openid alone, and Gamma gives nothing without approval. */
  @Test
  void onlyAskingWhoSomeoneIsDoesNotGetAroundTheirApproval() {
    var answer =
        app(given.officialClient("Wiki"))
            .askingFor("openid")
            .authorize(signIn(given.member("alice")));

    assertThat(answer.status()).isEqualTo(500);
    assertThat(answer.location()).isNull();
    assertThat(storedGrants()).isZero();
  }

  @Test
  void aTokenOfOneClientCannotBeUsedToAuthorizeAnother() {
    var alice = given.member("alice");
    var token = app(given.officialClient("Wiki")).tokensFor(signIn(alice)).access();
    var other = given.officialClient("Calendar");
    given.approval(alice, other);

    var answer = app(other).authorize(browser().with("Authorization", "Bearer " + token));

    assertThat(answer.location()).isEqualTo("/");
    assertThat(storedGrants()).isOne();
  }

  @Test
  void aLockedOwnerDoesNotStopThoseWhoAlreadyApprovedTheClient() {
    var alice = given.member("alice");
    var client = given.clientOf(given.lockedMember("bruno"), "Side project");
    given.approval(alice, client);
    var app = app(client);

    var answer = app.authorize(signIn(alice));

    assertThat(app.exchange(app.code(answer)).status()).isEqualTo(200);
  }

  private static Page follow(Browser browser, Page redirect) {
    return browser.get(redirect.location().replaceFirst("^https?://[^/]+", ""));
  }

  private static void assertSentBackWith(String error, Page answer) {
    assertThat(answer.location()).startsWith("https://example.org/callback?");
    assertThat(OAuthApp.parameters(answer))
        .containsEntry("error", error)
        .containsEntry("state", OAuthApp.STATE)
        .doesNotContainKey("code");
  }
}
