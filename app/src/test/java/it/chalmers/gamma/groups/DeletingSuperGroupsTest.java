package it.chalmers.gamma.groups;

import static it.chalmers.gamma.groups.Requests.superGroup;
import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.rpc.v1.DeleteSuperGroupRequest;
import it.chalmers.gamma.rpc.v1.DeleteSuperGroupResponse;
import it.chalmers.gamma.rpc.v1.SuperGroupsServiceRpc;
import it.chalmers.gamma.testing.Background;
import it.chalmers.gamma.testing.GammaTest;
import it.chalmers.gamma.testing.Given;
import it.chalmers.gamma.testing.Person;
import it.chalmers.gamma.testing.Refused;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class DeletingSuperGroupsTest extends GammaTest {

  private static final String HAS_GROUPS =
      "The super group has groups. Delete them before deleting the super group.";
  private static final String HAS_AUTHORITIES =
      "Client authorities still use this super group. Remove it from them before deleting the"
          + " super group.";
  private static final String KEEPS_OTHERS_OUT =
      "Only members of this super group may sign in to some clients. Without it, everyone could,"
          + " so delete those clients first.";

  private Person alice;
  private UUID digit;
  private Given.Client client;
  private SuperGroupsServiceRpc superGroups;

  @BeforeEach
  void digitAndAClient() {
    this.alice = this.given.admin("alice");
    this.digit = this.given.superGroup("digit", "committee");
    this.client = this.given.officialClient("calendar");
    this.superGroups = signIn(this.alice).rpc(SuperGroupsServiceRpc.class);
  }

  @Test
  void anUnusedSuperGroupIsDeletedWithItsDescription() {
    int texts = count("g_text");

    delete(digit);

    assertNotFound(refused(() -> superGroups.getSuperGroup(superGroup(digit))));
    assertThat(count("g_text")).isEqualTo(texts - 1);
  }

  @Test
  void aSuperGroupThatDoesNotExistIsNotFound() {
    assertNotFound(refused(() -> delete(UUID.randomUUID())));
    assertNotFound(
        refused(() ->
            superGroups.deleteSuperGroup(
                DeleteSuperGroupRequest.newBuilder().setId("digit").build())));
  }

  @Test
  void aSuperGroupWithGroupsIsKept() {
    given.group("digit-25", digit);
    given.authorityOfSuperGroup(client, "editor", digit);

    assertKept(refused(() -> delete(digit)), HAS_GROUPS);
  }

  @Test
  void aSuperGroupThatAuthoritiesAreGivenToIsKept() {
    given.authorityOfSuperGroup(client, "editor", digit);
    given.restriction(client, digit);

    assertKept(refused(() -> delete(digit)), HAS_AUTHORITIES);
  }

  @Test
  void theOnlySuperGroupThatMaySignInToAClientIsKept() {
    given.restriction(client, digit);

    assertKept(refused(() -> delete(digit)), KEEPS_OTHERS_OUT);
    assertThat(allowed()).containsExactly(digit);
  }

  @Test
  void aSuperGroupIsDeletedWhenAnotherStillKeepsTheClientClosed() {
    var styrit = given.superGroup("styrit", "board");
    given.restriction(client, digit, styrit);

    delete(digit);

    assertThat(allowed()).containsExactly(styrit);
    assertKept(refused(() -> delete(styrit)), KEEPS_OTHERS_OUT, styrit);
  }

  @Test
  void anAuthorityOfAPostInTheSuperGroupDisappearsWithIt() {
    given.authorityOfPost(client, "editor", digit, given.post("Chairman"));

    delete(digit);

    assertThat(count("g_client_authority_super_group_post")).isZero();
    assertThat(count("g_client_authority")).isOne();
  }

  @Test
  void theLastTwoSuperGroupsOfAClientAreNotDeletedAtTheSameTime() {
    var styrit = given.superGroup("styrit", "board");
    given.restriction(client, digit, styrit);

    // Each deletion has decided that the other super group keeps the client closed when it waits.
    var lock = hold("SELECT 1 FROM g_client_restriction_super_group FOR UPDATE");
    var deletions = lock.inOrder(() -> delete(digit), () -> delete(styrit));

    assertThat(deletions)
        .extracting(Background::outcome)
        .containsExactlyInAnyOrder("done", "failed_precondition");
    assertThat(allowed()).hasSize(1);
  }

  @Test
  void aSuperGroupThatGetsAGroupWhileItIsDeletedIsKept() {
    assertKeptWhenMeanwhile(HAS_GROUPS, other -> other.group("digit-25", digit));
  }

  @Test
  void aSuperGroupThatGetsAnAuthorityWhileItIsDeletedIsKept() {
    assertKeptWhenMeanwhile(
        HAS_AUTHORITIES, other -> other.authorityOfSuperGroup(client, "editor", digit));
  }

  @Test
  void aSuperGroupThatAClientIsRestrictedToWhileItIsDeletedIsKept() {
    assertKeptWhenMeanwhile(KEEPS_OTHERS_OUT, other -> other.restriction(client, digit));
    assertThat(allowed()).containsExactly(digit);
  }

  private void assertKeptWhenMeanwhile(String text, Consumer<Given> change) {
    var other = hold(db -> change.accept(new Given(db)));

    assertKept(refused(() -> other.during(() -> delete(digit))), text);
  }

  private DeleteSuperGroupResponse delete(UUID id) {
    return superGroups.deleteSuperGroup(
        DeleteSuperGroupRequest.newBuilder().setId(id.toString()).build());
  }

  private List<UUID> allowed() {
    return db.queryForList(
        "SELECT super_group_id FROM g_client_restriction_super_group", UUID.class);
  }

  private void assertKept(Refused refused, String text) {
    assertKept(refused, text, digit);
  }

  private void assertKept(Refused refused, String text, UUID superGroup) {
    assertThat(refused.code()).isEqualTo("failed_precondition");
    assertThat(refused.text()).isEqualTo(text);
    assertThat(superGroups.getSuperGroup(superGroup(superGroup)).getAdmin().getVersion()).isOne();
  }

  private static void assertNotFound(Refused refused) {
    assertThat(refused.code()).isEqualTo("not_found");
    assertThat(refused.text()).isEqualTo("Super group not found");
  }
}
