package it.chalmers.gamma.groups.yearbook;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.entry;
import static org.assertj.core.api.Assertions.tuple;

import it.chalmers.gamma.rpc.v1.ClientAuthority;
import it.chalmers.gamma.rpc.v1.ClientAuthorityMembers;
import it.chalmers.gamma.rpc.v1.ClientSuperGroup;
import it.chalmers.gamma.rpc.v1.ClientUser;
import it.chalmers.gamma.rpc.v1.ClientsServiceRpc;
import it.chalmers.gamma.rpc.v1.CreateOfficialClientRequest;
import it.chalmers.gamma.rpc.v1.GetClientRequest;
import it.chalmers.gamma.rpc.v1.ListUserClientsRequest;
import it.chalmers.gamma.rpc.v1.SetClientAuthorityMembersRequest;
import it.chalmers.gamma.rpc.v1.UserOwnedClient;
import it.chalmers.gamma.testing.Browser;
import it.chalmers.gamma.testing.Given.ApiKey;
import it.chalmers.gamma.testing.Given.Client;
import it.chalmers.gamma.testing.Person;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/** What clients and their owners see of people and groups, and what it costs to look it up. */
class ClientsReadTheDirectoryTest extends YearbookSetup {

  private static final String USER = "/api/client/v1/users/";
  private static final String GROUPS_OF = "/api/client/v1/groups/for/";

  @Test
  void everyGroupIsListedOnceHoweverManyMembersItHas() {
    var digit = superGroup("digIT", "committee");
    var group = group("digIT24", digit, 2024, 2025);
    prettyName(group, "digIT");
    var empty = group("digIT23", digit, 2023, null);
    for (String cid : List.of("alice", "bella", "caesar"))
      given.membership(given.member(cid), group, given.post("Post of " + cid));

    var answer = clientKey(given.officialClient("calendar")).getJson("/api/client/v1/groups");

    assertThat(values(answer.body(), "id"))
        .containsExactlyInAnyOrder(
            group.toString(), digit.toString(), empty.toString(), digit.toString());
    assertThat(answer.body()).contains("\"prettyName\":\"digIT 24/25\"");
  }

  @Test
  void aClientSeesOnlyUnlockedPeopleWhoApproveIt() {
    var calendar = given.officialClient("calendar");
    var alice = given.member("alice");
    var bruno = given.lockedMember("bruno");
    var caesar = given.member("caesar");
    given.approval(alice, calendar);
    given.approval(bruno, calendar);
    given.approval(caesar, given.officialClient("other"));
    var client = clientKey(calendar);

    assertThat(client.getJson(USER + alice.id()).status()).isEqualTo(200);
    assertThat(client.getJson(GROUPS_OF + alice.id()).body()).isEqualTo("[]");
    for (Person hidden : List.of(bruno, caesar)) {
      for (String path : List.of(USER, GROUPS_OF)) {
        var answer = client.getJson(path + hidden.id());
        assertThat(answer.status()).isEqualTo(404);
        assertThat(answer.body())
            .isEqualTo(
                "{\"status\":404,\"error\":\"Not Found\",\"message\":\"User Not Found Or Unauthorized\"}");
      }
    }
  }

  @Test
  void anInfoKeySeesPeopleWithoutApprovalButOnlyGroupsOfItsTypes() {
    var alice = given.member("alice");
    var chairman = given.post("Chairman");
    given.membership(alice, group("digIT24", superGroup("digIT", "committee")), chairman);
    given.membership(alice, group("styrIT24", superGroup("styrIT", "board")), chairman);
    var website = with(given.apiKey("INFO", "board"));

    assertThat(values(website.getJson(USER + alice.id()).body(), "cid")).containsExactly("alice");
    assertThat(values(website.getJson(GROUPS_OF + alice.id()).body(), "type"))
        .containsExactly("board");
    assertThat(website.getJson(USER + given.lockedMember("bruno").id()).status()).isEqualTo(404);
  }

