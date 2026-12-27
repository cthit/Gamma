package it.chalmers.gamma.groups;

import static it.chalmers.gamma.groups.Requests.superGroupFields;
import static it.chalmers.gamma.groups.Requests.update;
import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.rpc.v1.AlumniDecision;
import it.chalmers.gamma.rpc.v1.ClientsServiceRpc;
import it.chalmers.gamma.rpc.v1.DeleteClientRequest;
import it.chalmers.gamma.rpc.v1.DeleteSuperGroupRequest;
import it.chalmers.gamma.rpc.v1.DeleteUserRequest;
import it.chalmers.gamma.rpc.v1.PeopleServiceRpc;
import it.chalmers.gamma.rpc.v1.ReviewAlumniSuggestionRequest;
import it.chalmers.gamma.rpc.v1.SuperGroupsServiceRpc;
import it.chalmers.gamma.testing.Background;
import it.chalmers.gamma.testing.GammaTest;
import it.chalmers.gamma.testing.Given;
import it.chalmers.gamma.testing.Person;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class YearbookLockOrderTest extends GammaTest {
  private static final UUID FIRST = new UUID(0, 1);
  private static final UUID SECOND = new UUID(0, 2);

  private Person admin;
  private SuperGroupsServiceRpc superGroups;

  @BeforeEach
  void signInAsAdmin() {
    this.admin = given.admin("admin");
    this.superGroups = signIn(this.admin).rpc(SuperGroupsServiceRpc.class);
  }

  @Test
  void linkingToAnEarlierGroupWhileAnAuthorityChecksBothGroups() {
    given.superGroup(FIRST, "digit", "committee");
    given.superGroup(SECOND, "didit", "alumni");

    whileAnAuthorityChecksBothGroups(() ->
        this.superGroups.updateSuperGroup(
            update(SECOND, 1, superGroupFields("didit", "alumni").setAlumniOf(FIRST.toString()))));

    assertThat(linkedAlumni()).isOne();
  }

  @Test
  void acceptingASuggestionWhileAnAuthorityChecksBothGroups() {
    given.superGroup(FIRST, "digit", "committee");
    given.superGroup(SECOND, "didit", "alumni");
    given.group("digit-25", "digit", SECOND, 2025, null);
    var connect =
        ReviewAlumniSuggestionRequest.newBuilder()
            .setAlumniId(SECOND.toString())
            .setVersion(1)
            .setCurrentId(FIRST.toString())
            .setCurrentVersion(1)
            .setDecision(AlumniDecision.ALUMNI_DECISION_CONNECT)
            .build();

    whileAnAuthorityChecksBothGroups(() -> this.superGroups.reviewAlumniSuggestion(connect));

    assertThat(linkedAlumni()).isOne();
  }

  @Test
  void removingALinkWhileAnAuthorityChecksBothGroups() {
    link(SECOND, FIRST);

    whileAnAuthorityChecksBothGroups(() ->
        this.superGroups.updateSuperGroup(
            update(SECOND, 1, superGroupFields("didit", "alumni").setAlumniOf(""))));

    assertThat(linkedAlumni()).isZero();
  }

  @Test
  void deletingTheAlumniGroupWhileAnAuthorityChecksBothGroups() {
    link(SECOND, FIRST);

    whileAnAuthorityChecksBothGroups(this::deleteSecond);

    assertThat(count("g_super_group")).isOne();
  }

  @Test
  void deletingTheCurrentGroupWhileAnAuthorityChecksBothGroups() {
    link(FIRST, SECOND);

    whileAnAuthorityChecksBothGroups(this::deleteSecond);

    assertThat(count("g_super_group")).isOne();
    assertThat(linkedAlumni()).isZero();
  }

  @Test
  void aSuperGroupAndAClientUsingItForAccessAndAnAuthorityCanBeDeletedTogether() {
    var client = given.officialClient("Wiki");
    var clients = signIn(this.admin).rpc(ClientsServiceRpc.class);
    var delete = DeleteClientRequest.newBuilder().setId(client.id()).build();

    deleteSuperGroupAndClient(client, () -> clients.deleteClient(delete));
  }

  @Test
  void aSuperGroupAndTheOwnerOfARestrictedClientCanBeDeletedTogether() {
    var owner = given.member("alice");
    var client = given.clientOf(owner, "Calendar");
    var people = signIn(this.admin).rpc(PeopleServiceRpc.class);
    var delete = DeleteUserRequest.newBuilder().setId(owner.id()).build();

    deleteSuperGroupAndClient(client, () -> people.deleteUser(delete));

    assertThat(count("g_user WHERE user_id=?", owner.uuid())).isZero();
  }

  private void deleteSuperGroupAndClient(Given.Client client, Runnable removeClient) {
    given.superGroup(FIRST, "digit", "committee");
    given.superGroup(SECOND, "prit", "committee");
    given.restriction(client, FIRST, SECOND);
    given.authorityOfPost(client, "board", SECOND, given.post("chair"));

    var removals =
        hold(
                "SELECT 1 FROM g_client_restriction_super_group WHERE super_group_id=? FOR UPDATE",
                SECOND)
            .inOrder(this::deleteSecond, removeClient);

    assertThat(removals).extracting(Background::outcome).containsExactly("done", "done");
    assertThat(count("g_super_group WHERE super_group_id=?", SECOND)).isZero();
    assertThat(count("g_client")).isZero();
    assertThat(count("g_client_authority_super_group_post")).isZero();
    assertThat(count("g_client_restriction_super_group")).isZero();
  }

  private void link(UUID alumni, UUID current) {
    given.superGroup(current, "digit", "committee");
    given.superGroup(alumni, "didit", "alumni");
    db.update("UPDATE g_super_group SET alumni_of=? WHERE super_group_id=?", current, alumni);
  }

  private void deleteSecond() {
    this.superGroups.deleteSuperGroup(
        DeleteSuperGroupRequest.newBuilder().setId(SECOND.toString()).build());
  }

  private int linkedAlumni() {
    return count("g_super_group WHERE alumni_of IS NOT NULL");
  }

  private void whileAnAuthorityChecksBothGroups(Runnable change) {
    String reference = "SELECT 1 FROM g_super_group WHERE super_group_id=? FOR KEY SHARE";
    hold(reference, FIRST)
        .during(change, other -> other.queryForObject(reference, Integer.class, SECOND));
  }
}
