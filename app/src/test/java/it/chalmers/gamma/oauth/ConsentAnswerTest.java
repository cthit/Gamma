package it.chalmers.gamma.oauth;

import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.testing.Browser;
import it.chalmers.gamma.testing.Given;
import it.chalmers.gamma.testing.Page;
import it.chalmers.gamma.testing.Person;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** The answer that someone gives on the consent page. */
class ConsentAnswerTest extends OAuthTest {

  private Person alice;
  private Browser browser;
  private Given.Client wiki;
  private OAuthApp app;

  @BeforeEach
  void aliceIsAsked() {
    this.alice = given.member("alice");
    this.browser = signIn(this.alice);
    this.wiki = given.officialClient("Wiki");
    this.app = app(this.wiki);
  }

  @Test
  void approvingGivesTheClientACodeAndIsRemembered() {
    String state = ask();

    var answer = this.app.approve(this.browser, state);

    assertThat(this.app.exchange(this.app.code(answer)).status()).isEqualTo(200);
    assertThat(approved(this.alice, this.wiki)).isTrue();
    assertThat(storedGrants()).isOne();
  }

  @Test
  void decliningIsToldToTheClientAndUsesUpTheQuestion() {
    String state = ask();

    var answer = this.app.decline(this.browser, state);

    assertDeclined(answer);
    assertRefusedWithoutRedirect(this.app.approve(this.browser, state));
    assertThat(approved(this.alice, this.wiki)).isFalse();
    assertThat(storedGrants()).isZero();
  }

  @Test
  void decliningIsNotUndoneByAnApprovalInAnotherTab() {
    String here = ask();
    String otherTab = ask();
    String code = this.app.code(this.app.approve(this.browser, otherTab));

    var answer = this.app.decline(this.browser, here);

    assertDeclined(answer);
    assertThat(approved(this.alice, this.wiki)).isTrue();
    assertThat(this.app.exchange(code).status()).isEqualTo(200);
  }

  @Test
  void aQuestionIsAnsweredOnce() {
    String state = ask();
    this.app.approve(this.browser, state);

    assertRefusedWithoutRedirect(this.app.approve(this.browser, state));
    assertRefusedWithoutRedirect(this.app.decline(this.browser, state));
    assertThat(storedGrants()).isOne();
  }

  @Test
  void nobodyElseAnswersForAlice() {
    String state = ask();
    var eve = given.member("evelyn");

    var declined = this.app.decline(signIn(eve), state);
    var approved = this.app.approve(signIn(eve), state);

    assertRefusedWithoutRedirect(declined);
    assertRefusedWithoutRedirect(approved);
    assertThat(approved(eve, this.wiki)).isFalse();
    assertThat(approved(this.alice, this.wiki)).isFalse();
    this.app.code(this.app.approve(this.browser, state));
  }

  @Test
  void anAnswerWithoutSigningInLeavesTheQuestionOpen() {
    String state = ask();

    var answer = this.app.decline(browser(), state);

    assertThat(answer.location()).isEqualTo("/login?authorizing");
    this.app.code(this.app.approve(this.browser, state));
  }

  @Test
  void anAnswerToAnotherClientsQuestionIsRefused() {
    String state = ask();
    var calendar = given.officialClient("Calendar");

    var answer = app(calendar).approve(this.browser, state);

    assertRefusedWithoutRedirect(answer);
    assertThat(approved(this.alice, calendar)).isFalse();
    assertThat(approved(this.alice, this.wiki)).isFalse();
  }

  @Test
  void anInventedQuestionIsRefused() {
    assertRefusedWithoutRedirect(this.app.approve(this.browser, "made-up"));
    assertThat(approved(this.alice, this.wiki)).isFalse();
  }

  @Test
  void approvingLessThanTheClientIsRegisteredForIsRefused() {
    String state = ask();

    var answer = this.app.answer(this.browser, state, "openid");

    assertRefusedWithoutRedirect(answer);
    assertThat(approved(this.alice, this.wiki)).isFalse();
  }

  @Test
  void approvingMoreThanTheClientAskedForIsRefused() {
    String state = ask();

    var answer = this.app.answer(this.browser, state, "openid", "profile", "email");

    assertThat(OAuthApp.parameters(answer))
        .containsEntry("error", "invalid_scope")
        .doesNotContainKey("code");
    assertThat(approved(this.alice, this.wiki)).isFalse();
  }

  @Test
  void theScopesHaveToBeTheOnesRegisteredWhenTheAnswerComes() {
    String state = ask();
    appWithEmail(this.wiki);

    var answer = this.app.approve(this.browser, state);

    assertRefusedWithoutRedirect(answer);
    assertThat(approved(this.alice, this.wiki)).isFalse();
  }

  @Test
  void aClientOfSomeoneLockedCannotBeApproved() {
    var bruno = given.member("bruno");
    var project = given.clientOf(bruno, "Side project");
    var app = app(project);
    String state = app.askForConsent(this.browser).get("state");
    db.update("UPDATE g_user SET locked=true WHERE user_id=?", bruno.uuid());

    var answer = app.approve(this.browser, state);

    assertRefusedWithoutRedirect(answer);
    assertThat(approved(this.alice, project)).isFalse();
  }

  @Test
  void approvingAgainIsNotedOnTheRequestToDeleteTheOldData() {
    withdrawnEarlier(this.alice, this.wiki);
    String state = ask();

    this.app.code(this.app.approve(this.browser, state));

    assertThat(reApproved()).isTrue();
    assertThat(contactReminders()).isZero();
  }

  @Test
  void decliningAgainChangesNothingAboutTheRequestToDeleteTheOldData() {
    withdrawnEarlier(this.alice, this.wiki);
    String state = ask();

    assertDeclined(this.app.decline(this.browser, state));

    assertThat(reApproved()).isFalse();
    assertThat(contactReminders()).isOne();
  }

  @Test
  void anApprovalWhoseCodeCannotBeStoredDidNotHappen() {
    withdrawnEarlier(this.alice, this.wiki);
    String state = ask();

    Page failed;
    db.execute("ALTER TABLE g_oauth_authorization ADD CONSTRAINT broken CHECK(false) NOT VALID");
    try {
      failed = this.app.approve(this.browser, state);
    } finally {
      db.execute("ALTER TABLE g_oauth_authorization DROP CONSTRAINT broken");
    }

    assertThat(failed.status()).isEqualTo(500);
    assertThat(approved(this.alice, this.wiki)).isFalse();
    assertThat(reApproved()).isFalse();
    assertThat(contactReminders()).isOne();
    this.app.code(this.app.approve(this.browser, state));
    assertThat(reApproved()).isTrue();
  }

  private String ask() {
    return this.app.askForConsent(this.browser).get("state");
  }

  private boolean reApproved() {
    return db.queryForObject(
        "SELECT re_approved_at IS NOT NULL FROM g_data_deletion_request WHERE cleared_at IS NULL",
        Boolean.class);
  }

  private int contactReminders() {
    return db.queryForObject("SELECT count(*) FROM g_withdrawn_client_contact", Integer.class);
  }

  private static void assertDeclined(Page answer) {
    assertThat(answer.location()).startsWith("https://example.org/callback?");
    assertThat(OAuthApp.parameters(answer))
        .containsOnlyKeys("error", "error_description", "error_uri", "state")
        .containsEntry("error", "access_denied")
        .containsEntry("error_description", "OAuth 2.0 Parameter: client_id")
        .containsEntry("error_uri", "https://datatracker.ietf.org/doc/html/rfc6749#section-4.1.2.1")
        .containsEntry("state", OAuthApp.STATE);
  }
}
