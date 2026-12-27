package it.chalmers.gamma.clients;

import static it.chalmers.gamma.clients.Requests.changeAuthority;
import static it.chalmers.gamma.clients.Requests.clients;
import static it.chalmers.gamma.clients.Requests.deleteAuthority;
import static it.chalmers.gamma.clients.Requests.nobody;
import static it.chalmers.gamma.clients.Requests.page;
import static it.chalmers.gamma.clients.Requests.people;
import static it.chalmers.gamma.clients.Requests.post;
import static it.chalmers.gamma.clients.Requests.superGroup;
import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.rpc.v1.ClientAuthorityMembers;
import it.chalmers.gamma.rpc.v1.ClientUser;
import it.chalmers.gamma.rpc.v1.DeleteUserRequest;
import it.chalmers.gamma.rpc.v1.PeopleServiceRpc;
import it.chalmers.gamma.testing.Background;
import it.chalmers.gamma.testing.Browser;
import it.chalmers.gamma.testing.GammaTest;
import it.chalmers.gamma.testing.Given;
import it.chalmers.gamma.testing.HeldLock;
import it.chalmers.gamma.testing.Person;
import it.chalmers.gamma.testing.Refused;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class AuthorityMembersTest extends GammaTest {

  private Person alice;
  private Person bruno;
  private Given.Client client;
  private StoredAuthorities authorities;
  private Browser owner;

  @BeforeEach
  void aliceOwnsAClient() {
    this.alice = given.member("alice");
    this.bruno = given.member("bruno");
    this.client = given.clientOf(this.alice, "own");
    this.authorities = new StoredAuthorities(db, this.client);
    this.owner = signIn(this.alice);
  }

  @Test
  void theMembersAreReplaced() {
    var digit = given.committee("digit");
    var armit = given.committee("armit");
    var chairman = given.post("Chairman");
    given.authority(this.client, "staff", this.alice);
    given.authorityOfSuperGroup(this.client, "staff", digit);
    given.authorityOfPost(this.client, "staff", digit, chairman);
    given.authority(this.client, "board", this.alice);

    save(
        this.owner,
        all(people(this.alice), superGroup(digit), post(digit, chairman)),
        all(people(this.bruno), superGroup(armit), post(armit, chairman)));

    var page = page(this.owner, this.client.id());
    var staff =
        page.getAuthoritiesList().stream()
            .filter(authority -> authority.getName().equals("staff"))
            .findFirst()
            .orElseThrow();
    assertThat(staff.getUsersList()).extracting(ClientUser::getId).containsExactly(this.bruno.id());
    assertThat(staff.getSuperGroupsList())
        .extracting(group -> group.getId())
        .containsExactly(armit.toString());
    assertThat(staff.getSuperGroupPostsList())
        .extracting(pair -> pair.getSuperGroup().getId())
        .containsExactly(armit.toString());
    assertThat(this.authorities.people("board")).containsExactly("alice");
  }

  @Test
  void theSameNameAtAnotherClientIsAnotherAuthority() {
    var other = given.clientOf(this.alice, "other");
    var digit = given.committee("digit");
    var chairman = given.post("Chairman");
    for (var each : List.of(this.client, other)) {
      given.authority(each, "staff", this.alice);
      given.authorityOfSuperGroup(each, "staff", digit);
      given.authorityOfPost(each, "staff", digit, chairman);
    }
    var before = page(this.owner, other.id());

    save(
        this.owner,
        all(people(this.alice), superGroup(digit), post(digit, chairman)),
        people(this.bruno));

    assertThat(page(this.owner, other.id())).isEqualTo(before);
  }

  @Test
  void theOrderOfWhatWasLoadedDoesNotMatter() {
    given.authority(this.client, "staff", this.alice, this.bruno);

    save(this.owner, people(this.bruno, this.alice, this.bruno), people(this.alice));

    assertThat(this.authorities.people("staff")).containsExactly("alice");
  }

  @Test
  void whatSomeoneElseChangedIsNotSavedOver() {
    var digit = given.committee("digit");
    var chairman = given.post("Chairman");
    given.authority(this.client, "staff", this.alice);
    given.authorityOfSuperGroup(this.client, "staff", digit);
    given.authorityOfPost(this.client, "staff", digit, chairman);

    for (var loaded :
        List.of(
            all(people(this.alice, this.bruno), superGroup(digit), post(digit, chairman)),
            all(superGroup(digit), post(digit, chairman)),
            all(people(this.alice), post(digit, chairman)),
            all(people(this.alice), superGroup(digit)))) {
      assertStale(refused(() -> save(this.owner, loaded, nobody())));
    }

    var staff = page(this.owner, this.client.id()).getAuthorities(0);
    assertThat(staff.getUsersList()).hasSize(1);
    assertThat(staff.getSuperGroupsList()).hasSize(1);
    assertThat(staff.getSuperGroupPostsList()).hasSize(1);
  }

  @Test
  void aMemberThatDoesNotExistLeavesEverythingAsItWas() {
    given.authority(this.client, "staff", this.alice);
    var unknown = UUID.randomUUID();

    var refused =
        refused(() ->
            save(
                this.owner, people(this.alice), people(this.bruno).addUserIds(unknown.toString())));

    assertThat(refused.code()).isEqualTo("invalid_argument");
    assertThat(refused.fields()).isEqualTo(Map.of("members", "A user was not found."));
    assertThat(this.authorities.people("staff")).containsExactly("alice");
  }

  @Test
  void anAuthorityThatDoesNotExistIsNotFound() {
    for (String name : List.of("missing", "Not a name")) {
      var refused =
          refused(() ->
              clients(this.owner)
                  .setClientAuthorityMembers(
                      changeAuthority(this.client.id(), name, nobody(), nobody())));

      assertThat(refused.code()).isEqualTo("not_found");
      assertThat(refused.text()).isEqualTo("This authority was not found.");
    }
  }

  @Test
  void aLockedMemberTheOwnerCannotSeeKeepsTheAuthority() {
    given.authority(this.client, "staff", this.alice, given.lockedMember("carol"));

    save(this.owner, people(this.alice), nobody());

    assertThat(this.authorities.people("staff")).containsExactly("carol");
  }

  @Test
  void anAdminRemovesALockedMember() {
    var carol = given.lockedMember("carol");
    given.authority(this.client, "staff", this.alice, carol);

    save(signIn(given.admin("admin")), people(this.alice, carol), people(this.alice));

    assertThat(this.authorities.people("staff")).containsExactly("alice");
  }

  @Test
  void anOwnerCannotFindOutThatALockedAccountHasTheAuthority() {
    var carol = given.lockedMember("carol");
    given.authority(this.client, "staff", this.alice, carol);

    var added = refused(() -> save(this.owner, people(this.alice), people(this.alice, carol)));
    assertThat(added.fields()).isEqualTo(Map.of("members", "A user was not found."));
    assertStale(refused(() -> save(this.owner, people(this.alice, carol), nobody())));

    assertThat(this.authorities.people("staff")).containsExactly("alice", "carol");
  }

  @Test
  void someoneUnlockedSinceTheFormWasLoadedKeepsTheAuthority() {
    given.authority(this.client, "staff", this.alice, given.lockedMember("carol"));
    db.update("UPDATE g_user SET locked=false WHERE cid='carol'");

    assertStale(refused(() -> save(this.owner, people(this.alice), nobody())));

    assertThat(this.authorities.people("staff")).containsExactly("alice", "carol");
  }

  @Test
  void someoneUnlockedWhileTheFormIsSavedKeepsTheAuthority() {
    given.authority(this.client, "staff", this.alice, given.lockedMember("carol"));

    hold("SELECT 1 FROM g_client_authority_user WHERE user_id=? FOR UPDATE", this.alice.uuid())
        .during(
            () -> save(this.owner, people(this.alice), nobody()),
            other -> db.update("UPDATE g_user SET locked=false WHERE cid='carol'"));

    assertThat(this.authorities.people("staff")).containsExactly("carol");
  }

  @Test
  void aChangeThatIsSavedFirstIsNotSavedOver() {
    given.authority(this.client, "staff", this.alice);

    var refused =
        refused(() ->
            holdStaff()
                .during(
                    () -> save(this.owner, people(this.alice), nobody()),
                    other -> new Given(other).authority(this.client, "staff", this.bruno)));

    assertStale(refused);
    assertThat(this.authorities.people("staff")).containsExactly("alice", "bruno");
  }

  @Test
  void anAuthorityThatIsReplacedMeanwhileKeepsItsNewMembers() {
    given.authority(this.client, "staff", this.alice);

    var refused =
        refused(() ->
            holdStaff()
                .during(
                    () -> save(this.owner, people(this.alice), nobody()),
                    other -> {
                      other.update("DELETE FROM g_client_authority");
                      new Given(other).authority(this.client, "staff", this.bruno);
                    }));

    assertThat(refused.code()).isEqualTo("not_found");
    assertThat(this.authorities.people("staff")).containsExactly("bruno");
  }

  @Test
  void deletingTheOwnerWhileAddingThemToAnAuthorityRemovesTheClient() {
    given.authority(this.client, "staff", this.bruno);

    var refused =
        refused(() ->
            hold(this.alice)
                .during(
                    () -> save(this.owner, people(this.bruno), people(this.alice)),
                    other ->
                        other.update("DELETE FROM g_user WHERE user_id=?", this.alice.uuid())));

    assertThat(refused.code()).isEqualTo("not_found");
    assertThat(refused.text()).isEqualTo("This authority was not found.");
    assertThat(count("g_client")).isZero();
    assertThat(count("g_client_authority")).isZero();
  }

  @Test
  void anAccountBeingDeletedCannotBeAddedToAnAuthority() {
    given.authority(this.client, "staff");
    var admin = signIn(given.admin("admin"));
    admin.csrf();
    var users = admin.rpc(PeopleServiceRpc.class);
    var remove = DeleteUserRequest.newBuilder().setId(this.bruno.id()).build();

    var calls =
        holdTable("g_data_deletion_request")
            .inOrder(
                () -> users.deleteUser(remove),
                () -> save(this.owner, nobody(), people(this.bruno)));

    assertThat(calls).extracting(Background::outcome).containsExactly("done", "invalid_argument");
    assertThat(count("g_user WHERE user_id=?", this.bruno.uuid())).isZero();
    assertThat(this.authorities.people("staff")).isEmpty();
  }

  @Test
  void deletingTheOwnerWhileTakingTheirAuthorityAwayRemovesTheClient() {
    assertOwnerDeletionWins(() -> save(this.owner, people(this.alice), nobody()));
  }

  @Test
  void deletingTheOwnerWhileDeletingTheirAuthorityRemovesTheClient() {
    assertOwnerDeletionWins(() ->
        clients(this.owner).deleteClientAuthority(deleteAuthority(this.client.id(), "staff")));
  }

  private void assertOwnerDeletionWins(Runnable change) {
    given.authority(this.client, "staff", this.alice);

    var refused =
        refused(() ->
            hold(
                    """
                    SELECT 1 FROM g_user u
                    JOIN g_client c ON c.created_by=u.user_id
                    JOIN g_client_authority_user m ON m.client_uid=c.client_uid AND m.user_id=u.user_id
                    WHERE u.user_id=? FOR UPDATE
                    """,
                    this.alice.uuid())
                .during(
                    change,
                    other ->
                        other.update("DELETE FROM g_user WHERE user_id=?", this.alice.uuid())));

    assertThat(refused.code()).isEqualTo("not_found");
    assertThat(refused.text()).isEqualTo("This authority was not found.");
    assertThat(count("g_client")).isZero();
    assertThat(count("g_client_authority")).isZero();
  }

  @Test
  void nothingIsSavedWhenAPostIsDeletedMeanwhile() {
    var digit = given.committee("digit");
    var chairman = given.post("Chairman");
    given.authority(this.client, "staff", this.alice);

    var refused =
        refused(() ->
            hold("DELETE FROM g_post WHERE post_id=? RETURNING post_id", chairman)
                .during(() -> save(this.owner, people(this.alice), post(digit, chairman))));

    assertThat(refused.code()).isEqualTo("invalid_argument");
    assertThat(refused.fields()).isEqualTo(Map.of("members", "A post was not found."));
    assertThat(this.authorities.people("staff")).containsExactly("alice");
  }

  @Test
  void deletingAPostWhileKeepingItInAnAuthorityOnlyRemovesThePost() {
    var digit = given.committee("digit");
    var chairman = given.post("Chairman");
    given.authority(this.client, "staff", this.alice);
    given.authorityOfPost(this.client, "staff", digit, chairman);
    var loaded = all(people(this.alice), post(digit, chairman));

    var refused =
        refused(() ->
            hold("SELECT 1 FROM g_post WHERE post_id=? FOR UPDATE", chairman)
                .during(
                    () -> save(this.owner, loaded, post(digit, chairman)),
                    other -> other.update("DELETE FROM g_post WHERE post_id=?", chairman)));

    assertThat(refused.code()).isEqualTo("invalid_argument");
    assertThat(refused.fields()).isEqualTo(Map.of("members", "A post was not found."));
    assertThat(this.authorities.people("staff")).containsExactly("alice");
    assertThat(count("g_client_authority_super_group_post")).isZero();
  }

  @Test
  void deletingASuperGroupWhileKeepingItsPostInAnAuthorityOnlyRemovesThePost() {
    var digit = given.committee("digit");
    var chairman = given.post("Chairman");
    given.authority(this.client, "staff", this.alice);
    given.authorityOfPost(this.client, "staff", digit, chairman);
    var loaded = all(people(this.alice), post(digit, chairman));

    var refused =
        refused(() ->
            hold("SELECT 1 FROM g_super_group WHERE super_group_id=? FOR UPDATE", digit)
                .during(
                    () -> save(this.owner, loaded, post(digit, chairman)),
                    other ->
                        other.update("DELETE FROM g_super_group WHERE super_group_id=?", digit)));

    assertThat(refused.code()).isEqualTo("invalid_argument");
    assertThat(refused.fields()).isEqualTo(Map.of("members", "A super group was not found."));
    assertThat(this.authorities.people("staff")).containsExactly("alice");
    assertThat(count("g_client_authority_super_group_post")).isZero();
  }

  private HeldLock holdStaff() {
    return hold(
        "SELECT 1 FROM g_client_authority WHERE client_uid=? FOR UPDATE", this.client.uuid());
  }

  private Void save(
      Browser browser,
      ClientAuthorityMembers.Builder loaded,
      ClientAuthorityMembers.Builder members) {
    clients(browser)
        .setClientAuthorityMembers(changeAuthority(this.client.id(), "staff", loaded, members));
    return null;
  }

  private static ClientAuthorityMembers.Builder all(ClientAuthorityMembers.Builder... parts) {
    var members = nobody();
    for (var part : parts) members.mergeFrom(part.build());
    return members;
  }

  private static void assertStale(Refused refused) {
    assertThat(refused.code()).isEqualTo("aborted");
    assertThat(refused.text())
        .isEqualTo(
            "Someone else changed who has this authority since you started editing it, so nothing"
                + " was saved. Reload the page to see who has it now, then make your changes"
                + " again.");
  }
}
