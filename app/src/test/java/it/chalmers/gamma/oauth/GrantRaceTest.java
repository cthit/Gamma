package it.chalmers.gamma.oauth;

import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.rpc.v1.AcceptedClientsServiceRpc;
import it.chalmers.gamma.rpc.v1.PeopleServiceRpc;
import it.chalmers.gamma.rpc.v1.RetractApprovalRequest;
import it.chalmers.gamma.rpc.v1.RetractApprovalResponse;
import it.chalmers.gamma.rpc.v1.SetUserLockedRequest;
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
  void anExchangeThatComesAfterTheRetractionIsRefused() throws Exception {
    String code = this.app.codeFor(this.browser);

    var exchanged = inLine(this::retract, () -> this.app.exchange(code)).second();

    assertRefusedGrant(exchanged);
    assertThat(storedGrants()).isZero();
  }

  @Test
  void aTokenFromAnExchangeThatComesBeforeTheRetractionStopsWorking() throws Exception {
    String code = this.app.codeFor(this.browser);

    var exchanged = inLine(() -> this.app.exchange(code), this::retract).first();

    assertThat(this.app.userInfo(this.app.tokens(exchanged).access()).status()).isEqualTo(401);
    assertThat(storedGrants()).isZero();
  }

  @Test
  void anExchangeDuringTheRetractionIsRefusedEvenWhenAliceApprovesAgain() throws Exception {
    String code = this.app.codeFor(this.browser);

    Page exchanged;
    try (var lock = holdAlice()) {
      var exchange = inBackground(() -> this.app.exchange(code));
      lock.awaitWaiter();
      lock.db().update("DELETE FROM g_oauth_authorization");
      lock.db().update("DELETE FROM g_user_approval");
      lock.db()
          .update(
              "INSERT INTO g_user_approval(user_id,client_uid,created_at) VALUES(?,?,now())",
              this.alice.uuid(),
              this.wiki.uuid());
      lock.commit();
      exchanged = exchange.answer();
    }

    assertRefusedGrant(exchanged);
    assertThat(storedGrants()).isZero();
  }

  @Test
  void anExchangeThatComesAfterTheApprovalIsGoneIsRefused() throws Exception {
    assertExchangeIsRefusedAfter("DELETE FROM g_user_approval WHERE user_id=?");
  }

  @Test
  void anExchangeThatComesAfterAllSessionsEndedIsRefused() throws Exception {
    assertExchangeIsRefusedAfter("UPDATE g_user SET sessions_revoked_at=now() WHERE user_id=?");
  }

  @Test
  void anExchangeThatComesAfterTheAccountWasLockedIsRefused() throws Exception {
    assertExchangeIsRefusedAfter("UPDATE g_user SET locked=true WHERE user_id=?");
  }

  @Test
  void anExchangeThatComesAfterTheAccountWasDeletedIsRefused() throws Exception {
    assertExchangeIsRefusedAfter("DELETE FROM g_user WHERE user_id=?");
  }

  @Test
  void anExchangeDoesNotReviveAGrantThatExpiredMeanwhile() throws Exception {
    assertExchangeIsRefusedAfter(
        "UPDATE g_oauth_authorization SET expires_at=now() WHERE user_id=?");
  }

  @Test
  void anExchangeThatComesAfterAliceLeftTheGroupIsRefused() throws Exception {
    var digit = given.superGroup("digit", "committee");
    given.membership(this.alice, given.group("digit-25", digit), given.post("Member"));
    restrict(this.wiki, digit);

    assertExchangeIsRefusedAfter("DELETE FROM g_membership WHERE user_id=?");
  }

  @Test
  void anExchangeWaitsForTheClientToBeDeletedAndIsRefused() throws Exception {
    String code = this.app.codeFor(this.browser);

    Page exchanged;
    try (var lock =
        hold("SELECT 1 FROM g_client WHERE client_uid=? FOR UPDATE", this.wiki.uuid())) {
      var exchange = inBackground(() -> this.app.exchange(code));
      lock.awaitWaiter();
      lock.db().update("DELETE FROM g_client WHERE client_uid=?", this.wiki.uuid());
      lock.commit();
      exchanged = exchange.answer();
    }

    assertRefusedGrant(exchanged);
    assertThat(storedGrants()).isZero();
  }

  @Test
  void aRevokedCodeIsNotExchangedMeanwhile() throws Exception {
    String code = this.app.codeFor(this.browser);

    var answers = inLine(() -> this.app.revoke(code), () -> this.app.exchange(code));

    assertThat(answers.first().status()).isEqualTo(200);
    assertRefusedGrant(answers.second());
  }

  @Test
  void aCodeThatIsExchangedFirstIsNotRevokedAnymore() throws Exception {
    String code = this.app.codeFor(this.browser);

    var answers = inLine(() -> this.app.exchange(code), () -> this.app.revoke(code));

    assertThat(answers.second().status()).isEqualTo(200);
    String token = this.app.tokens(answers.first()).access();
    assertThat(this.app.userInfo(token).status()).isEqualTo(200);
  }

  @Test
  void revokingATokenThatAliceRetractsMeanwhileDoesNotBringItBack() throws Exception {
    String token = this.app.tokensFor(this.browser).access();

    var answers = inLine(this::retract, () -> this.app.revoke(token));

    assertThat(answers.second().status()).isEqualTo(200);
    assertThat(storedGrants()).isZero();
  }

  @Test
  void revokingATokenWhileAllSessionsEndIsStillRecorded() throws Exception {
    String token = this.app.tokensFor(this.browser).access();

    Page revoked;
    try (var lock = holdAlice()) {
      var revocation = inBackground(() -> this.app.revoke(token));
      lock.awaitWaiter();
      lock.db()
          .update("UPDATE g_user SET sessions_revoked_at=now() WHERE user_id=?", this.alice.uuid());
      lock.commit();
      revoked = revocation.answer();
    }

    assertThat(revoked.status()).isEqualTo(200);
  }

  @Test
  void aNewCodeWaitsForTheRetractionAndIsRefused() throws Exception {
    given.approval(this.alice, this.wiki);

    var answer = inLine(this::retract, () -> this.app.authorize(this.browser)).second();

    assertThat(answer.status()).isEqualTo(500);
    assertThat(answer.location()).isNull();
    assertThat(storedGrants()).isZero();
  }

  @Test
  void aQuestionThatWaitedForTheAccountToBeLockedIsNotAsked() throws Exception {
    var admin = signIn(given.admin("admin")).rpc(PeopleServiceRpc.class);
    var lockAlice = SetUserLockedRequest.newBuilder().setId(this.alice.id()).setLocked(true);

    var answer =
        inLine(() -> admin.setUserLocked(lockAlice.build()), () -> this.app.authorize(this.browser))
            .second();

    assertThat(answer.status()).isEqualTo(500);
    assertThat(storedGrants()).isZero();
  }

  @Test
  void anApprovalThatComesAfterTheRetractionIsRefused() throws Exception {
    withdrawnEarlier(this.alice, this.wiki);
    String state = this.app.askForConsent(this.browser).get("state");

    var answer = inLine(this::retract, () -> this.app.approve(this.browser, state)).second();

    assertApprovalDidNotHappen(answer);
    assertThat(storedGrants()).isZero();
  }

  @Test
  void anApprovalThatComesAfterAllSessionsEndedIsRefused() throws Exception {
    withdrawnEarlier(this.alice, this.wiki);
    String state = this.app.askForConsent(this.browser).get("state");

    Page answer;
    try (var lock = holdAlice()) {
      var approval = inBackground(() -> this.app.approve(this.browser, state));
      lock.awaitWaiter();
      lock.db()
          .update("UPDATE g_user SET sessions_revoked_at=now() WHERE user_id=?", this.alice.uuid());
      lock.commit();
      answer = approval.answer();
    }

    assertApprovalDidNotHappen(answer);
  }

  @Test
  void approvingTwiceAtOnceGivesOneCode() throws Exception {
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
  void decliningAnApprovalThatWentThroughMeanwhileTakesNothingBack() throws Exception {
    String state = this.app.askForConsent(this.browser).get("state");

    Page declined;
    Page approved;
    try (var lock = hold("SELECT 1 FROM g_oauth_authorization FOR UPDATE")) {
      var approval = inBackground(() -> this.app.approve(this.browser, state));
      lock.awaitWaiter();
      var refusal = inBackground(() -> this.app.decline(this.browser, state));
      lock.awaitWaiters(2);
      lock.commit();
      approved = approval.answer();
      declined = refusal.answer();
    }

    assertThat(OAuthApp.parameters(declined)).containsEntry("error", "access_denied");
    assertThat(this.app.exchange(this.app.code(approved)).status()).isEqualTo(200);
  }

  private void assertExchangeIsRefusedAfter(String change) throws Exception {
    String code = this.app.codeFor(this.browser);

    Page exchanged;
    try (var lock = holdAlice()) {
      var exchange = inBackground(() -> this.app.exchange(code));
      lock.awaitWaiter();
      lock.db().update(change, this.alice.uuid());
      lock.commit();
      exchanged = exchange.answer();
    }

    assertRefusedGrant(exchanged);
    assertRefusedGrant(this.app.exchange(code));
  }

  private void assertApprovalDidNotHappen(Page answer) {
    assertThat(answer.status()).isEqualTo(500);
    assertThat(answer.location()).isNull();
    assertThat(approved(this.alice, this.wiki)).isFalse();
    assertThat(db.queryForObject("SELECT count(*) FROM g_withdrawn_client_contact", Integer.class))
        .isOne();
    assertThat(
            db.queryForObject(
                "SELECT count(*) FROM g_data_deletion_request WHERE re_approved_at IS NULL",
                Integer.class))
        .isOne();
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
  private <A, B> Answers<A, B> inLine(Callable<A> first, Callable<B> second) throws Exception {
    this.browser.csrf();
    try (var lock = holdAlice()) {
      var one = inBackground(first);
      lock.awaitWaiter();
      var two = inBackground(second);
      lock.awaitWaiters(2);
      lock.commit();
      return new Answers<>(one.answer(), two.answer());
    }
  }
}
