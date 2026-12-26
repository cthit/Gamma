package it.chalmers.gamma.groups;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import it.chalmers.gamma.rpc.v1.AlumniYearbook;
import it.chalmers.gamma.rpc.v1.GetSuperGroupRequest;
import it.chalmers.gamma.rpc.v1.GetSuperGroupResponse;
import it.chalmers.gamma.rpc.v1.GroupMember;
import it.chalmers.gamma.rpc.v1.SuperGroup;
import it.chalmers.gamma.rpc.v1.SuperGroupAdminDetails;
import it.chalmers.gamma.rpc.v1.SuperGroupRef;
import it.chalmers.gamma.rpc.v1.SuperGroupsServiceRpc;
import it.chalmers.gamma.rpc.v1.YearbookGroup;
import it.chalmers.gamma.testing.Browser;
import it.chalmers.gamma.testing.GammaTest;
import it.chalmers.gamma.testing.Picture;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class SuperGroupPageTest extends GammaTest {

  @Test
  void theYearbookHasEveryYearWithItsMembersNewestFirst() {
    var chairman = given.post("Chairman");
    var digit = given.superGroup("digIT", "committee");
    var newest = given.group("digit24", digit, 2024, 2025);
    var older = given.group("digit22", digit, 2022, null);
    var undated = given.group("digit23", digit);
    db.update("UPDATE g_group SET created_at='2023-05-01 12:00' WHERE group_id=?", undated);
    given.images(newest, "us.png", "cover.jpg");
    var alice = given.member("alice");
    given.membership(alice, newest, chairman, "Boss");

    var page = page(signIn(alice), digit);

    assertThat(page)
        .isEqualTo(
            GetSuperGroupResponse.newBuilder()
                .setSuperGroup(
                    SuperGroup.newBuilder()
                        .setId(digit.toString())
                        .setPrettyName("digIT")
                        .setType("committee")
                        .setEnDescription("Description of digit"))
                .addGroups(
                    YearbookGroup.newBuilder()
                        .setId(newest.toString())
                        .setPrettyName("digit24 24/25")
                        .setYearsOrName("24/25")
                        .setYearStart(2024)
                        .setYearEnd(2025)
                        .setAvatarVersion(Picture.versionOf("us.png"))
                        .setBannerVersion(Picture.versionOf("cover.jpg"))
                        .addMembers(
                            GroupMember.newBuilder()
                                .setUserId(alice.id())
                                .setNick("alice")
                                .setFirstName("Test")
                                .setLastName("Person")
                                .setPostId(chairman.toString())
                                .setPostName("Chairman")
                                .setUnofficialPostName("Boss")
                                .setAvatarVersion(Picture.NO_AVATAR)))
                .addGroups(
                    YearbookGroup.newBuilder()
                        .setPosition(1)
                        .setId(undated.toString())
                        .setPrettyName("digit23")
                        .setYearsOrName("digit23")
                        .setAvatarVersion(Picture.NO_GROUP_AVATAR)
                        .setBannerVersion(Picture.NO_GROUP_BANNER))
                .addGroups(
                    YearbookGroup.newBuilder()
                        .setPosition(2)
                        .setId(older.toString())
                        .setPrettyName("digit22 22")
                        .setYearsOrName("22")
                        .setYearStart(2022)
                        .setAvatarVersion(Picture.NO_GROUP_AVATAR)
                        .setBannerVersion(Picture.NO_GROUP_BANNER))
                .build());
  }

  @Test
  void linkedAlumniAddTheirYearsInOneCommonOrder() {
    var digit = given.superGroup("digIT", "committee");
    given.group("digit24", digit, 2024, null);
    given.group("digit22", digit, 2022, null);
    var veterans = given.alumniOf(digit, "veterans");
    var didit = given.alumniOf(digit, "didIT");
    given.group("didit23", didit, 2023, null);
    given.group("didit21", didit, 2021, null);

    var page = page(signIn(given.member("alice")), digit);

    assertThat(page.getGroupsList())
        .extracting(YearbookGroup::getPrettyName, YearbookGroup::getPosition)
        .containsExactly(tuple("digit24 24", 0), tuple("digit22 22", 2));
    assertThat(page.getAlumniList())
        .extracting(AlumniYearbook::getSuperGroup)
        .containsExactly(ref(didit, "didIT", "alumni"), ref(veterans, "veterans", "alumni"));
    assertThat(page.getAlumni(0).getGroupsList())
        .extracting(YearbookGroup::getPrettyName, YearbookGroup::getPosition)
        .containsExactly(tuple("didit23 23", 1), tuple("didit21 21", 3));
    assertThat(page.getAlumni(1).getGroupsList()).isEmpty();
    assertThat(page.hasAlumniOf()).isFalse();
  }

  @Test
  void anAlumniGroupLinksToItsCurrentGroupAndShowsOnlyItsOwnYears() {
    var digit = given.superGroup("digIT", "committee");
    given.group("digit24", digit, 2024, null);
    var didit = given.alumniOf(digit, "didIT");
    given.alumniOf(digit, "veterans");
    given.group("didit21", didit, 2021, null);

    var page = page(signIn(given.member("alice")), didit);

    assertThat(page.getAlumniOf()).isEqualTo(ref(digit, "digIT", "committee"));
    assertThat(page.getAlumniList()).isEmpty();
    assertThat(page.getGroupsList())
        .extracting(YearbookGroup::getPrettyName, YearbookGroup::getPosition)
        .containsExactly(tuple("didit21 21", 0));
  }

  @Test
  void anAdminAlsoSeesWhatTheEditFormNeeds() {
    var digit = given.superGroup("digIT", "committee");
    db.update("UPDATE g_super_group SET version=NULL WHERE super_group_id=?", digit);
    given.superGroupType("board");
    given.superGroupType("alumni");

    assertThat(page(signIn(given.admin("alice")), digit).getAdmin())
        .isEqualTo(
            SuperGroupAdminDetails.newBuilder()
                .setName("digit")
                .setSvDescription("Beskrivning av digit")
                .addTypes("alumni")
                .addTypes("board")
                .addTypes("committee")
                .build());
    assertThat(page(signIn(given.member("bella")), digit).hasAdmin()).isFalse();
  }

  @Test
  void aSuperGroupThatDoesNotExistIsNotFound() {
    var superGroups = signIn(given.member("alice")).rpc(SuperGroupsServiceRpc.class);

    for (String id : new String[] {UUID.randomUUID().toString(), "../admins"}) {
      var refused =
          refused(
              () -> superGroups.getSuperGroup(GetSuperGroupRequest.newBuilder().setId(id).build()));
      assertThat(refused.code()).isEqualTo("not_found");
      assertThat(refused.text()).isEqualTo("Super group not found");
    }
  }

  private static SuperGroupRef ref(UUID id, String name, String type) {
    return SuperGroupRef.newBuilder()
        .setId(id.toString())
        .setPrettyName(name)
        .setType(type)
        .build();
  }

  private static GetSuperGroupResponse page(Browser browser, UUID superGroup) {
    return browser
        .rpc(SuperGroupsServiceRpc.class)
        .getSuperGroup(GetSuperGroupRequest.newBuilder().setId(superGroup.toString()).build());
  }
}
