package it.chalmers.gamma.oauth;

import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.rpc.v1.AcceptedClientsServiceRpc;
import it.chalmers.gamma.rpc.v1.PeopleServiceRpc;
import it.chalmers.gamma.rpc.v1.RetractApprovalRequest;
import it.chalmers.gamma.rpc.v1.RetractApprovalResponse;
import it.chalmers.gamma.rpc.v1.SetUserLockedRequest;
import it.chalmers.gamma.testing.Background;
import it.chalmers.gamma.testing.Browser;
import it.chalmers.gamma.testing.Given;
import it.chalmers.gamma.testing.HeldLock;
import it.chalmers.gamma.testing.Page;
import it.chalmers.gamma.testing.Person;
import java.util.concurrent.Callable;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * Access is given and taken away at the same moment. Everything that does so first locks the
 * account, so the test holds that lock and lets the calls wait in line: PostgreSQL serves them in
 * the order they came.
 */
class GrantRaceTest extends OAuthTest {

  private Person alice;
  private Browser browser;
  private Given.Client wiki;
  private OAuthApp app;

  @BeforeEach
  void aliceUsesTheClient() {
    this.alice = given.member("alice");
    this.browser = signIn(this.alice);
    this.wiki = given.officialClient("Wiki");
    this.app = app(this.wiki);
  }

  @Test
  void anExchangeThatComesAfterTheRetractionIsRefused() {
    String code = this.app.codeFor(this.browser);

    var exchanged = inLine(this::retract, () -> this.app.exchange(code)).second();

    assertRefusedGrant(exchanged);
    assertThat(storedGrants()).isZero();
  }

  @Test
  void aTokenFromAnExchangeThatComesBeforeTheRetractionStopsWorking() {
    String code = this.app.codeFor(this.browser);

    var exchanged = inLine(() -> this.app.exchange(code), this::retract).first();

    assertThat(this.app.userInfo(this.app.tokens(exchanged).access()).status()).isEqualTo(401);
    assertThat(storedGrants()).isZero();
  }

  @Test
  void anExchangeDuringTheRetractionIsRefusedEvenWhenAliceApprovesAgain() {
    String code = this.app.codeFor(this.browser);

    var exchanged =
        holdAlice()
            .during(
                () -> this.app.exchange(code),
                other -> {
                  other.update("DELETE FROM g_oauth_authorization");
                  other.update("DELETE FROM g_user_approval");
                  new Given(other).approval(this.alice, this.wiki);
                });

    assertRefusedGrant(exchanged);
    assertThat(storedGrants()).isZero();
  }

  @Test
  void anExchangeThatComesAfterTheApprovalIsGoneIsRefused() {
    assertExchangeIsRefusedAfter("DELETE FROM g_user_approval WHERE user_id=?");
  }

  @Test
  void anExchangeThatComesAfterAllSessionsEndedIsRefused() {
    assertExchangeIsRefusedAfter("UPDATE g_user SET sessions_revoked_at=now() WHERE user_id=?");
  }

  @Test
  void anExchangeThatComesAfterTheAccountWasLockedIsRefused() {
    assertExchangeIsRefusedAfter("UPDATE g_user SET locked=true WHERE user_id=?");
  }

  @Test
  void anExchangeThatComesAfterTheAccountWasDeletedIsRefused() {
    assertExchangeIsRefusedAfter("DELETE FROM g_user WHERE user_id=?");
  }

  @Test
  void anExchangeDoesNotReviveAGrantThatExpiredMeanwhile() {
    assertExchangeIsRefusedAfter(
        "UPDATE g_oauth_authorization SET expires_at=now() WHERE user_id=?");
  }

  @Test
  void anExchangeThatComesAfterAliceLeftTheGroupIsRefused() {
    var digit = given.superGroup("digit", "committee");
    given.membership(this.alice, given.group("digit-25", digit), given.post("Member"));
    given.restriction(this.wiki, digit);

    assertExchangeIsRefusedAfter("DELETE FROM g_membership WHERE user_id=?");
  }

  @Test
  void anExchangeWaitsForTheClientToBeDeletedAndIsRefused() {
    String code = this.app.codeFor(this.browser);

    var exchanged =
        hold("SELECT 1 FROM g_client WHERE client_uid=? FOR UPDATE", this.wiki.uuid())
            .during(
                () -> this.app.exchange(code),
                other -> other.update("DELETE FROM g_client WHERE client_uid=?", this.wiki.uuid()));

    assertRefusedGrant(exchanged);
    assertThat(storedGrants()).isZero();
  }

  @Test
  void aRevokedCodeIsNotExchangedMeanwhile() {
    String code = this.app.codeFor(this.browser);

    var answers = inLine(() -> this.app.revoke(code), () -> this.app.exchange(code));

    assertThat(answers.first().status()).isEqualTo(200);
    assertRefusedGrant(answers.second());
  }

  @Test
  void aCodeThatIsExchangedFirstIsNotRevokedAnymore() {
    String code = this.app.codeFor(this.browser);

    var answers = inLine(() -> this.app.exchange(code), () -> this.app.revoke(code));

    assertThat(answers.second().status()).isEqualTo(200);
    String token = this.app.tokens(answers.first()).access();
    assertThat(this.app.userInfo(token).status()).isEqualTo(200);
  }

  @Test
  void revokingATokenThatAliceRetractsMeanwhileDoesNotBringItBack() {
    String token = this.app.tokensFor(this.browser).access();

    var answers = inLine(this::retract, () -> this.app.revoke(token));

    assertThat(answers.second().status()).isEqualTo(200);
    assertThat(storedGrants()).isZero();
  }

