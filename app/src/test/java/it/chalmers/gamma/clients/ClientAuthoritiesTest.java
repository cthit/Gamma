package it.chalmers.gamma.clients;

import static it.chalmers.gamma.clients.Requests.clients;
import static it.chalmers.gamma.clients.Requests.deleteAuthority;
import static it.chalmers.gamma.clients.Requests.newAuthority;
import static it.chalmers.gamma.clients.Requests.nobody;
import static it.chalmers.gamma.clients.Requests.page;
import static it.chalmers.gamma.clients.Requests.people;
import static it.chalmers.gamma.clients.Requests.post;
import static it.chalmers.gamma.clients.Requests.superGroup;
import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.rpc.v1.ClientAuthority;
import it.chalmers.gamma.rpc.v1.ClientAuthorityMembers;
import it.chalmers.gamma.rpc.v1.ClientSuperGroup;
import it.chalmers.gamma.rpc.v1.ClientUser;
import it.chalmers.gamma.rpc.v1.ClientsServiceRpc;
import it.chalmers.gamma.testing.Browser;
import it.chalmers.gamma.testing.GammaTest;
import it.chalmers.gamma.testing.Given;
import it.chalmers.gamma.testing.Person;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class ClientAuthoritiesTest extends GammaTest {

  private Person alice;
  private Given.Client client;
  private Browser browser;
  private ClientsServiceRpc owner;

  @BeforeEach
  void aliceOwnsAClient() {
    this.alice = given.member("alice");
    this.client = given.clientOf(this.alice, "own");
    this.browser = signIn(this.alice);
    this.owner = clients(this.browser);
  }

  @Test
  void aNewAuthorityGetsItsMembersAtOnce() {
    var digit = given.committee("digit");
    var armit = given.committee("armit");
    var chairman = given.post("Chairman");

    this.owner.createClientAuthority(
        newAuthority(
            this.client.id(),
            "staff",
            people(this.alice)
                .mergeFrom(superGroup(digit).build())
                .mergeFrom(post(armit, chairman).build())));

    var staff = authorities().getFirst();
    assertThat(staff.getName()).isEqualTo("staff");
    assertThat(staff.getUsersList()).extracting(ClientUser::getNick).containsExactly("alice");
    assertThat(staff.getSuperGroupsList())
        .extracting(ClientSuperGroup::getPrettyName)
        .containsExactly("digit");
    assertThat(staff.getSuperGroupPostsList())
        .extracting(pair -> pair.getSuperGroup().getPrettyName() + " " + pair.getPost().getEnName())
        .containsExactly("armit Chairman");
  }

  @Test
  void aMemberChosenTwiceIsAddedOnce() {
    var digit = given.committee("digit");
    var chairman = given.post("Chairman");
    var members =
        people(this.alice)
            .mergeFrom(superGroup(digit).build())
            .mergeFrom(post(digit, chairman).build())
            .build();

    this.owner.createClientAuthority(
        newAuthority(this.client.id(), "staff", members.toBuilder().mergeFrom(members)));

    var staff = authorities().getFirst();
    assertThat(staff.getUsersList()).hasSize(1);
    assertThat(staff.getSuperGroupsList()).hasSize(1);
    assertThat(staff.getSuperGroupPostsList()).hasSize(1);
  }

  @Test
  void anAuthorityMayHaveNobody() {
    this.owner.createClientAuthority(newAuthority(this.client.id(), "staff", nobody()));

    assertThat(authorities())
        .containsExactly(ClientAuthority.newBuilder().setName("staff").build());
  }

  @Test
  void anAuthorityIsNamedOncePerClient() {
    var other = given.clientOf(this.alice, "other");
    this.owner.createClientAuthority(newAuthority(this.client.id(), "staff", people(this.alice)));
    this.owner.createClientAuthority(newAuthority(other.id(), "staff", nobody()));

    var refused =
        refused(() ->
            this.owner.createClientAuthority(newAuthority(this.client.id(), "staff", nobody())));

    assertThat(refused.code()).isEqualTo("invalid_argument");
    assertThat(refused.fields())
        .isEqualTo(
            Map.of("name", "An authority with the name 'staff' already exists for this client"));
    assertThat(authorities().getFirst().getUsersList()).hasSize(1);
  }

  @Test
  void aNameThatIsTakenMeanwhileIsReportedAsTaken() {
    var refused =
        refused(() ->
            hold(
                    "INSERT INTO g_client_authority(client_uid,authority_name,created_at) VALUES(?,'staff',now()) RETURNING 1",
                    this.client.uuid())
                .during(() ->
                    this.owner.createClientAuthority(
                        newAuthority(this.client.id(), "staff", people(this.alice)))));

    assertThat(refused.fields())
        .isEqualTo(
            Map.of("name", "An authority with the name 'staff' already exists for this client"));
    assertThat(authorities().getFirst().getUsersList()).isEmpty();
  }

  @Test
  void deletingTheOwnerWhileGivingThemANewAuthorityRemovesTheClient() {
    var request = newAuthority(this.client.id(), "staff", people(this.alice));

    var refused =
        refused(() ->
            hold(this.alice)
                .during(
                    () -> this.owner.createClientAuthority(request),
                    other ->
                        other.update("DELETE FROM g_user WHERE user_id=?", this.alice.uuid())));

    assertThat(refused.code()).isEqualTo("not_found");
    assertThat(refused.text()).isEqualTo("This client was not found.");
    assertThat(count("g_client")).isZero();
    assertThat(count("g_client_authority")).isZero();
  }

  @Test
  void aNameIsLowercaseLettersAndDigits() {
    String wrong =
        "Authority name must only contain lowercase letters a-z and digits 0-9, and be between 2"
            + " and 30 characters long";

    assertThat(refusedName("")).isEqualTo(Map.of("name", "Cannot be empty"));
    assertThat(refusedName("a")).isEqualTo(Map.of("name", wrong));
    assertThat(refusedName("Staff")).isEqualTo(Map.of("name", wrong));
    assertThat(refusedName("staff\n")).isEqualTo(Map.of("name", wrong));
    assertThat(refusedName("a".repeat(31))).isEqualTo(Map.of("name", wrong));
    this.owner.createClientAuthority(newAuthority(this.client.id(), "a".repeat(30), nobody()));
    assertThat(authorities()).hasSize(1);
  }

  private Map<String, String> refusedName(String name) {
    return refused(
            () -> this.owner.createClientAuthority(newAuthority(this.client.id(), name, nobody())))
        .fields();
  }

  @Test
  void aMemberThatIsNoIdStopsTheWholeAuthority() {
    for (var members :
        List.of(
            people(this.alice).addUserIds(""),
            nobody().addUserIds("1-2-3-4-5"),
            nobody().addSuperGroupIds("digit"))) {
      assertNotCreated(members, "Choose who has the authority.");
    }
  }

  @Test
  void aMemberThatDoesNotExistStopsTheWholeAuthority() {
    var digit = given.committee("digit");
    var chairman = given.post("Chairman");
    var unknown = UUID.randomUUID();

    assertNotCreated(people(this.alice).addUserIds(unknown.toString()), "A user was not found.");
    assertNotCreated(superGroup(unknown), "A super group was not found.");
    assertNotCreated(post(unknown, chairman), "A super group was not found.");
    assertNotCreated(post(digit, unknown), "A post was not found.");

    this.owner.createClientAuthority(newAuthority(this.client.id(), "staff", people(this.alice)));
    assertThat(authorities()).hasSize(1);
  }

  private void assertNotCreated(ClientAuthorityMembers.Builder members, String message) {
    var refused =
        refused(() ->
            this.owner.createClientAuthority(newAuthority(this.client.id(), "staff", members)));
    assertThat(refused.code()).isEqualTo("invalid_argument");
    assertThat(refused.fields()).isEqualTo(Map.of("members", message));
    assertThat(authorities()).isEmpty();
  }

  @Test
  void anOwnerCannotFindOutThatALockedAccountExists() {
    var bruno = given.lockedMember("bruno");

    assertNotCreated(people(bruno), "A user was not found.");

    clients(signIn(given.admin("admin")))
        .createClientAuthority(newAuthority(this.client.id(), "staff", people(bruno)));
    assertThat(new StoredAuthorities(db, this.client).people("staff")).containsExactly("bruno");
  }

  @Test
  void aDeletedAuthorityTakesItsMembersWithIt() {
    given.authority(this.client, "staff", this.alice);
    given.authorityOfSuperGroup(this.client, "staff", given.committee("digit"));
    given.authority(this.client, "board", this.alice);

    this.owner.deleteClientAuthority(deleteAuthority(this.client.id(), "staff"));
    assertThat(authorities()).extracting(ClientAuthority::getName).containsExactly("board");

    this.owner.createClientAuthority(newAuthority(this.client.id(), "staff", nobody()));
    assertThat(authorities())
        .contains(ClientAuthority.newBuilder().setName("staff").build())
        .hasSize(2);
  }

  @Test
  void anAuthorityThatDoesNotExistIsNotDeleted() {
    given.authority(given.clientOf(this.alice, "other"), "staff");

    for (String name : List.of("staff", "", "Not a name")) {
      var refused =
          refused(() -> this.owner.deleteClientAuthority(deleteAuthority(this.client.id(), name)));
      assertThat(refused.code()).isEqualTo("not_found");
      assertThat(refused.text()).isEqualTo("This authority was not found.");
    }
  }

  private List<ClientAuthority> authorities() {
    return page(this.browser, this.client.id()).getAuthoritiesList();
  }
}
