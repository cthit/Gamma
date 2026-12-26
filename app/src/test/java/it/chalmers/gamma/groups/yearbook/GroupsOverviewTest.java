package it.chalmers.gamma.groups.yearbook;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import it.chalmers.gamma.rpc.v1.GetGroupsOverviewRequest;
import it.chalmers.gamma.rpc.v1.GetGroupsOverviewResponse;
import it.chalmers.gamma.rpc.v1.GroupsServiceRpc;
import it.chalmers.gamma.rpc.v1.OverviewGroup;
import it.chalmers.gamma.rpc.v1.OverviewSuperGroup;
import it.chalmers.gamma.rpc.v1.OverviewType;
import it.chalmers.gamma.rpc.v1.PersonRef;
import org.junit.jupiter.api.Test;

class GroupsOverviewTest extends YearbookSetup {

  @Test
  void superGroupsAreSortedByTypeAndThenByNameIgnoringCase() {
    superGroup("Old boys", "alumni");
    superGroup("Workshop", "other");
    superGroup("Auditors", "functionaries");
    superGroup("DrawIT", "society");
    superGroup("styrIT", "board");
    superGroup("digIT", "committee");
    superGroup("ArmIT", "committee");
    superGroup("equalIT", "committee");

    assertThat(overview().getSuperGroupsList())
        .extracting(OverviewSuperGroup::getPrettyName)
        .containsExactly(
            "styrIT", "ArmIT", "digIT", "equalIT", "DrawIT", "Auditors", "Workshop", "Old boys");
  }

  @Test
  void allTypesHaveALabelAlsoThoseThatNothingHas() {
    for (String type :
        new String[] {
          "workshop", "alumni", "society", "nerds", "board", "functionaries", "committee"
        }) given.superGroupType(type);

    assertThat(overview().getTypesList())
        .extracting(OverviewType::getType, OverviewType::getLabel)
        .containsExactly(
            tuple("board", "Board"),
            tuple("committee", "Committees"),
            tuple("society", "Societies"),
            tuple("functionaries", "Functionaries"),
            tuple("nerds", "Nerds"),
            tuple("workshop", "Workshop"),
            tuple("alumni", "Alumni"));
  }

  @Test
  void aCardShowsTheCurrentGroupWithEveryoneOnceInTheOrderOfTheirPosts() {
    var chairman = given.post("Chairman");
    var treasurer = given.post("Treasurer");
    var member = given.post("Member");
    var digit = superGroup("digIT", "committee");
    var current = group("digit24", digit, 2024, null);
    images(current, "us.png", "cover.jpg");
    var alice = given.member("alice");
    var bella = given.member("bella");
    given.membership(alice, current, member);
    given.membership(bella, current, treasurer);
    given.membership(alice, current, chairman);

    assertThat(overview().getSuperGroupsList())
        .containsExactly(
            OverviewSuperGroup.newBuilder()
                .setId(digit.toString())
                .setPrettyName("digIT")
                .setType("committee")
                .setLatest(
                    OverviewGroup.newBuilder()
                        .setId(current.toString())
                        .setAvatarVersion(version("us.png"))
                        .setBannerVersion(version("cover.jpg"))
                        .addPeople(PersonRef.newBuilder().setId(alice.id()).setNick("alice"))
                        .addPeople(PersonRef.newBuilder().setId(bella.id()).setNick("bella")))
                .build());
  }

  @Test
  void theCurrentGroupHasTheLatestYearNoMatterWhenItWasCreated() {
    var digit = superGroup("digIT", "committee");
    var current = group("digit24", digit, 2024, null);
    group("digit01", digit, 2001, null);

    assertThat(currentGroup()).isEqualTo(current.toString());
  }

  @Test
  void aNewYearIsCurrentBeforeItHasMembers() {
    var digit = superGroup("digIT", "committee");
    given.membership(
        given.member("alice"), group("digit24", digit, 2024, null), given.post("Chairman"));
    var empty = group("digit25", digit, 2025, null);

    assertThat(currentGroup()).isEqualTo(empty.toString());
    assertThat(overview().getSuperGroups(0).getLatest().getPeopleList()).isEmpty();
  }

  @Test
  void aGroupWithoutYearsCountsAsTheYearItWasCreatedInUtc() {
    var digit = superGroup("digIT", "committee");
    var newYearsEve = group("digit", digit);
    var dated = group("digit24", digit, 2024, null);
    createdAt(newYearsEve, "2023-12-31 23:30");
    createdAt(dated, "2023-06-01 12:00");

    assertThat(currentGroup()).isEqualTo(dated.toString());

    createdAt(newYearsEve, "2024-01-01 00:30");

    assertThat(currentGroup()).isEqualTo(newYearsEve.toString());
  }

  @Test
  void ofTwoGroupsTheSameYearTheOneCreatedLastIsCurrent() {
    var digit = superGroup("digIT", "committee");
    var last = group("digit24b", digit, 2024, null);
    createdAt(last, "2024-09-01 12:00");
    createdAt(group("digit24a", digit, 2024, 2025), "2024-08-01 12:00");

    assertThat(currentGroup()).isEqualTo(last.toString());
  }

  @Test
  void aSuperGroupWithoutGroupsHasNoCurrentGroup() {
    superGroup("digIT", "committee");

    assertThat(overview().getSuperGroupsList()).singleElement().matches(card -> !card.hasLatest());
  }

  private String currentGroup() {
    return overview().getSuperGroups(0).getLatest().getId();
  }

  private GetGroupsOverviewResponse overview() {
    return signIn(given.member("viewer" + (char) ('a' + this.viewers++)))
        .rpc(GroupsServiceRpc.class)
        .getGroupsOverview(GetGroupsOverviewRequest.getDefaultInstance());
  }

  private int viewers;
}
