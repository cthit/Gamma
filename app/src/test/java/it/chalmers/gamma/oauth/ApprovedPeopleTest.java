package it.chalmers.gamma.oauth;

import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.rpc.v1.AcceptedClientsServiceRpc;
import it.chalmers.gamma.rpc.v1.ClientUser;
import it.chalmers.gamma.rpc.v1.ClientsServiceRpc;
import it.chalmers.gamma.rpc.v1.GetClientRequest;
import it.chalmers.gamma.rpc.v1.RetractApprovalRequest;
import it.chalmers.gamma.testing.Browser;
import it.chalmers.gamma.testing.Given;
import it.chalmers.gamma.testing.Person;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Who approved a client, as its owner, administrators and the client itself see it. */
class ApprovedPeopleTest extends OAuthTest {

  private Person owner;
  private Person alice;
  private Given.Client project;

  @BeforeEach
  void aClientWithApprovals() {
    this.owner = given.member("owner");
    this.alice = given.member("alice");
    this.project = given.clientOf(this.owner, "Side project");
    given.approval(this.alice, this.project);
    given.approval(given.lockedMember("bruno"), this.project);
    given.approval(given.member("carol"), given.clientOf(this.owner, "Calendar"));
  }

  @Test
  void theOwnerSeesWhoApprovedThisClientButNobodyLocked() {
    assertThat(approvalsShownTo(signIn(this.owner)))
        .containsExactly(
            ClientUser.newBuilder()
                .setId(this.alice.id())
                .setNick("alice")
                .setFullName("Test 'alice' Person")
                .build());
  }

  @Test
  void administratorsAlsoSeeWhoIsLocked() {
    assertThat(approvalsShownTo(signIn(given.admin("admin"))))
        .extracting(ClientUser::getNick)
        .containsExactlyInAnyOrder("alice", "bruno");
  }

  @Test
  void theClientItselfNeverSeesAnyoneLocked() {
    var users = with(given.keyOf(this.project)).getJson("/api/client/v1/users");

    assertThat(users.status()).isEqualTo(200);
    assertThat(users.body()).contains("\"cid\":\"alice\"").doesNotContain("bruno", "carol");
  }

  @Test
  void whoeverRetractsDisappearsForTheClientAtOnce() {
    var key = given.keyOf(this.project);

    signIn(this.alice)
        .rpc(AcceptedClientsServiceRpc.class)
        .retractApproval(
            RetractApprovalRequest.newBuilder().setClientUid(this.project.id()).build());

    assertThat(with(key).getJson("/api/client/v1/users").body()).isEqualTo("[]");
    assertThat(with(key).getJson("/api/client/v1/users/" + this.alice.id()).status())
        .isEqualTo(404);
    assertThat(approvalsShownTo(signIn(this.owner))).isEmpty();
  }

  private List<ClientUser> approvalsShownTo(Browser browser) {
    return browser
        .rpc(ClientsServiceRpc.class)
        .getClient(GetClientRequest.newBuilder().setId(this.project.id()).build())
        .getClient()
        .getApprovalsList();
  }
}