  @Test
  void revokingATokenWhileAllSessionsEndIsStillRecorded() {
    String token = this.app.tokensFor(this.browser).access();

    var revoked =
        holdAlice()
            .during(
                () -> this.app.revoke(token),
                other ->
                    other.update(
                        "UPDATE g_user SET sessions_revoked_at=now() WHERE user_id=?",
                        this.alice.uuid()));

    assertThat(revoked.status()).isEqualTo(200);
  }

  @Test
  void aNewCodeWaitsForTheRetractionAndIsRefused() {
    given.approval(this.alice, this.wiki);

    var answer = inLine(this::retract, () -> this.app.authorize(this.browser)).second();

    assertThat(answer.status()).isEqualTo(500);
    assertThat(answer.location()).isNull();
    assertThat(storedGrants()).isZero();
  }

  @Test
  void aQuestionThatWaitedForTheAccountToBeLockedIsNotAsked() {
    var admin = signIn(given.admin("admin")).rpc(PeopleServiceRpc.class);
    var lockAlice = SetUserLockedRequest.newBuilder().setId(this.alice.id()).setLocked(true);

    var answer =
        inLine(() -> admin.setUserLocked(lockAlice.build()), () -> this.app.authorize(this.browser))
            .second();

    assertThat(answer.status()).isEqualTo(500);
    assertThat(storedGrants()).isZero();
  }

  @Test
  void anApprovalThatComesAfterTheRetractionIsRefused() {
    withdrawnEarlier(this.alice, this.wiki);
    String state = this.app.askForConsent(this.browser).get("state");

    var answer = inLine(this::retract, () -> this.app.approve(this.browser, state)).second();

    assertApprovalDidNotHappen(answer);
    assertThat(storedGrants()).isZero();
  }

  @Test
  void anApprovalThatComesAfterAllSessionsEndedIsRefused() {
    withdrawnEarlier(this.alice, this.wiki);
    String state = this.app.askForConsent(this.browser).get("state");

    var answer =
        holdAlice()
            .during(
                () -> this.app.approve(this.browser, state),
                other ->
                    other.update(
                        "UPDATE g_user SET sessions_revoked_at=now() WHERE user_id=?",
                        this.alice.uuid()));

    assertApprovalDidNotHappen(answer);
  }

  @Test
  void approvingTwiceAtOnceGivesOneCode() {
    String state = this.app.askForConsent(this.browser).get("state");

    var answers =
        inLine(
            () -> this.app.approve(this.browser, state),
            () -> this.app.approve(this.browser, state));

    assertThat(this.app.exchange(this.app.code(answers.first())).status()).isEqualTo(200);
    assertThat(answers.second().status()).isEqualTo(500);
    assertThat(answers.second().location()).isNull();
    assertThat(storedGrants()).isOne();
  }

  @Test
  void approvingInTwoTabsAtOnceGivesACodeInBoth() {
    String here = this.app.askForConsent(this.browser).get("state");
    String otherTab = this.app.askForConsent(this.browser).get("state");

    var answers =
        inLine(
            () -> this.app.approve(this.browser, here),
            () -> this.app.approve(this.browser, otherTab));

    assertThat(this.app.exchange(this.app.code(answers.first())).status()).isEqualTo(200);
    assertThat(this.app.exchange(this.app.code(answers.second())).status()).isEqualTo(200);
  }

  @Test
  void decliningAnApprovalThatWentThroughMeanwhileTakesNothingBack() {
    String state = this.app.askForConsent(this.browser).get("state");

    var calls =
        hold("SELECT 1 FROM g_oauth_authorization FOR UPDATE")
            .inOrder(
                () -> this.app.approve(this.browser, state),
                () -> this.app.decline(this.browser, state));

    assertThat(OAuthApp.parameters(calls.getLast().answer()))
        .containsEntry("error", "access_denied");
    assertThat(this.app.exchange(this.app.code(calls.getFirst().answer())).status()).isEqualTo(200);
  }

  private void assertExchangeIsRefusedAfter(String change) {
    String code = this.app.codeFor(this.browser);

    var exchanged =
        holdAlice()
            .during(
                () -> this.app.exchange(code), other -> other.update(change, this.alice.uuid()));

    assertRefusedGrant(exchanged);
    assertRefusedGrant(this.app.exchange(code));
  }

  private void assertApprovalDidNotHappen(Page answer) {
    assertThat(answer.status()).isEqualTo(500);
    assertThat(answer.location()).isNull();
    assertThat(approved(this.alice, this.wiki)).isFalse();
    assertThat(count("g_withdrawn_client_contact")).isOne();
    assertThat(count("g_data_deletion_request WHERE re_approved_at IS NULL")).isOne();
  }

  private RetractApprovalResponse retract() {
    return this.browser
        .rpc(AcceptedClientsServiceRpc.class)
        .retractApproval(RetractApprovalRequest.newBuilder().setClientUid(this.wiki.id()).build());
  }

  /** Not a full FOR UPDATE, so that nothing waits here only because of a foreign key. */
  private HeldLock holdAlice() {
    return hold("SELECT 1 FROM g_user WHERE user_id=? FOR NO KEY UPDATE", this.alice.uuid());
  }

  private record Answers<A, B>(A first, B second) {}

  /** Makes both calls wait for the account, and then lets them go in this order. */
  private <A, B> Answers<A, B> inLine(Callable<A> first, Callable<B> second) {
    this.browser.csrf();
    try (var lock = holdAlice()) {
      Background<A> earlier = lock.next(first);
      Background<B> later = lock.next(second);
      lock.commit();
      return new Answers<>(earlier.answer(), later.answer());
    }
  }
}
