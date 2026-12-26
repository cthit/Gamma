package it.chalmers.gamma.directory;

import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.rpc.v1.GetGroupRequest;
import it.chalmers.gamma.rpc.v1.GetGroupsOverviewRequest;
import it.chalmers.gamma.rpc.v1.GetPersonRequest;
import it.chalmers.gamma.rpc.v1.GetPersonResponse;
import it.chalmers.gamma.rpc.v1.GetPostRequest;
import it.chalmers.gamma.rpc.v1.GetSearchIndexRequest;
import it.chalmers.gamma.rpc.v1.GetSuperGroupRequest;
import it.chalmers.gamma.rpc.v1.GroupMember;
import it.chalmers.gamma.rpc.v1.GroupsServiceRpc;
import it.chalmers.gamma.rpc.v1.ListPeopleRequest;
import it.chalmers.gamma.rpc.v1.ListedPerson;
import it.chalmers.gamma.rpc.v1.PeopleServiceRpc;
import it.chalmers.gamma.rpc.v1.PersonMate;
import it.chalmers.gamma.rpc.v1.PersonRef;
import it.chalmers.gamma.rpc.v1.PostHolder;
import it.chalmers.gamma.rpc.v1.PostServiceRpc;
import it.chalmers.gamma.rpc.v1.SearchPerson;
import it.chalmers.gamma.rpc.v1.SearchServiceRpc;
import it.chalmers.gamma.rpc.v1.SetUserLockedRequest;
import it.chalmers.gamma.rpc.v1.SuperGroupsServiceRpc;
import it.chalmers.gamma.testing.Browser;
import it.chalmers.gamma.testing.GammaTest;
import it.chalmers.gamma.testing.Person;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/**
 * For everyone but admins, someone with a locked account does not exist. The groups they were in
 * and the others there are still shown.
 */
class LockedAccountsTest extends GammaTest {

  private Person alice;
  private Person bruno;
  private UUID chairman;
  private UUID digit;
  private UUID group;
  private UUID deserted;
  private Browser member;
  private Browser admin;

  @BeforeEach
  void aliceWorksWithBrunoWhoIsLocked() {
    this.alice = given.member("alice");
    this.bruno = given.lockedMember("bruno");
    this.chairman = given.post("Chairman");
    this.digit = given.superGroup("digIT", "committee");
    this.group = given.group("digIT24", this.digit, 2024, null);
    this.deserted = given.group("digIT23", this.digit, 2023, null);
    given.membership(this.alice, this.group, this.chairman);
    given.membership(this.bruno, this.group, this.chairman);
    given.membership(this.bruno, this.deserted, this.chairman);
    this.member = signIn(this.alice);
    this.admin = signIn(given.admin("root"));
  }

  @Test
  void theirPageIsNotFound() {
    var refused = refused(() -> person(this.member, this.bruno));

    assertThat(refused.code()).isEqualTo("not_found");
    assertThat(refused.text()).isEqualTo("The user was not found.");
    var page = person(this.admin, this.bruno);
    assertThat(page.getCid()).isEqualTo("bruno");
    assertThat(page.getMembershipsList()).hasSize(2);
    assertThat(page.getMatesList()).extracting(PersonMate::getNick).containsExactly("alice");
  }

  @Test
  void theyAreNotAmongSomeonesMates() {
    assertThat(person(this.member, this.alice).getMembershipsList()).hasSize(1);
    assertThat(person(this.member, this.alice).getMatesList()).isEmpty();
    assertThat(person(this.admin, this.alice).getMatesList())
        .extracting(PersonMate::getNick)
        .containsExactly("bruno");
  }

  @Test
  void theyAreNotInTheListOfPeople() {
    assertThat(people(this.member)).containsExactly("alice", "root");
    assertThat(people(this.admin)).containsExactly("alice", "bruno", "root");
  }

  @Test
  void theyAreNotInTheirGroups() {
    assertThat(members(this.member, this.group)).containsExactly("alice");
    assertThat(members(this.member, this.deserted)).isEmpty();
    assertThat(members(this.admin, this.group)).containsExactlyInAnyOrder("alice", "bruno");
  }

  @Test
  void theyAreNotOnTheOverview() {
    assertThat(overview(this.member)).containsExactly("alice");
    assertThat(overview(this.admin)).containsExactlyInAnyOrder("alice", "bruno");
  }

  @Test
  void theyAreNotInTheYearbookNorInTheArchiveOfAlumni() {
    var alumni = given.alumniOf(this.digit, "didIT");
    given.membership(this.bruno, given.group("didIT20", alumni, 2020, null), this.chairman);

    assertThat(yearbook(this.member)).containsExactly(List.of("alice"), List.of(), List.of());
    assertThat(yearbook(this.admin).get(1)).containsExactly("bruno");
    assertThat(yearbook(this.admin).get(2)).containsExactly("bruno");
  }

