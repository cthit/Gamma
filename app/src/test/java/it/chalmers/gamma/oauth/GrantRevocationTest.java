package it.chalmers.gamma.oauth;

import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.rpc.v1.AcceptedClientsServiceRpc;
import it.chalmers.gamma.rpc.v1.AccountDeletionServiceRpc;
import it.chalmers.gamma.rpc.v1.ClientsServiceRpc;
import it.chalmers.gamma.rpc.v1.DeleteAccountRequest;
import it.chalmers.gamma.rpc.v1.DeleteClientRequest;
import it.chalmers.gamma.rpc.v1.DeleteUserRequest;
import it.chalmers.gamma.rpc.v1.PeopleServiceRpc;
import it.chalmers.gamma.rpc.v1.ResetSignInRequest;
import it.chalmers.gamma.rpc.v1.RetractApprovalRequest;
import it.chalmers.gamma.rpc.v1.SetUserLockedRequest;
import it.chalmers.gamma.testing.Browser;
import it.chalmers.gamma.testing.Given;
import it.chalmers.gamma.testing.Page;
import it.chalmers.gamma.testing.Person;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** What ends the access of a client. */
class GrantRevocationTest extends OAuthTest {

  private Person alice;
  private Browser browser;
  private Given.Client wiki;
  private OAuthApp app;
  private String token;
  private String code;

  @BeforeEach
  void theClientHasATokenAndACodeOfAlice() {
    this.alice = given.member("alice");
    this.browser = signIn(this.alice);
    this.wiki = given.officialClient("Wiki");
    this.app = app(this.wiki);
    this.token = this.app.tokensFor(this.browser).access();
    this.code = this.app.codeFor(this.browser);
  }

  @Test
  void retractingTheApproval() {
    retract();

    assertAccessEnded();
    assertThat(storedGrants()).isZero();
  }

  @Test
  void approvingAgainDoesNotBringBackWhatWasRetracted() {
    retract();

    String fresh = this.app.tokensFor(this.browser).access();

    assertAccessEnded();
    assertThat(works(this.app, fresh)).isTrue();
  }

  @Test
  void retractingLeavesOtherClientsAndOtherPeopleAlone() {
    var calendar = app(given.officialClient("Calendar"));
    String otherClient = calendar.tokensFor(this.browser).access();
    String otherPerson = this.app.tokensFor(signIn(given.member("bruno"))).access();

    retract();

    assertAccessEnded();
    assertThat(works(calendar, otherClient)).isTrue();
    assertThat(works(this.app, otherPerson)).isTrue();
  }

  @Test
  void anApprovalThatIsGoneEndsTheAccessEvenWhenTheGrantsWereLeft() {
    app(given.officialClient("Calendar")).tokensFor(this.browser);
    given.approval(given.member("bruno"), this.wiki);

    db.update(
        "DELETE FROM g_user_approval WHERE user_id=? AND client_uid=?",
        this.alice.uuid(),
        this.wiki.uuid());

    assertAccessEnded();
  }

  @Test
  void lockingTheAccountAndUnlockingItDoesNotBringTheAccessBack() {
    var admin = signIn(given.admin("admin")).rpc(PeopleServiceRpc.class);
    var lock = SetUserLockedRequest.newBuilder().setId(this.alice.id());

    admin.setUserLocked(lock.setLocked(true).build());
    assertAccessEnded();
    admin.setUserLocked(lock.setLocked(false).build());

    assertAccessEnded();
    assertThat(approved(this.alice, this.wiki)).isTrue();
    this.app.tokensFor(signIn(this.alice));
  }

  @Test
  void aLockedAccountHasNoAccessEvenWhenItsGrantsWereLeft() {
    db.update("UPDATE g_user SET locked=true WHERE user_id=?", this.alice.uuid());

    assertAccessEnded();
  }

  @Test
  void endingAllSessions() {
    var admin = signIn(given.admin("admin")).rpc(PeopleServiceRpc.class);
    String otherPerson = this.app.tokensFor(signIn(given.member("bruno"))).access();

    admin.resetSignIn(ResetSignInRequest.newBuilder().setId(this.alice.id()).build());

    assertAccessEnded();
    assertThat(storedGrants()).isOne();
    assertThat(works(this.app, otherPerson)).isTrue();
  }

  @Test
  void grantsFromBeforeAllSessionsEndedAreWorthlessEvenWhenTheyWereLeft() {
    db.update("UPDATE g_user SET sessions_revoked_at=now() WHERE user_id=?", this.alice.uuid());

    assertAccessEnded();
    assertThat(storedGrants()).isEqualTo(2);
  }

  @Test
  void signingOutOfGammaDoesNotSignOutOfTheClient() {
    this.browser.post("/logout");

    assertThat(works(this.app, this.token)).isTrue();
    assertThat(this.app.exchange(this.code).status()).isEqualTo(200);
  }

