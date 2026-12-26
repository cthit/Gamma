package it.chalmers.gamma.oauth;

import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.rpc.v1.Consent;
import it.chalmers.gamma.rpc.v1.ConsentClientOwner;
import it.chalmers.gamma.rpc.v1.ConsentIssue;
import it.chalmers.gamma.rpc.v1.ConsentServiceRpc;
import it.chalmers.gamma.rpc.v1.GetConsentRequest;
import it.chalmers.gamma.testing.Browser;
import it.chalmers.gamma.testing.Given;
import it.chalmers.gamma.testing.Person;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** What the page tells someone who is asked to let a client in. */
class ConsentPageTest extends OAuthTest {

  private static final String OWNER = "Michael 'Boss' Scott";

  private Person alice;
  private Person owner;

  @BeforeEach
  void people() {
    this.alice = given.member("alice");
    this.owner = given.member("mscott");
    db.update(
        "UPDATE g_user SET first_name='Michael',nick='Boss',last_name='Scott' WHERE user_id=?",
        this.owner.uuid());
  }

  @Test
  void theClientIdIsMissing() {
    var issue = issue(GetConsentRequest.newBuilder().setScope("openid").setState("state"));

    assertThat(issue.getTitle()).isEqualTo("Client id missing");
    assertThat(issue.getDescription()).isEqualTo("A client_id must be provided to authorize");
  }

  @Test
  void theScopesAreMissing() {
    var issue = issue(GetConsentRequest.newBuilder().setClientId("ID").setState("state"));

    assertThat(issue.getTitle()).isEqualTo("Client scopes missing");
    assertThat(issue.getDescription()).isEqualTo("A scope must be specified to authorize.");
  }

  @Test
  void theStateIsMissing() {
    var issue = issue(GetConsentRequest.newBuilder().setClientId("ID").setScope("openid"));

    assertThat(issue.getTitle()).isEqualTo("Client state missing");
    assertThat(issue.getDescription()).isEqualTo("A state must be specified to authorize.");
  }

  @Test
  void theClientDoesNotExist() {
    var issue = issue(asked("UNKNOWN", "openid profile", "state"));

    assertThat(issue.getTitle()).isEqualTo("Client not found");
    assertThat(issue.getDescription())
        .isEqualTo("A client with the given client id was not found.");
  }

  @Test
  void theClientAsksForOtherScopesThanItIsRegisteredFor() {
    var client = given.officialClient("Wiki");

    var issue = issue(asked(client.clientId(), "openid", "state"));

    assertThat(issue.getTitle()).isEqualTo("Mismatch scopes for client");
    assertThat(issue.getDescription())
        .isEqualTo(
            "There is a mismatch between registered client scopes, and the scopes specified for this authorization.");
  }

  @Test
  void theOwnerOfTheClientIsLocked() {
    var client = given.clientOf(this.owner, "Side project");
    db.update("UPDATE g_user SET locked=true WHERE user_id=?", this.owner.uuid());

    var issue = issue(asked(client.clientId(), "openid profile", "state"));

    assertThat(issue.getTitle()).isEqualTo("Client can't be approved");
    assertThat(issue.getDescription())
        .isEqualTo(
            "This client can't be approved right now, because the account of its owner is locked.");
  }

  @Test
  void anOfficialClientHasNoOwnerAndItsScopesComeInTheOrderAskedFor() {
    var client = given.officialClient("Wiki");
    var app = appWithEmail(client).askingFor("profile openid email");
    var browser = signIn(this.alice);
    String state = app.askForConsent(browser).get("state");

    var consent = consent(browser, client, "profile openid email", state);

    assertThat(consent.getClientName()).isEqualTo("Wiki");
    assertThat(consent.getScopesList()).containsExactly("profile", "openid", "email");
    assertThat(consent.getEmailScope()).isTrue();
    assertThat(consent.hasOwner()).isFalse();
  }

