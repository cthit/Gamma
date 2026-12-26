package it.chalmers.gamma.oauth;

import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.rpc.v1.AcceptedClient;
import it.chalmers.gamma.rpc.v1.AcceptedClientsServiceRpc;
import it.chalmers.gamma.rpc.v1.ClientOwnerContact;
import it.chalmers.gamma.rpc.v1.DismissContactReminderRequest;
import it.chalmers.gamma.rpc.v1.GetAcceptedClientsRequest;
import it.chalmers.gamma.rpc.v1.GetAcceptedClientsResponse;
import it.chalmers.gamma.rpc.v1.RetractApprovalRequest;
import it.chalmers.gamma.testing.Browser;
import it.chalmers.gamma.testing.Given;
import it.chalmers.gamma.testing.Person;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class AcceptedClientsTest extends OAuthTest {

  private Person alice;
  private Person bruno;
  private Browser browser;
  private Given.Client wiki;
  private Given.Client project;

  @BeforeEach
  void anOfficialAndAPersonalClient() {
    this.alice = given.member("alice");
    this.bruno = given.member("bruno");
    this.browser = signIn(this.alice);
    this.wiki = given.officialClient("Wiki");
    this.project = given.clientOf(this.bruno, "Side project");
  }

  @Test
  void onlyTheOwnApprovalsAreListedWithTheirEnglishDescription() {
    given.approval(this.alice, this.wiki);
    given.approval(this.alice, this.project);
    given.approval(this.bruno, given.officialClient("Calendar"));

    var page = page();

    assertThat(page.getAcceptedClientsList())
        .containsExactlyInAnyOrder(
            shown(this.wiki, "Wiki", "The client Wiki"),
            shown(this.project, "Side project", "The client Side project"));
    assertThat(page.getWithdrawnContactsList()).isEmpty();
  }

  @Test
  void aClientIsListedOnceItWasApproved() {
    assertThat(page().getAcceptedClientsList()).isEmpty();

    app(this.wiki).codeFor(this.browser);

    assertThat(page().getAcceptedClientsList())
        .extracting(AcceptedClient::getName)
        .containsExactly("Wiki");
  }

  @Test
  void retractingFromAnOfficialClientAsksItToDeleteTheData() {
    given.approval(this.alice, this.wiki);
    given.approval(this.alice, this.project);
    given.approval(this.bruno, this.wiki);

    retract(this.wiki);

    assertThat(page().getAcceptedClientsList())
        .extracting(AcceptedClient::getName)
        .containsExactly("Side project");
    assertThat(page().getWithdrawnContactsList()).isEmpty();
    assertThat(approved(this.bruno, this.wiki)).isTrue();
    assertThat(
            db.queryForMap(
                "SELECT user_id,client_uid,cid,client_name,reason,re_approved_at,cleared_at FROM g_data_deletion_request"))
        .containsEntry("user_id", this.alice.uuid())
        .containsEntry("client_uid", this.wiki.uuid())
        .containsEntry("cid", "alice")
        .containsEntry("client_name", "Wiki")
        .containsEntry("reason", "APPROVAL_REVOKED")
        .containsEntry("re_approved_at", null)
        .containsEntry("cleared_at", null);
  }

  @Test
  void retractingTwiceAsksToDeleteTheDataOnce() {
    given.approval(this.alice, this.wiki);

    retract(this.wiki);
    retract(this.wiki);

    assertThat(deletionRequests()).isOne();
  }

  @Test
  void approvingAgainIsNotedAndTheNextRetractionAsksOnceMore() {
    given.approval(this.alice, this.wiki);
    retract(this.wiki);

    app(this.wiki).codeFor(this.browser);

    assertThat(reApprovals()).containsExactly(true);
    retract(this.wiki);
    assertThat(reApprovals()).containsExactly(true, false);
  }

  @Test
  void retractingWithoutAnApprovalAsksNobodyToDeleteAnything() {
    retract(this.wiki);
    retract(this.project);

    assertThat(deletionRequests()).isZero();
    assertThat(page().getWithdrawnContactsList()).isEmpty();
  }

  @Test
  void retractingFromAPersonalClientRemindsAliceToWriteToItsOwner() {
    given.approval(this.alice, this.project);

    retract(this.project);
    retract(this.project);

    assertThat(page().getAcceptedClientsList()).isEmpty();
    assertThat(page().getWithdrawnContactsList())
        .containsExactly(shown(this.project, "Side project", "The client Side project"));
    assertThat(page().getClientOwnersList())
        .extracting(ClientOwnerContact::getEmail)
        .containsExactly("bruno@example.org");
    assertThat(deletionRequests()).isZero();
  }

  @Test
  void retractingWhileAPersonalClientIsDeletedLeavesNoReminder() {
    given.approval(this.alice, this.project);

    hold("DELETE FROM g_client WHERE client_uid=? RETURNING client_uid", this.project.uuid())
        .during(() -> retract(this.project));

    assertThat(count("g_user_approval")).isZero();
    assertThat(count("g_withdrawn_client_contact")).isZero();
    assertThat(deletionRequests()).isZero();
  }

  @Test
  void retractionWaitsForTheOfficialClientBeforeRemovingApprovalsOrGrants() {
    given.approval(this.alice, this.wiki);
    given.grant(this.alice, this.wiki);

    hold("SELECT 1 FROM g_client WHERE client_uid=? FOR UPDATE", this.wiki.uuid())
        .during(
            () -> retract(this.wiki),
            held -> {
              held.execute(
                  "LOCK TABLE g_user_approval, g_oauth_authorization IN SHARE MODE NOWAIT");
              assertThat(approved(this.alice, this.wiki)).isTrue();
              assertThat(storedGrants()).isOne();
            });

    assertThat(approved(this.alice, this.wiki)).isFalse();
    assertThat(storedGrants()).isZero();
    assertThat(deletionRequests()).isOne();
  }

  @Test
  void aReminderCanBeDismissed() {
    given.contactReminder(this.alice, this.project);
    given.contactReminder(this.bruno, this.project);
    var calendar = given.clientOf(this.bruno, "Calendar");
    given.contactReminder(this.alice, calendar);

    dismiss(this.project);

    assertThat(page().getWithdrawnContactsList())
        .extracting(AcceptedClient::getName)
        .containsExactly("Calendar");
    assertThat(page().getClientOwners(0).getClientsList()).containsExactly("Calendar");
    dismiss(calendar);
    assertThat(page().getClientOwnersList()).isEmpty();
    assertThat(
            db.queryForObject("SELECT user_id::text FROM g_withdrawn_client_contact", String.class))
        .isEqualTo(this.bruno.id());
  }

  @Test
  void approvingAgainRemovesTheReminder() {
    given.contactReminder(this.alice, this.project);

    app(this.project).codeFor(this.browser);

    assertThat(page().getWithdrawnContactsList()).isEmpty();
    assertThat(page().getAcceptedClientsList()).hasSize(1);
  }

  @Test
  void ownersAreListedOnceEachWithAMailThatIsReadyToSend() {
    given.approval(this.alice, this.wiki);
    given.approval(this.alice, this.project);
    given.contactReminder(this.alice, given.clientOf(this.bruno, "calendar"));
    given.contactReminder(this.alice, given.clientOf(given.member("adam"), "Bakery"));

    var owners = page().getClientOwnersList();

    assertThat(owners)
        .extracting(ClientOwnerContact::getName)
        .containsExactly("Test 'adam' Person", "Test 'bruno' Person");
    var contact = owners.getLast();
    assertThat(contact.getEmail()).isEqualTo("bruno@example.org");
    assertThat(contact.getClientsList()).containsExactly("calendar", "Side project");
    assertThat(contact.getMailto())
        .startsWith("mailto:bruno@example.org?subject=")
        .doesNotContain("+");
    assertThat(URLDecoder.decode(contact.getMailto(), StandardCharsets.UTF_8))
        .isEqualTo(
            ("mailto:bruno@example.org?subject=Delete my data from calendar, Side project&body="
                    + """
                    Hi Test,

                    Please delete all personal data you have about me in calendar, Side project.

                    My Gamma user id is %s and my cid is alice.

                    Thanks,
                    Test
                    """
                        .formatted(this.alice.id()))
                .replace("\n", "\r\n"));
  }

  @Test
  void aLockedOwnerIsOnlyKnownByTheirEmail() {
    given.contactReminder(this.alice, this.project);
    db.update("UPDATE g_user SET locked=true WHERE user_id=?", this.bruno.uuid());

    var contact = page().getClientOwners(0);

    assertThat(contact.getName()).isEqualTo("bruno@example.org");
    assertThat(contact.getEmail()).isEqualTo("bruno@example.org");
    assertThat(contact.getMailto()).contains("body=Hi%2C").doesNotContain("Person");
  }

  @Test
  void aRetractionThatFailsHalfwayDidNotHappen() {
    given.approval(this.alice, this.wiki);
    given.approval(this.alice, this.project);
    var app = app(this.project);
    String token = app.tokensFor(this.browser).access();
    app(this.wiki).codeFor(this.browser);

    try (var _ = failing("DELETE ON g_oauth_authorization")) {
      assertThat(refused(() -> retract(this.wiki)).code()).isEqualTo("internal");
      assertThat(refused(() -> retract(this.project)).code()).isEqualTo("internal");
    }

    assertThat(page().getAcceptedClientsList()).hasSize(2);
    assertThat(page().getWithdrawnContactsList()).isEmpty();
    assertThat(deletionRequests()).isZero();
    assertThat(app.userInfo(token).status()).isEqualTo(200);
    retract(this.wiki);
    retract(this.project);
    assertThat(deletionRequests()).isOne();
    assertThat(page().getWithdrawnContactsList()).hasSize(1);
    assertThat(storedGrants()).isZero();
  }

  @Test
  void someoneSignedOutRetractsNothing() {
    given.approval(this.alice, this.wiki);
    this.browser.post("/logout");

    var refused = refused(() -> retract(this.wiki));

    assertThat(refused.code()).isEqualTo("unauthenticated");
    assertThat(approved(this.alice, this.wiki)).isTrue();
  }

  @Test
  void anAddressThatIsNotAClientIsNotFound() {
    var clients = this.browser.rpc(AcceptedClientsServiceRpc.class);

    var retract =
        refused(() ->
            clients.retractApproval(
                RetractApprovalRequest.newBuilder().setClientUid("nonsense").build()));
    var dismiss =
        refused(() ->
            clients.dismissContactReminder(
                DismissContactReminderRequest.newBuilder().setClientUid("nonsense").build()));

    assertThat(retract.code()).isEqualTo("not_found");
    assertThat(retract.text()).isEqualTo("Not found");
    assertThat(dismiss.code()).isEqualTo("not_found");
    assertThat(dismiss.text()).isEqualTo("Not found");
  }

  @Test
  void manyClientsTakeNoMoreQueries() {
    for (int i = 0; i < 20; i++) {
      given.approval(this.alice, given.officialClient("Official " + i));
      given.contactReminder(this.alice, given.clientOf(this.bruno, "Personal " + i));
    }

    var page = withinQueries(11, this::page);

    assertThat(page.getAcceptedClientsList()).hasSize(20);
    assertThat(page.getWithdrawnContactsList()).hasSize(20);
  }

  private GetAcceptedClientsResponse page() {
    return this.browser
        .rpc(AcceptedClientsServiceRpc.class)
        .getAcceptedClients(GetAcceptedClientsRequest.getDefaultInstance());
  }

  private void retract(Given.Client client) {
    this.browser
        .rpc(AcceptedClientsServiceRpc.class)
        .retractApproval(RetractApprovalRequest.newBuilder().setClientUid(client.id()).build());
  }

  private void dismiss(Given.Client client) {
    this.browser
        .rpc(AcceptedClientsServiceRpc.class)
        .dismissContactReminder(
            DismissContactReminderRequest.newBuilder().setClientUid(client.id()).build());
  }

  private static AcceptedClient shown(Given.Client client, String name, String description) {
    return AcceptedClient.newBuilder()
        .setClientUid(client.id())
        .setName(name)
        .setDescription(description)
        .build();
  }

  private int deletionRequests() {
    return count("g_data_deletion_request");
  }

  private List<Boolean> reApprovals() {
    return db.queryForList(
        "SELECT re_approved_at IS NOT NULL FROM g_data_deletion_request ORDER BY created_at",
        Boolean.class);
  }
}