  @Test
  void theyDoNotHoldAPostAndASuperGroupWithoutOtherHoldersIsNotListed() {
    var armit = given.superGroup("armIT", "committee");
    given.membership(this.bruno, given.group("armIT24", armit, 2024, null), this.chairman);

    assertThat(holders(this.member)).containsExactly(List.of("alice"));
    assertThat(holders(this.admin)).hasSize(2);
    assertThat(holders(this.admin).stream().flatMap(List::stream))
        .containsExactlyInAnyOrder("alice", "bruno", "bruno", "bruno");
  }

  @Test
  void theyAreNotInTheSearchIndex() {
    var member =
        this.member
            .rpc(SearchServiceRpc.class)
            .getSearchIndex(GetSearchIndexRequest.getDefaultInstance());
    var admin =
        this.admin
            .rpc(SearchServiceRpc.class)
            .getSearchIndex(GetSearchIndexRequest.getDefaultInstance());

    assertThat(member.getPeopleList())
        .extracting(SearchPerson::getNick)
        .containsExactlyInAnyOrder("alice", "root");
    assertThat(member.toString()).doesNotContain("bruno", this.bruno.id());
    assertThat(member.getSuperGroups(0).getGroupsList()).hasSize(2);
    assertThat(admin.getPeopleList())
        .extracting(SearchPerson::getNick)
        .containsExactlyInAnyOrder("alice", "bruno", "root");
    assertThat(admin.getSuperGroups(0).getGroups(0).getMembersList()).hasSize(2);
    assertThat(admin.getSuperGroups(0).getGroups(1).getMembersList()).hasSize(1);
  }

  @Test
  void theyDisappearWhenAnAdminLocksThemAndComeBackWhenUnlocked() {
    lock(this.bruno, false);

    assertThat(people(this.member)).contains("bruno");
    assertThat(members(this.member, this.group)).contains("bruno");

    lock(this.bruno, true);

    assertThat(people(this.member)).doesNotContain("bruno");
    assertThat(members(this.member, this.group)).doesNotContain("bruno");
  }

  @Test
  void nobodysEmailIsOnThePagesThatEveryoneSees() {
    var pages =
        List.of(
            person(this.admin, this.alice),
            this.admin
                .rpc(PeopleServiceRpc.class)
                .listPeople(ListPeopleRequest.getDefaultInstance()),
            this.admin
                .rpc(SearchServiceRpc.class)
                .getSearchIndex(GetSearchIndexRequest.getDefaultInstance()),
            this.admin
                .rpc(GroupsServiceRpc.class)
                .getGroup(GetGroupRequest.newBuilder().setId(this.group.toString()).build()));

    assertThat(pages).allSatisfy(page -> assertThat(page.toString()).doesNotContain("@"));
  }

  private void lock(Person person, boolean locked) {
    this.admin
        .rpc(PeopleServiceRpc.class)
        .setUserLocked(
            SetUserLockedRequest.newBuilder().setId(person.id()).setLocked(locked).build());
  }

  private static GetPersonResponse person(Browser browser, Person person) {
    return browser
        .rpc(PeopleServiceRpc.class)
        .getPerson(GetPersonRequest.newBuilder().setId(person.id()).build());
  }

  private static List<String> people(Browser browser) {
    return browser
        .rpc(PeopleServiceRpc.class)
        .listPeople(ListPeopleRequest.getDefaultInstance())
        .getPeopleList()
        .stream()
        .map(ListedPerson::getNick)
        .toList();
  }

  private static List<String> members(Browser browser, UUID group) {
    return browser
        .rpc(GroupsServiceRpc.class)
        .getGroup(GetGroupRequest.newBuilder().setId(group.toString()).build())
        .getGroup()
        .getMembersList()
        .stream()
        .map(GroupMember::getNick)
        .toList();
  }

  private static List<String> overview(Browser browser) {
    return browser
        .rpc(GroupsServiceRpc.class)
        .getGroupsOverview(GetGroupsOverviewRequest.getDefaultInstance())
        .getSuperGroups(0)
        .getLatest()
        .getPeopleList()
        .stream()
        .map(PersonRef::getNick)
        .toList();
  }

  /** The members of each year, and then of each year of the first alumni group. */
  private List<List<String>> yearbook(Browser browser) {
    var page =
        browser
            .rpc(SuperGroupsServiceRpc.class)
            .getSuperGroup(GetSuperGroupRequest.newBuilder().setId(this.digit.toString()).build());
    return Stream.concat(page.getGroupsList().stream(), page.getAlumni(0).getGroupsList().stream())
        .map(group -> group.getMembersList().stream().map(GroupMember::getNick).toList())
        .toList();
  }

  private List<List<String>> holders(Browser browser) {
    return browser
        .rpc(PostServiceRpc.class)
        .getPost(GetPostRequest.newBuilder().setId(this.chairman.toString()).build())
        .getHoldersList()
        .stream()
        .map(row -> row.getHoldersList().stream().map(PostHolder::getNick).toList())
        .toList();
  }
}
