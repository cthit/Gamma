package it.chalmers.gamma.groups;

import static it.chalmers.gamma.groups.Requests.outcome;
import static it.chalmers.gamma.groups.Requests.superGroup;
import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.rpc.v1.DeleteSuperGroupRequest;
import it.chalmers.gamma.rpc.v1.DeleteSuperGroupResponse;
import it.chalmers.gamma.rpc.v1.SuperGroupsServiceRpc;
import it.chalmers.gamma.testing.GammaTest;
import it.chalmers.gamma.testing.Person;
import it.chalmers.gamma.testing.Refused;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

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
  private UUID client;
  private SuperGroupsServiceRpc superGroups;

  @BeforeEach
  void digitAndAClient() {
    this.alice = this.given.admin("alice");
    this.digit = this.given.superGroup("digit", "committee");
    this.client = this.given.officialClient("calendar").uuid();
    this.superGroups = signIn(this.alice).rpc(SuperGroupsServiceRpc.class);
  }

  @Test
  void anUnusedSuperGroupIsDeletedWithItsDescription() {
    int texts = db.queryForObject("SELECT count(*) FROM g_text", Integer.class);

    delete(digit);

    assertNotFound(refused(() -> superGroups.getSuperGroup(superGroup(digit))));
    assertThat(db.queryForObject("SELECT count(*) FROM g_text", Integer.class))
        .isEqualTo(texts - 1);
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
    giveAuthority(db, digit);

    assertKept(refused(() -> delete(digit)), HAS_GROUPS);
  }

  @Test
  void aSuperGroupThatAuthoritiesAreGivenToIsKept() {
    giveAuthority(db, digit);
    restrictTo(db, digit);

    assertKept(refused(() -> delete(digit)), HAS_AUTHORITIES);
  }

  @Test
  void theOnlySuperGroupThatMaySignInToAClientIsKept() {
    restrictTo(db, digit);

    assertKept(refused(() -> delete(digit)), KEEPS_OTHERS_OUT);
    assertThat(allowed()).containsExactly(digit);
  }

  @Test
  void aSuperGroupIsDeletedWhenAnotherStillKeepsTheClientClosed() {
    var styrit = given.superGroup("styrit", "board");
    restrictTo(db, digit, styrit);

    delete(digit);

    assertThat(allowed()).containsExactly(styrit);
    assertKept(refused(() -> delete(styrit)), KEEPS_OTHERS_OUT, styrit);
  }

  @Test
  void anAuthorityOfAPostInTheSuperGroupDisappearsWithIt() {
    giveAuthority(db);
    db.update(
        """
        INSERT INTO g_client_authority_super_group_post(client_uid,authority_name,super_group_id,post_id,created_at)
        VALUES(?,'editor',?,?,now())
        """,
        client,
        digit,
        given.post("Chairman"));

    delete(digit);

    assertThat(
            db.queryForObject(
                "SELECT count(*) FROM g_client_authority_super_group_post", Integer.class))
        .isZero();
    assertThat(db.queryForObject("SELECT count(*) FROM g_client_authority", Integer.class)).isOne();
  }

  @Test
  void theLastTwoSuperGroupsOfAClientAreNotDeletedAtTheSameTime() throws Exception {
    var styrit = given.superGroup("styrit", "board");
    restrictTo(db, digit, styrit);
    var other = signIn(alice).rpc(SuperGroupsServiceRpc.class);

    // Each deletion has decided that the other super group keeps the client closed when it waits.
    try (var lock = hold("SELECT 1 FROM g_client_restriction_super_group FOR UPDATE")) {
      var first = inBackground(() -> delete(digit));
      var second =
          inBackground(() ->
              other.deleteSuperGroup(
                  DeleteSuperGroupRequest.newBuilder().setId(styrit.toString()).build()));
      lock.awaitWaiters(2);
      lock.commit();

      assertThat(List.of(outcome(first::answer), outcome(second::answer)))
          .containsExactlyInAnyOrder("ok", "failed_precondition");
    }
    assertThat(allowed()).hasSize(1);
  }

  @Test
  void aSuperGroupThatGetsAGroupWhileItIsDeletedIsKept() throws Exception {
    assertKeptWhenMeanwhile(
        HAS_GROUPS,
        other ->
            other.update(
                """
                INSERT INTO g_group(group_id,e_name,pretty_name,super_group_id,version,created_at,updated_at)
                VALUES(gen_random_uuid(),'digit-25','digit',?,1,now(),now())
                """,
                digit));
  }

  @Test
  void aSuperGroupThatGetsAnAuthorityWhileItIsDeletedIsKept() throws Exception {
    assertKeptWhenMeanwhile(HAS_AUTHORITIES, other -> giveAuthority(other, digit));
  }

  @Test
  void aSuperGroupThatAClientIsRestrictedToWhileItIsDeletedIsKept() throws Exception {
    assertKeptWhenMeanwhile(KEEPS_OTHERS_OUT, other -> restrictTo(other, digit));
    assertThat(allowed()).containsExactly(digit);
  }

  private void assertKeptWhenMeanwhile(String text, Consumer<JdbcTemplate> change)
      throws Exception {
    try (var other = hold("SELECT 1")) {
      change.accept(other.db());
      var delete = inBackground(() -> delete(digit));
      other.awaitWaiter();
      other.commit();

      assertKept(refused(delete::answer), text);
    }
  }

  private DeleteSuperGroupResponse delete(UUID id) {
    return superGroups.deleteSuperGroup(
        DeleteSuperGroupRequest.newBuilder().setId(id.toString()).build());
  }

  private void giveAuthority(JdbcTemplate db, UUID... superGroups) {
    db.update(
        "INSERT INTO g_client_authority(client_uid,authority_name,created_at) VALUES(?,'editor',now())",
        client);
    for (UUID id : superGroups) {
      db.update(
          "INSERT INTO g_client_authority_super_group(client_uid,authority_name,super_group_id,created_at) VALUES(?,'editor',?,now())",
          client,
          id);
    }
  }

  private void restrictTo(JdbcTemplate db, UUID... superGroups) {
    db.update(
        "INSERT INTO g_client_restriction(client_uid,restriction_id,created_at) VALUES(?,?,now())",
        client,
        client);
    for (UUID id : superGroups) {
      db.update(
          "INSERT INTO g_client_restriction_super_group(restriction_id,super_group_id,created_at) VALUES(?,?,now())",
          client,
          id);
    }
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