  @Test
  void aClientThatDoesNotGetTheEmailSaysSo() {
    var client = given.officialClient("Wiki");

    var consent = consent(signIn(this.alice), client, "openid profile", "state");

    assertThat(consent.getEmailScope()).isFalse();
  }

  @Test
  void whoeverIsAskedMayWriteToTheOwner() {
    var client = given.clientOf(this.owner, "Side project");
    var browser = signIn(this.alice);
    String state = app(client).askForConsent(browser).get("state");

    var shown = owner(browser, client, state);

    assertThat(shown.getName()).isEqualTo(OWNER);
    assertThat(shown.getEmail()).isEqualTo("mscott@example.org");
    assertThat(shown.getMailto()).isEqualTo("mailto:mscott@example.org");
  }

  @Test
  void theEmailOfTheOwnerIsHiddenForAnInventedState() {
    var client = given.clientOf(this.owner, "Side project");

    assertEmailIsHidden(owner(signIn(this.alice), client, "made-up"));
  }

  @Test
  void theEmailOfTheOwnerIsHiddenWhenAnotherClientAsked() {
    var browser = signIn(this.alice);
    String state = app(given.officialClient("Wiki")).askForConsent(browser).get("state");
    var client = given.clientOf(this.owner, "Side project");

    assertEmailIsHidden(owner(browser, client, state));
  }

  @Test
  void theEmailOfTheOwnerIsHiddenWhenSomeoneElseWasAsked() {
    var client = given.clientOf(this.owner, "Side project");
    String state = app(client).askForConsent(signIn(this.alice)).get("state");

    assertEmailIsHidden(owner(signIn(given.member("evelyn")), client, state));
  }

  @Test
  void theEmailOfTheOwnerIsHiddenOnceThePersonHasAnswered() {
    var client = given.clientOf(this.owner, "Side project");
    var browser = signIn(this.alice);
    String state = app(client).askForConsent(browser).get("state");

    app(client).approve(browser, state);

    assertEmailIsHidden(owner(browser, client, state));
  }

  @Test
  void theEmailOfTheOwnerIsHiddenWhenTheStateIsACode() {
    var client = given.clientOf(this.owner, "Side project");
    var browser = signIn(this.alice);

    String code = app(client).codeFor(browser);

    assertEmailIsHidden(owner(browser, client, code));
  }

  @Test
  void someoneSignedOutLearnsNothingAboutTheOwner() {
    var client = given.clientOf(this.owner, "Side project");
    String state = app(client).askForConsent(signIn(this.alice)).get("state");
    var consent = browser().rpc(ConsentServiceRpc.class);

    var refused =
        refused(
            () -> consent.getConsent(asked(client.clientId(), "openid profile", state).build()));

    assertThat(refused.code()).isEqualTo("unauthenticated");
    assertThat(refused.getMessage()).doesNotContain("Michael", "mscott");
  }

  private static void assertEmailIsHidden(ConsentClientOwner owner) {
    assertThat(owner.getName()).isEqualTo(OWNER);
    assertThat(owner.hasEmail()).isFalse();
    assertThat(owner.hasMailto()).isFalse();
  }

  private ConsentIssue issue(GetConsentRequest.Builder request) {
    var answer = signIn(this.alice).rpc(ConsentServiceRpc.class).getConsent(request.build());
    assertThat(answer.hasConsent()).isFalse();
    return answer.getIssue();
  }

  private static ConsentClientOwner owner(Browser browser, Given.Client client, String state) {
    return consent(browser, client, "openid profile", state).getOwner();
  }

  private static Consent consent(
      Browser browser, Given.Client client, String scopes, String state) {
    var answer =
        browser
            .rpc(ConsentServiceRpc.class)
            .getConsent(asked(client.clientId(), scopes, state).build());
    assertThat(answer.hasIssue()).isFalse();
    return answer.getConsent();
  }

  private static GetConsentRequest.Builder asked(String clientId, String scopes, String state) {
    return GetConsentRequest.newBuilder().setClientId(clientId).setScope(scopes).setState(state);
  }
}