  @Test
  void anAccountThatNowNeedsMoreToSignInHasToDoSoAgain() {
    given.adminRights(this.alice);

    assertAccessEnded();
  }

  @Test
  void deletingTheOwnAccount() {
    this.browser
        .rpc(AccountDeletionServiceRpc.class)
        .deleteAccount(DeleteAccountRequest.newBuilder().setPassword(Given.PASSWORD).build());

    assertAccessEnded();
    assertThat(storedGrants()).isZero();
  }

  @Test
  void deletingTheOwnerOfAClientEndsTheAccessOfEveryoneToIt() {
    var bruno = given.member("bruno");
    var project = app(given.clientOf(bruno, "Side project"));
    String throughProject = project.tokensFor(this.browser).access();
    var admin = signIn(given.admin("admin")).rpc(PeopleServiceRpc.class);

    admin.deleteUser(DeleteUserRequest.newBuilder().setId(bruno.id()).build());

    assertThat(works(project, throughProject)).isFalse();
    assertThat(works(this.app, this.token)).isTrue();
    assertThat(storedGrants()).isEqualTo(2);
  }

  @Test
  void deletingTheClient() {
    var calendar = app(given.officialClient("Calendar"));
    String otherClient = calendar.tokensFor(this.browser).access();
    var admin = signIn(given.admin("admin")).rpc(ClientsServiceRpc.class);

    admin.deleteClient(DeleteClientRequest.newBuilder().setId(this.wiki.id()).build());

    assertThat(works(this.app, this.token)).isFalse();
    assertThat(this.app.exchange(this.code).status()).isEqualTo(401);
    assertThat(works(calendar, otherClient)).isTrue();
    assertThat(storedGrants()).isOne();
  }

  @Test
  void theClientRevokesItsToken() {
    assertThat(this.app.revoke(this.token).status()).isEqualTo(200);

    assertThat(works(this.app, this.token)).isFalse();
    assertThat(isActive(this.token)).isFalse();
    assertThat(this.app.revoke(this.token).status()).isEqualTo(200);
    assertThat(this.app.exchange(this.code).status()).isEqualTo(200);
  }

  @Test
  void theClientRevokesACodeItDidNotUse() {
    assertThat(this.app.revoke(this.code).status()).isEqualTo(200);
    assertThat(this.app.revoke(this.code).status()).isEqualTo(200);

    assertRefusedGrant(this.app.exchange(this.code));
    assertThat(works(this.app, this.token)).isTrue();
  }

  @Test
  void revokingAUsedCodeLeavesTheTokenItGave() {
    String fromCode = this.app.tokens(this.app.exchange(this.code)).access();

    assertThat(this.app.revoke(this.code).status()).isEqualTo(200);

    assertThat(works(this.app, fromCode)).isTrue();
  }

  @Test
  void revokingSomethingUnknownIsFine() {
    assertThat(this.app.revoke("made-up").status()).isEqualTo(200);

    assertThat(works(this.app, this.token)).isTrue();
  }

  @Test
  void aClientCannotRevokeTheTokensOfAnother() {
    var answer = app(given.officialClient("Calendar")).revoke(this.token);

    assertThat(answer.status()).isEqualTo(400);
    assertThat(OAuthApp.json(answer)).isEqualTo(Map.of("error", "invalid_client"));
    assertThat(works(this.app, this.token)).isTrue();
  }

  @Test
  void introspectionTellsWhetherATokenWorks() {
    var works = introspect(this.token);
    retract();
    var ended = introspect(this.token);

    assertThat(works)
        .containsEntry("active", true)
        .containsEntry("sub", this.alice.id())
        .containsEntry("client_id", this.wiki.clientId())
        .containsEntry("scope", "openid profile")
        .containsEntry("token_type", "Bearer");
    assertThat(ended).isEqualTo(Map.of("active", false));
  }

  private void retract() {
    this.browser
        .rpc(AcceptedClientsServiceRpc.class)
        .retractApproval(RetractApprovalRequest.newBuilder().setClientUid(this.wiki.id()).build());
  }

  private void assertAccessEnded() {
    Page info = this.app.userInfo(this.token);
    assertThat(info.status()).isEqualTo(401);
    assertThat(OAuthApp.json(info)).isEqualTo(Map.of("error", "invalid_token"));
    assertRefusedGrant(this.app.exchange(this.code));
  }

  private Map<String, Object> introspect(String token) {
    return OAuthApp.json(this.app.post("/oauth2/introspect", List.of("token", token)));
  }

  private boolean isActive(String token) {
    return introspect(token).get("active").equals(true);
  }

  private static boolean works(OAuthApp app, String token) {
    return app.userInfo(token).status() == 200;
  }
}