  @Test
  void otherKeysSeeNobody() {
    var alice = given.member("alice");

    for (ApiKey key : List.of(given.apiKey("ACCOUNT_SCAFFOLD"), given.apiKey("ALLOW_LIST"))) {
      assertThat(with(key).getJson(USER + alice.id()).status()).isEqualTo(404);
      assertThat(with(key).getJson(GROUPS_OF + alice.id()).status()).isEqualTo(404);
    }
  }

  @Test
  void aKeyWhoseClientIsMissingIsRefused() {
    var calendar = given.officialClient("calendar");
    var key = given.keyOf(calendar);
    db.update("UPDATE g_client_api_key SET api_key_id=NULL WHERE client_uid=?", calendar.uuid());

    assertThat(with(key).getJson("/api/client/v1/groups").status()).isEqualTo(401);
  }

  @Test
  void anAllowListKeyIsToldWhichCidsAlreadyHaveAnAccountEvenALockedOne() {
    given.member("alice");
    given.lockedMember("bruno");

    var answer =
        with(given.apiKey("ALLOW_LIST"))
            .postJson("/api/allow-list/v1", "{\"cids\":[\"alice\",\"unused\",\"bruno\"]}");

    assertThat(answer.status()).isEqualTo(206);
    assertThat(answer.body()).isEqualTo("[\"alice\",\"bruno\"]");
    assertThat(db.queryForList("SELECT cid FROM g_allow_list", String.class))
        .containsExactly("unused");
  }

  @Test
  void theListOfUserClientsShowsTheOwnersAndCostsTheSameForOneAsForMany() {
    var alice = given.member("alice");
    given.officialClient("official");
    var first = given.clientOf(alice, "first");
    var clients = admin().rpc(ClientsServiceRpc.class);
    var request = ListUserClientsRequest.getDefaultInstance();

    var one = withinQueries(4, () -> clients.listUserClients(request));

    assertThat(one.getClientsList())
        .extracting(
            client -> client.getClient().getId(),
            UserOwnedClient::getOwnerId,
            UserOwnedClient::getOwnerFullName,
            UserOwnedClient::getOwnerEmail)
        .containsExactly(tuple(first.id(), alice.id(), "Test 'alice' Person", "alice@example.org"));

    for (int i = 0; i < 20; i++)
      given.clientOf(given.member("owner" + (char) ('a' + i)), "client " + i);

    var many = withinQueries(4, () -> clients.listUserClients(request));

    assertThat(many.getClientsList()).extracting(UserOwnedClient::getOwnerEmail).hasSize(21);
    assertThat(many.getClientsList())
        .extracting(UserOwnedClient::getOwnerEmail)
        .doesNotHaveDuplicates();
  }

  @Test
  void aRestrictionToManySuperGroupsCostsTheSameAsToOne() {
    var clients = admin().rpc(ClientsServiceRpc.class);
    var superGroups = new ArrayList<UUID>();
    for (int i = 0; i < 7; i++) superGroups.add(superGroup("extra" + i, "committee"));
    superGroups.add(superGroups.getFirst());

    withinQueries(
        7, () -> clients.createOfficialClient(restricted("one", superGroups.subList(0, 1))));
    var many =
        withinQueries(7, () -> clients.createOfficialClient(restricted("many", superGroups)));

    var saved = clients.getClient(GetClientRequest.newBuilder().setId(many.getId()).build());
    assertThat(saved.getClient().getRestrictionsList())
        .extracting(ClientSuperGroup::getId)
        .containsExactlyInAnyOrderElementsOf(
            superGroups.stream().distinct().map(UUID::toString).toList());
  }

  @Test
  void aClientRestrictedToASuperGroupThatIsGoneIsNotCreated() {
    var clients = admin().rpc(ClientsServiceRpc.class);
    var superGroups = List.of(superGroup("digIT", "committee"), UUID.randomUUID());

    var refused = refused(() -> clients.createOfficialClient(restricted("gone", superGroups)));

    assertThat(refused.fields())
        .containsExactly(
            entry("restrictions", "A super group to restrict the client to was not found."));
    assertThat(db.queryForObject("SELECT count(*) FROM g_client", Integer.class)).isZero();
  }

