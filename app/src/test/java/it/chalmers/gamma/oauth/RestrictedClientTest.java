package it.chalmers.gamma.oauth;

import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.testing.Browser;
import it.chalmers.gamma.testing.Given;
import it.chalmers.gamma.testing.Page;
import it.chalmers.gamma.testing.Person;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class RestrictedClientTest extends OAuthTest {

  private Person alice;
  private Browser browser;
  private UUID digit;
  private UUID digit25;
  private UUID member;
  private Given.Client wiki;
  private OAuthApp app;

  @BeforeEach
  void onlyForDigit() {
    this.alice = given.member("alice");
    this.browser = signIn(this.alice);
    this.digit = given.committee("digit");
    this.digit25 = given.group("digit-25", this.digit);
    this.member = given.post("Member");
    this.wiki = given.officialClient("Wiki");
    this.app = app(this.wiki);
  }

  @Test
  void aMemberOfTheSuperGroupGetsIn() {
    given.restriction(this.wiki, this.digit);
    given.membership(this.alice, this.digit25, this.member);

    var tokens = this.app.tokensFor(this.browser);

    assertThat(this.app.userInfo(tokens.access()).status()).isEqualTo(200);
  }

  @Test
  void someoneWithoutAnyMembershipSeesTheMissingAccessPage() {
    given.restriction(this.wiki, this.digit);

    assertNoAccess(this.app.authorize(this.browser));
    assertThat(storedGrants()).isZero();
    assertThat(approved(this.alice, this.wiki)).isFalse();
  }

  @Test
  void aJsonRequestWithoutMembershipIsAlsoForbidden() {
    given.restriction(this.wiki, this.digit);

    var answer = this.browser.getJson(this.app.authorizationPath());

    assertThat(answer.status()).isEqualTo(403);
    assertThat(answer.location()).isNull();
    assertThat(OAuthApp.json(answer)).containsEntry("error", "Forbidden");
    assertThat(storedGrants()).isZero();
  }

  @Test
  void anyoneElseIsToldThatTheyHaveNoAccess() {
    given.restriction(this.wiki, this.digit);
    given.membership(this.alice, given.group("prit-25", given.committee("prit")), this.member);

    var answer = this.app.authorize(this.browser);

    assertNoAccess(answer);
    assertThat(storedGrants()).isZero();
  }

  @Test
  void anEarlierApprovalDoesNotHelp() {
    given.restriction(this.wiki, this.digit);
    given.approval(this.alice, this.wiki);

    assertNoAccess(this.app.authorize(this.browser));
    assertThat(storedGrants()).isZero();
  }

  @Test
  void oneOfTheSuperGroupsIsEnough() {
    given.restriction(this.wiki, given.committee("prit"), this.digit);
    given.membership(this.alice, this.digit25, this.member);

    assertThat(this.app.authorize(this.browser).location()).contains("/oauth2/consent?");
  }

  @Test
  void alumniOfTheSuperGroupDoNotGetIn() {
    given.restriction(this.wiki, this.digit);
    var didit = given.superGroup("didit", "alumni");
    db.update("UPDATE g_super_group SET alumni_of=? WHERE super_group_id=?", this.digit, didit);
    given.membership(this.alice, given.group("digit-20", didit, 2020, 2021), this.member);

    assertNoAccess(this.app.authorize(this.browser));
  }

  @Test
  void aClientForAlumniDoesNotLetInTheCurrentSuperGroup() {
    var didit = given.superGroup("didit", "alumni");
    db.update("UPDATE g_super_group SET alumni_of=? WHERE super_group_id=?", this.digit, didit);
    given.restriction(this.wiki, didit);
    given.membership(this.alice, this.digit25, this.member);

    assertNoAccess(this.app.authorize(this.browser));
  }

  @Test
  void aRestrictionWithoutSuperGroupsIsNone() {
    given.restriction(this.wiki);

    assertThat(this.app.authorize(this.browser).location()).contains("/oauth2/consent?");
  }

  @Test
  void aRestrictionWithoutItsOwnIdStillCounts() {
    given.restriction(this.wiki, this.digit);
    db.update("UPDATE g_client_restriction SET restriction_id=NULL");

    assertNoAccess(this.app.authorize(this.browser));
  }

  @Test
  void leavingBeforeAnsweringMeansNoAccessAndNoApproval() {
    given.restriction(this.wiki, this.digit);
    given.membership(this.alice, this.digit25, this.member);
    String state = this.app.askForConsent(this.browser).get("state");
    leave();

    var answer = this.app.approve(this.browser, state);

    assertNoAccess(answer);
    assertThat(approved(this.alice, this.wiki)).isFalse();
  }

  @Test
  void aCodeIsWorthlessAfterLeavingAndCanStillBeRevoked() {
    given.restriction(this.wiki, this.digit);
    given.membership(this.alice, this.digit25, this.member);
    String code = this.app.codeFor(this.browser);
    leave();

    assertRefusedGrant(this.app.exchange(code));

    assertThat(this.app.revoke(code).status()).isEqualTo(200);
    given.membership(this.alice, this.digit25, this.member);
    assertRefusedGrant(this.app.exchange(code));
  }

  @Test
  void aCodeSurvivesARefusalUntilThePersonIsBack() {
    given.restriction(this.wiki, this.digit);
    given.membership(this.alice, this.digit25, this.member);
    String code = this.app.codeFor(this.browser);
    leave();
    assertRefusedGrant(this.app.exchange(code));

    given.membership(this.alice, this.digit25, this.member);

    assertThat(this.app.exchange(code).status()).isEqualTo(200);
  }

  @Test
  void aTokenKeepsWorkingAfterLeavingUntilItIsRevoked() {
    given.restriction(this.wiki, this.digit);
    given.membership(this.alice, this.digit25, this.member);
    String token = this.app.tokensFor(this.browser).access();
    leave();

    assertThat(this.app.userInfo(token).status()).isEqualTo(200);
    assertThat(this.app.revoke(token).status()).isEqualTo(200);
    assertThat(this.app.userInfo(token).status()).isEqualTo(401);
  }

  private void leave() {
    db.update("DELETE FROM g_membership WHERE user_id=?", this.alice.uuid());
  }

  private static void assertNoAccess(Page answer) {
    assertThat(answer.status()).isEqualTo(403);
    assertThat(answer.location()).isNull();
    assertThat(answer.body())
        .contains("<meta name=\"gamma-error-kind\" content=\"no-access-to-client\">");
  }
}
