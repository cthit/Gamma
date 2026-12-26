package it.chalmers.gamma.clients;

import static it.chalmers.gamma.clients.Requests.changeAuthority;
import static it.chalmers.gamma.clients.Requests.clients;
import static it.chalmers.gamma.clients.Requests.nobody;
import static it.chalmers.gamma.clients.Requests.page;
import static it.chalmers.gamma.clients.Requests.people;
import static it.chalmers.gamma.clients.Requests.post;
import static it.chalmers.gamma.clients.Requests.superGroup;
import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.rpc.v1.ClientAuthorityMembers;
import it.chalmers.gamma.rpc.v1.ClientUser;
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

/** Changing who has an authority, while others may be changing it too. */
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
    var digit = given.superGroup("digit", "committee");
    var armit = given.superGroup("armit", "committee");
    var chairman = given.post("Chairman");
    this.authorities
        .add("staff", this.alice)
        .giveSuperGroup("staff", digit)
        .givePost("staff", digit, chairman)
        .add("board", this.alice);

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
  void theOrderOfWhatWasLoadedDoesNotMatter() {
    this.authorities.add("staff", this.alice, this.bruno);

    save(this.owner, people(this.bruno, this.alice, this.bruno), people(this.alice));

    assertThat(this.authorities.people("staff")).containsExactly("alice");
  }

  @Test
  void whatSomeoneElseChangedIsNotSavedOver() {
    var digit = given.superGroup("digit", "committee");
    var chairman = given.post("Chairman");
    this.authorities
        .add("staff", this.alice)
        .giveSuperGroup("staff", digit)
        .givePost("staff", digit, chairman);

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
    this.authorities.add("staff", this.alice);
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
    this.authorities.add("staff", this.alice, given.lockedMember("carol"));

    save(this.owner, people(this.alice), nobody());

    assertThat(this.authorities.people("staff")).containsExactly("carol");
  }

  @Test
  void anAdminRemovesALockedMember() {
    var carol = given.lockedMember("carol");
    this.authorities.add("staff", this.alice, carol);

    save(signIn(given.admin("admin")), people(this.alice, carol), people(this.alice));

    assertThat(this.authorities.people("staff")).containsExactly("alice");
  }

  @Test
  void anOwnerCannotFindOutThatALockedAccountHasTheAuthority() {
    var carol = given.lockedMember("carol");
    this.authorities.add("staff", this.alice, carol);

    var added = refused(() -> save(this.owner, people(this.alice), people(this.alice, carol)));
    assertThat(added.fields()).isEqualTo(Map.of("members", "A user was not found."));
    assertStale(refused(() -> save(this.owner, people(this.alice, carol), nobody())));

    assertThat(this.authorities.people("staff")).containsExactly("alice", "carol");
  }

  @Test
  void someoneUnlockedSinceTheFormWasLoadedKeepsTheAuthority() {
    this.authorities.add("staff", this.alice, given.lockedMember("carol"));
    db.update("UPDATE g_user SET locked=false WHERE cid='carol'");

    assertStale(refused(() -> save(this.owner, people(this.alice), nobody())));

    assertThat(this.authorities.people("staff")).containsExactly("alice", "carol");
  }

  @Test
  void someoneUnlockedWhileTheFormIsSavedKeepsTheAuthority() throws Exception {
    this.authorities.add("staff", this.alice, given.lockedMember("carol"));

    try (var lock =
        hold(
            "SELECT 1 FROM g_client_authority_user WHERE user_id=? FOR UPDATE",
            this.alice.uuid())) {
      var saving = inBackground(() -> save(this.owner, people(this.alice), nobody()));
      lock.awaitWaiter();
      db.update("UPDATE g_user SET locked=false WHERE cid='carol'");
      lock.commit();
      saving.answer();
    }

    assertThat(this.authorities.people("staff")).containsExactly("carol");
  }

  @Test
  void aChangeThatIsSavedFirstIsNotSavedOver() throws Exception {
    this.authorities.add("staff", this.alice);

    try (var other = holdStaff()) {
      var saving = inBackground(() -> save(this.owner, people(this.alice), nobody()));
      other.awaitWaiter();
      new StoredAuthorities(other.db(), this.client).give("staff", this.bruno);
      other.commit();

      assertStale(refused(saving::answer));
    }
    assertThat(this.authorities.people("staff")).containsExactly("alice", "bruno");
  }

  @Test
  void anAuthorityThatIsReplacedMeanwhileKeepsItsNewMembers() throws Exception {
    this.authorities.add("staff", this.alice);

    try (var other = holdStaff()) {
      var saving = inBackground(() -> save(this.owner, people(this.alice), nobody()));
      other.awaitWaiter();
      other.db().update("DELETE FROM g_client_authority");
      new StoredAuthorities(other.db(), this.client).add("staff", this.bruno);
      other.commit();

      assertThat(refused(saving::answer).code()).isEqualTo("not_found");
    }
    assertThat(this.authorities.people("staff")).containsExactly("bruno");
  }

  @Test
  void nothingIsSavedWhenAPostIsDeletedMeanwhile() throws Exception {
    var digit = given.superGroup("digit", "committee");
    var chairman = given.post("Chairman");
    this.authorities.add("staff", this.alice);

    try (var deletion = hold("DELETE FROM g_post WHERE post_id=? RETURNING post_id", chairman)) {
      var saving = inBackground(() -> save(this.owner, people(this.alice), post(digit, chairman)));
      deletion.awaitWaiter().commit();

      var refused = refused(saving::answer);
      assertThat(refused.code()).isEqualTo("internal");
      assertThat(refused.text()).isEqualTo("Something went wrong. Try again.");
    }
    assertThat(this.authorities.people("staff")).containsExactly("alice");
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
