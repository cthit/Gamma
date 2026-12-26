package it.chalmers.gamma.deletion;

import static it.chalmers.gamma.rpc.v1.DataDeletionReason.DATA_DELETION_REASON_ACCOUNT_DELETED;
import static it.chalmers.gamma.rpc.v1.DataDeletionReason.DATA_DELETION_REASON_APPROVAL_RETRACTED;
import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import it.chalmers.gamma.rpc.v1.AcceptedClientsServiceRpc;
import it.chalmers.gamma.rpc.v1.AccountDeletionServiceRpc;
import it.chalmers.gamma.rpc.v1.DataDeletionServiceRpc;
import it.chalmers.gamma.rpc.v1.DeleteAccountRequest;
import it.chalmers.gamma.rpc.v1.DeleteUserRequest;
import it.chalmers.gamma.rpc.v1.GetDataDeletionRequest;
import it.chalmers.gamma.rpc.v1.OpenDataDeletionRequest;
import it.chalmers.gamma.rpc.v1.PeopleServiceRpc;
import it.chalmers.gamma.rpc.v1.RetractApprovalRequest;
import it.chalmers.gamma.testing.Browser;
import it.chalmers.gamma.testing.GammaTest;
import it.chalmers.gamma.testing.Given;
import it.chalmers.gamma.testing.Person;
import java.net.URLDecoder;
import java.net.URLEncoder;
import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Official clients must delete data about someone who leaves them or Gamma. */
class RecordingTest extends GammaTest {

  private Person alice;
  private Given.Client official;
  private Given.Client personal;
  private Browser browser;

  @BeforeEach
  void aMemberWhoUsesTwoClients() {
    alice = given.member("alice");
    official = given.officialClient("Official");
    personal = given.clientOf(given.member("owner"), "Personal");
    given.approval(alice, official);
    given.approval(alice, personal);
    browser = signIn(alice);
  }

  @Test
  void retractingTheApprovalOfAnOfficialClientAsksForDeletion() {
    given.approval(alice, given.officialClient("Still used"));

    retract(official);

    assertThat(open())
        .extracting(
            OpenDataDeletionRequest::getUserId,
            OpenDataDeletionRequest::getCid,
            OpenDataDeletionRequest::getClientUid,
            OpenDataDeletionRequest::getClientName,
            OpenDataDeletionRequest::getReason,
            OpenDataDeletionRequest::getCreatedOn)
        .containsExactly(
            tuple(
                alice.id(),
                "alice",
                official.id(),
                "Official",
                DATA_DELETION_REASON_APPROVAL_RETRACTED,
                Requests.today().toString()));
  }

  @Test
  void deletingTheOwnAccountAsksEveryOfficialClient() {
    var second = given.officialClient("Second");
    given.approval(alice, second);
    given.approval(given.member("bruno"), given.officialClient("Not used by alice"));

    browser
        .rpc(AccountDeletionServiceRpc.class)
        .deleteAccount(DeleteAccountRequest.newBuilder().setPassword(Given.PASSWORD).build());

    assertThat(open())
        .extracting(
            OpenDataDeletionRequest::getUserId,
            OpenDataDeletionRequest::getCid,
            OpenDataDeletionRequest::getClientName,
            OpenDataDeletionRequest::getReason)
        .containsExactlyInAnyOrder(
            tuple(alice.id(), "alice", "Official", DATA_DELETION_REASON_ACCOUNT_DELETED),
            tuple(alice.id(), "alice", "Second", DATA_DELETION_REASON_ACCOUNT_DELETED));
  }

  @Test
  void anAccountDeletedByAnAdminAsksThemToo() {
    signIn(given.admin("root"))
        .rpc(PeopleServiceRpc.class)
        .deleteUser(DeleteUserRequest.newBuilder().setId(alice.id()).build());

    assertThat(open())
        .extracting(OpenDataDeletionRequest::getClientName, OpenDataDeletionRequest::getReason)
        .containsExactly(tuple("Official", DATA_DELETION_REASON_ACCOUNT_DELETED));
  }

