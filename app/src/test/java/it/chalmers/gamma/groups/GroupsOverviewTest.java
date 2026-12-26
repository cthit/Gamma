package it.chalmers.gamma.groups;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import it.chalmers.gamma.rpc.v1.GetGroupsOverviewRequest;
import it.chalmers.gamma.rpc.v1.GetGroupsOverviewResponse;
import it.chalmers.gamma.rpc.v1.GroupsServiceRpc;
import it.chalmers.gamma.rpc.v1.OverviewGroup;
import it.chalmers.gamma.rpc.v1.OverviewSuperGroup;
import it.chalmers.gamma.rpc.v1.OverviewType;
import it.chalmers.gamma.rpc.v1.PersonRef;
import it.chalmers.gamma.testing.GammaTest;
import it.chalmers.gamma.testing.Picture;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class GroupsOverviewTest extends GammaTest {

  @Test
  void superGroupsAreSortedByTypeAndThenByNameIgnoringCase() {
    given.superGroup("Old boys", "alumni");
    given.superGroup("Workshop", "other");
    given.superGroup("Auditors", "functionaries");
    given.superGroup("DrawIT", "society");
    given.superGroup("styrIT", "board");
    given.superGroup("digIT", "committee");
    given.superGroup("ArmIT", "committee");
    given.superGroup("equalIT", "committee");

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
    var digit = given.superGroup("digIT", "committee");
    var current = given.group("digit24", digit, 2024, null);
    given.images(current, "us.png", "cover.jpg");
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
                        .setAvatarVersion(Picture.versionOf("us.png"))
                        .setBannerVersion(Picture.versionOf("cover.jpg"))
                        .addPeople(PersonRef.newBuilder().setId(alice.id()).setNick("alice"))
                        .addPeople(PersonRef.newBuilder().setId(bella.id()).setNick("bella")))
                .build());
  }

  @Test
  void theCurrentGroupHasTheLatestYearNoMatterWhenItWasCreated() {
    var digit = given.superGroup("digIT", "committee");
    var current = given.group("digit24", digit, 2024, null);
    given.group("digit01", digit, 2001, null);

    assertThat(currentGroup()).isEqualTo(current.toString());
  }

  @Test
  void aNewYearIsCurrentBeforeItHasMembers() {
    var digit = given.superGroup("digIT", "committee");
    given.membership(
        given.member("alice"), given.group("digit24", digit, 2024, null), given.post("Chairman"));
    var empty = given.group("digit25", digit, 2025, null);

    assertThat(currentGroup()).isEqualTo(empty.toString());
    assertThat(overview().getSuperGroups(0).getLatest().getPeopleList()).isEmpty();
  }

  @Test
  void aGroupWithoutYearsCountsAsTheYearItWasCreatedInUtc() {
    var digit = given.superGroup("digIT", "committee");
    var newYearsEve = given.group("digit", digit);
    var dated = given.group("digit24", digit, 2024, null);
    createdAt(newYearsEve, "2023-12-31 23:30");
    createdAt(dated, "2023-06-01 12:00");

    assertThat(currentGroup()).isEqualTo(dated.toString());

    createdAt(newYearsEve, "2024-01-01 00:30");

    assertThat(currentGroup()).isEqualTo(newYearsEve.toString());
  }

  @Test
  void ofTwoGroupsTheSameYearTheOneCreatedLastIsCurrent() {
    var digit = given.superGroup("digIT", "committee");
    var last = given.group("digit24b", digit, 2024, null);
    createdAt(last, "2024-09-01 12:00");
    createdAt(given.group("digit24a", digit, 2024, 2025), "2024-08-01 12:00");

    assertThat(currentGroup()).isEqualTo(last.toString());
  }

  @Test
  void aSuperGroupWithoutGroupsHasNoCurrentGroup() {
    given.superGroup("digIT", "committee");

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

  private void createdAt(UUID group, String time) {
    db.update("UPDATE g_group SET created_at=?::timestamp WHERE group_id=?", time, group);
  }
}
