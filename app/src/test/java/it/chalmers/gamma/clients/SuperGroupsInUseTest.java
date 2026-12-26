package it.chalmers.gamma.clients;

import static it.chalmers.gamma.clients.Requests.page;
import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.rpc.v1.DeleteSuperGroupRequest;
import it.chalmers.gamma.rpc.v1.DeleteSuperGroupTypeRequest;
import it.chalmers.gamma.rpc.v1.SuperGroupTypesServiceRpc;
import it.chalmers.gamma.rpc.v1.SuperGroupsServiceRpc;
import it.chalmers.gamma.testing.Browser;
import it.chalmers.gamma.testing.GammaTest;
import it.chalmers.gamma.testing.Given;
import it.chalmers.gamma.testing.Refused;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Super groups and types that a client or an api key needs are not deleted. */
class SuperGroupsInUseTest extends GammaTest {

  private static final String ONLY_RESTRICTION =
      "Only members of this super group may sign in to some clients. Without it, everyone could,"
          + " so delete those clients first.";
  private static final String HAS_AUTHORITIES =
      "Client authorities still use this super group. Remove it from them before deleting the"
          + " super group.";
  private static final String KEYS_USE_TYPE =
      "API keys still use this type. Remove it from their settings before deleting it.";

  private Browser admin;
  private UUID digit;
  private Given.Client client;

  @BeforeEach
  void signInAsAdmin() {
    this.admin = signIn(given.admin("admin"));
    this.digit = given.superGroup("digit", "committee");
    this.client = given.officialClient("official");
  }

  @Test
  void theOnlySuperGroupThatAClientIsRestrictedToStays() {
    restrict(this.digit);

    assertInUse(refused(() -> deleteSuperGroup(this.digit)), ONLY_RESTRICTION);

    assertThat(page(this.admin, this.client.id()).getRestrictionsList()).hasSize(1);
  }

  @Test
  void oneOfTwoSuperGroupsThatAClientIsRestrictedToMayGo() {
    var armit = given.superGroup("armit", "committee");
    restrict(this.digit, armit);

    deleteSuperGroup(this.digit);

    assertThat(page(this.admin, this.client.id()).getRestrictionsList())
        .extracting(group -> group.getId())
        .containsExactly(armit.toString());
    assertInUse(refused(() -> deleteSuperGroup(armit)), ONLY_RESTRICTION);
  }

  @Test
  void ofTwoAdminsWhoDeleteTheLastTwoRestrictionsOnlyOneSucceeds() throws Exception {
    var armit = given.superGroup("armit", "committee");
    restrict(this.digit, armit);
    var otherAdmin = signIn(given.admin("otheradmin"));

    var refusals = new ArrayList<Refused>();
    try (var lock = hold("SELECT 1 FROM g_super_group FOR UPDATE")) {
      var one = inBackground(() -> deleteSuperGroup(this.digit));
      var other = inBackground(() -> deleteSuperGroup(armit, otherAdmin));
      lock.awaitWaiters(2).commit();
      for (var deletion : List.of(one, other)) {
        try {
          deletion.answer();
        } catch (Refused refused) {
          refusals.add(refused);
        }
      }
    }

    assertThat(refusals).hasSize(1);
    assertInUse(refusals.getFirst(), ONLY_RESTRICTION);
    assertThat(page(this.admin, this.client.id()).getRestrictionsList()).hasSize(1);
  }

  @Test
  void aSuperGroupWithAnAuthorityStays() {
    new StoredAuthorities(db, this.client).add("staff").giveSuperGroup("staff", this.digit);

    assertInUse(refused(() -> deleteSuperGroup(this.digit)), HAS_AUTHORITIES);

    assertThat(page(this.admin, this.client.id()).getAuthorities(0).getSuperGroupsList())
        .hasSize(1);
  }

  @Test
  void aSuperGroupThatIsGivenAnAuthorityMeanwhileStays() throws Exception {
    new StoredAuthorities(db, this.client).add("staff");

    try (var other = hold("SELECT 1")) {
      new StoredAuthorities(other.db(), this.client).giveSuperGroup("staff", this.digit);
      var deletion = inBackground(() -> deleteSuperGroup(this.digit));
      other.awaitWaiter().commit();

      assertInUse(refused(deletion::answer), HAS_AUTHORITIES);
    }
    assertThat(db.queryForList("SELECT 1 FROM g_super_group")).hasSize(1);
  }

  @Test
  void anAuthorityOfOnlyAPostGoesWithItsSuperGroup() {
    new StoredAuthorities(db, this.client)
        .add("staff")
        .givePost("staff", this.digit, given.post("Chairman"));

    deleteSuperGroup(this.digit);

    var staff = page(this.admin, this.client.id()).getAuthorities(0);
    assertThat(staff.getName()).isEqualTo("staff");
    assertThat(staff.getSuperGroupPostsList()).isEmpty();
  }

  @Test
  void aTypeThatAnApiKeyReadsStays() {
    given.apiKey("INFO", "board");
    given.apiKey("ACCOUNT_SCAFFOLD", "society");

    assertInUse(refused(() -> deleteType("board")), KEYS_USE_TYPE);
    assertInUse(refused(() -> deleteType("society")), KEYS_USE_TYPE);

    assertThat(db.queryForList("SELECT 1 FROM g_api_key_to_super_group_type")).hasSize(2);
  }

  @Test
  void aTypeThatAnApiKeyStartsToReadMeanwhileStays() throws Exception {
    given.superGroupType("board");
    given.apiKey("INFO");

    try (var other =
        hold(
            """
            INSERT INTO g_api_key_to_super_group_type(settings_id,super_group_type_name,created_at)
            SELECT settings_id,'board',now() FROM g_api_key_settings RETURNING 1
            """)) {
      var deletion = inBackground(() -> deleteType("board"));
      other.awaitWaiter().commit();

      assertInUse(refused(deletion::answer), KEYS_USE_TYPE);
    }
    assertThat(db.queryForList("SELECT 1 FROM g_api_key_to_super_group_type")).hasSize(1);
  }

  private Void deleteSuperGroup(UUID id) {
    return deleteSuperGroup(id, this.admin);
  }

  private static Void deleteSuperGroup(UUID id, Browser admin) {
    admin
        .rpc(SuperGroupsServiceRpc.class)
        .deleteSuperGroup(DeleteSuperGroupRequest.newBuilder().setId(id.toString()).build());
    return null;
  }

  private Void deleteType(String type) {
    this.admin
        .rpc(SuperGroupTypesServiceRpc.class)
        .deleteSuperGroupType(DeleteSuperGroupTypeRequest.newBuilder().setType(type).build());
    return null;
  }

  private void restrict(UUID... superGroups) {
    db.update(
        "INSERT INTO g_client_restriction(client_uid,restriction_id,created_at) VALUES(?,?,now())",
        this.client.uuid(),
        UUID.randomUUID());
    for (UUID superGroup : superGroups) {
      db.update(
          "INSERT INTO g_client_restriction_super_group(restriction_id,super_group_id,created_at) VALUES(?,?,now())",
          this.client.uuid(),
          superGroup);
    }
  }

  private static void assertInUse(Refused refused, String text) {
    assertThat(refused.code()).isEqualTo("failed_precondition");
    assertThat(refused.text()).isEqualTo(text);
  }
}