  @Test
  void aClientApprovedWhileTheAccountIsDeletedIsAskedToo() {
    var late = given.officialClient("Late");
    var admin = signIn(given.admin("root")).rpc(PeopleServiceRpc.class);

    hold(other -> new Given(other).approval(alice, late))
        .during(() -> admin.deleteUser(DeleteUserRequest.newBuilder().setId(alice.id()).build()));

    assertThat(open())
        .extracting(OpenDataDeletionRequest::getClientName)
        .containsExactlyInAnyOrder("Official", "Late");
  }

  @Test
  void anAccountThatIsNotDeletedAfterAllAsksForNothing() {
    var refused =
        refused(() ->
            browser
                .rpc(AccountDeletionServiceRpc.class)
                .deleteAccount(DeleteAccountRequest.newBuilder().setPassword("wrong").build()));

    assertThat(refused.fields()).containsKey("password");
    assertThat(open()).isEmpty();
  }

  @Test
  void aRequestOutlivesTheClientAndItsName() {
    retract(official);
    db.update("UPDATE g_client SET pretty_name='Renamed' WHERE client_uid=?", official.uuid());
    db.update("DELETE FROM g_client WHERE client_uid=?", official.uuid());

    assertThat(open())
        .extracting(OpenDataDeletionRequest::getClientName)
        .containsExactly("Official");
  }

  @Test
  void approvingAgainIsNotedButTheRequestStays() {
    var bruno = given.member("bruno");
    given.approval(bruno, official);
    signIn(bruno).rpc(AcceptedClientsServiceRpc.class).retractApproval(retraction(official.id()));
    var other = given.officialClient("Other");
    given.approval(alice, other);
    retract(other);
    retract(official);

    approveAgain();

    assertThat(open())
        .extracting(
            OpenDataDeletionRequest::getCid,
            OpenDataDeletionRequest::getClientName,
            OpenDataDeletionRequest::getReApprovedOn)
        .containsExactlyInAnyOrder(
            tuple("bruno", "Official", ""),
            tuple("alice", "Other", ""),
            tuple("alice", "Official", Requests.today().toString()));
  }

  @Test
  void whenTheyApprovedAgainStaysAsItWasFirstNoted() {
    retract(official);
    approveAgain();
    db.update("UPDATE g_data_deletion_request SET re_approved_at=re_approved_at-INTERVAL '3 days'");
    retract(official);

    approveAgain();

    assertThat(open())
        .extracting(OpenDataDeletionRequest::getReApprovedOn)
        .containsExactly(Requests.daysAgo(3).toString(), Requests.today().toString());
  }

  private void approveAgain() {
    String query =
        "response_type=code&client_id=%s&scope=openid%%20profile&redirect_uri=%s&state=s&code_challenge=%s&code_challenge_method=S256"
            .formatted(
                official.clientId(),
                URLEncoder.encode(official.redirectUri(), UTF_8),
                "E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM");
    var consent = browser.get("/oauth2/authorize?" + query).location();
    assertThat(consent).contains("/oauth2/consent?");
    var state = Pattern.compile("[?&]state=([^&]+)").matcher(consent);
    assertThat(state.find()).isTrue();

    var answer =
        browser.post(
            "/oauth2/authorize",
            "client_id",
            official.clientId(),
            "state",
            URLDecoder.decode(state.group(1), UTF_8),
            "scope",
            "profile");

    assertThat(answer.location()).startsWith(official.redirectUri() + "?code=");
  }

  private void retract(Given.Client client) {
    retract(client.id());
  }

  private void retract(String client) {
    browser.rpc(AcceptedClientsServiceRpc.class).retractApproval(retraction(client));
  }

  private static RetractApprovalRequest retraction(String client) {
    return RetractApprovalRequest.newBuilder().setClientUid(client).build();
  }

  private List<OpenDataDeletionRequest> open() {
    return signIn(given.admin("adm" + letters()))
        .rpc(DataDeletionServiceRpc.class)
        .getDataDeletion(GetDataDeletionRequest.getDefaultInstance())
        .getOpenRequestsList();
  }

  private static String letters() {
    return UUID.randomUUID().toString().replaceAll("[^a-f]", "").concat("aaaaaa").substring(0, 6);
  }
}