  @Test
  void anAuthorityShowsAClientOnlyThoseWhoApproveItNow() {
    var calendar = given.officialClient("calendar");
    var alice = given.member("alice");
    var bruno = given.lockedMember("bruno");
    var caesar = given.member("caesar");
    authority(calendar, "staff", alice, bruno, caesar);
    given.approval(alice, calendar);
    given.approval(bruno, calendar);
    given.approval(caesar, given.officialClient("other"));
    var client = clientKey(calendar);
    String staff = "/api/client/v1/authorities/staff";

    var answer = withinQueries(5, () -> client.getJson(staff));

    assertThat(values(answer.body(), "cid")).containsExactly("alice");
    db.update("DELETE FROM g_user_approval WHERE user_id=?", alice.uuid());
    assertThat(client.getJson(staff).status()).isEqualTo(200);
    assertThat(values(client.getJson(staff).body(), "cid")).isEmpty();
  }

  @Test
  void anOwnerSeesEveryoneUnlockedInAnAuthorityAndKeepsTheLockedOnes() {
    var alice = given.member("alice");
    var client = given.clientOf(alice, "calendar");
    var bruno = given.lockedMember("bruno");
    var caesar = given.member("caesar");
    authority(client, "staff", bruno, caesar);
    var owner = signIn(alice).rpc(ClientsServiceRpc.class);
    var page = GetClientRequest.newBuilder().setId(client.id()).build();
    assertThat(staff(owner.getClient(page).getClient().getAuthorities(0)))
        .containsExactly("caesar");

    owner.setClientAuthorityMembers(
        SetClientAuthorityMembersRequest.newBuilder()
            .setClient(client.id())
            .setName("staff")
            .setLoadedMembers(ClientAuthorityMembers.newBuilder().addUserIds(caesar.id()))
            .setMembers(ClientAuthorityMembers.getDefaultInstance())
            .build());

    assertThat(staff(owner.getClient(page).getClient().getAuthorities(0))).isEmpty();
    assertThat(
            staff(
                admin().rpc(ClientsServiceRpc.class).getClient(page).getClient().getAuthorities(0)))
        .containsExactly("bruno");
  }

  @Test
  void aClientPageCostsTheSameHoweverManyPeopleHaveItsAuthorities() {
    var alice = given.member("alice");
    var client = given.clientOf(alice, "calendar");
    authority(client, "one", given.member("bella"));
    var many = new Person[20];
    for (int i = 0; i < many.length; i++) many[i] = given.member("staff" + (char) ('a' + i));
    var browser = signIn(alice);
    browser.csrf();
    var page = GetClientRequest.newBuilder().setId(client.id()).build();
    withinQueries(9, () -> browser.rpc(ClientsServiceRpc.class).getClient(page));

    authority(client, "many", many);

    var answer = withinQueries(9, () -> browser.rpc(ClientsServiceRpc.class).getClient(page));
    assertThat(answer.getClient().getAuthoritiesList())
        .extracting(ClientAuthority::getUsersCount)
        .containsExactlyInAnyOrder(1, 20);
  }

  private static List<String> staff(ClientAuthority authority) {
    return authority.getUsersList().stream().map(ClientUser::getNick).toList();
  }

  private static CreateOfficialClientRequest restricted(String name, List<UUID> superGroups) {
    return CreateOfficialClientRequest.newBuilder()
        .setPrettyName(name)
        .setSvDescription("Beskrivning")
        .setEnDescription("Description")
        .setRedirectUrl("https://example.org/callback")
        .addAllRestrictions(superGroups.stream().map(UUID::toString).toList())
        .build();
  }

  private void authority(Client client, String name, Person... people) {
    db.update(
        "INSERT INTO g_client_authority(client_uid,authority_name,created_at) VALUES(?,?,now())",
        client.uuid(),
        name);
    for (var person : people)
      db.update(
          "INSERT INTO g_client_authority_user(client_uid,authority_name,user_id,created_at) VALUES(?,?,?,now())",
          client.uuid(),
          name,
          person.uuid());
  }

  private Browser clientKey(Client client) {
    return with(given.keyOf(client));
  }

  private Browser admin() {
    var admin = signIn(given.admin("root"));
    admin.csrf();
    return admin;
  }
}
