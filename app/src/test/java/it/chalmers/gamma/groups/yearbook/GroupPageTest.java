package it.chalmers.gamma.groups.yearbook;

import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.rpc.v1.GetGroupRequest;
import it.chalmers.gamma.rpc.v1.GetGroupResponse;
import it.chalmers.gamma.rpc.v1.Group;
import it.chalmers.gamma.rpc.v1.GroupAdminDetails;
import it.chalmers.gamma.rpc.v1.GroupMember;
import it.chalmers.gamma.rpc.v1.GroupsServiceRpc;
import it.chalmers.gamma.rpc.v1.SuperGroupRef;
import it.chalmers.gamma.rpc.v1.YearKind;
import it.chalmers.gamma.testing.Browser;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class GroupPageTest extends YearbookSetup {

  @Test
  void aMemberSeesEveryoneInTheOrderOfTheirPostsAndTheirOwnPosts() {
    var chairman = given.post("Chairman");
    var treasurer = given.post("Treasurer");
    var digit = superGroup("digIT", "committee");
    var group = group("digit24", digit, 2024, 2025);
    prettyName(group, "digIT");
    db.update("UPDATE g_group SET version=7 WHERE group_id=?", group);
    var alice = member("alice", "Ali", "Alice", "Andersson");
    var bella = member("bella", "Bell", "Bella", "Berg");
    avatar(bella, "bella.png");
    given.membership(alice, group, treasurer, "Kassör");
    given.membership(bella, group, chairman);

    var page = page(signIn(alice), group);

    var ali =
        GroupMember.newBuilder()
            .setUserId(alice.id())
            .setNick("Ali")
            .setFirstName("Alice")
            .setLastName("Andersson")
            .setPostId(treasurer.toString())
            .setPostName("Treasurer")
            .setUnofficialPostName("Kassör")
            .setAvatarVersion(NO_AVATAR);
    var bell =
        GroupMember.newBuilder()
            .setUserId(bella.id())
            .setNick("Bell")
            .setFirstName("Bella")
            .setLastName("Berg")
            .setPostId(chairman.toString())
            .setPostName("Chairman")
            .setAvatarVersion(version("bella.png"));
    assertThat(page)
        .isEqualTo(
            GetGroupResponse.newBuilder()
                .setGroup(
                    Group.newBuilder()
                        .setId(group.toString())
                        .setPrettyName("digIT 24/25")
                        .setYearsOrName("24/25")
                        .setSuperGroup(
                            SuperGroupRef.newBuilder()
                                .setId(digit.toString())
                                .setPrettyName("digIT")
                                .setType("committee"))
                        .addMembers(bell)
                        .addMembers(ali)
                        .setAvatarVersion(NO_GROUP_AVATAR)
                        .setBannerVersion(NO_GROUP_BANNER)
                        .setVersion(7))
                .setCanEditImages(true)
                .addMyPosts(ali)
                .build());
  }

  @Test
  void aGroupWithoutYearsIsShownByItsName() {
    var group = group("kandidatmiddagen", superGroup("digIT", "committee"));

    var shown = page(signIn(given.member("alice")), group).getGroup();

    assertThat(shown.getPrettyName()).isEqualTo("kandidatmiddagen");
    assertThat(shown.getYearsOrName()).isEqualTo("kandidatmiddagen");
  }

  @Test
  void someoneElseMayNotEditTheImagesAndHasNoPosts() {
    var group = group("digit24", superGroup("digIT", "committee"), 2024, null);
    given.membership(given.member("alice"), group, given.post("Chairman"));

    var page = page(signIn(given.member("bella")), group);

    assertThat(page.getCanEditImages()).isFalse();
    assertThat(page.getMyPostsList()).isEmpty();
    assertThat(page.hasAdmin()).isFalse();
  }

  @Test
  void anAdminAlsoSeesWhatTheEditFormNeeds() {
    var digit = superGroup("digIT", "committee");
    var span = group("digit24", digit, 2024, 2025);
    prettyName(span, "digIT");
    var single = group("digit23", digit, 2023, null);
    var undated = group("digit", digit);
    db.update("UPDATE g_group SET version=NULL WHERE group_id=?", undated);
    var admin = signIn(given.admin("alice"));

    assertThat(page(admin, span).getCanEditImages()).isTrue();
    assertThat(page(admin, span).getAdmin())
        .isEqualTo(
            GroupAdminDetails.newBuilder()
                .setVersion(1)
                .setName("digit24")
                .setBaseName("digIT")
                .setYearKind(YearKind.YEAR_KIND_TWO)
                .setYearStart(2024)
                .build());
    assertThat(page(admin, single).getAdmin().getYearKind()).isEqualTo(YearKind.YEAR_KIND_ONE);
    assertThat(page(admin, undated).getAdmin())
        .isEqualTo(
            GroupAdminDetails.newBuilder()
                .setName("digit")
                .setBaseName("digit")
                .setYearKind(YearKind.YEAR_KIND_NONE)
                .build());
  }

  @Test
  void thePageTellsWhichImagesWereUploaded() {
    var group = group("digit24", superGroup("digIT", "committee"));
    images(group, null, "cover.jpg");

    var shown = page(signIn(given.member("alice")), group).getGroup();

    assertThat(shown.getHasAvatar()).isFalse();
    assertThat(shown.getAvatarVersion()).isEqualTo(NO_GROUP_AVATAR);
    assertThat(shown.getHasBanner()).isTrue();
    assertThat(shown.getBannerVersion()).isEqualTo(version("cover.jpg"));
  }

  @Test
  void aGroupThatDoesNotExistIsNotFound() {
    var alice = signIn(given.member("alice")).rpc(GroupsServiceRpc.class);

    for (String id : new String[] {UUID.randomUUID().toString(), "../admins", ""}) {
      var refused = refused(() -> alice.getGroup(GetGroupRequest.newBuilder().setId(id).build()));
      assertThat(refused.code()).isEqualTo("not_found");
      assertThat(refused.text()).isEqualTo("Group not found");
    }
  }

  private static GetGroupResponse page(Browser browser, UUID group) {
    return browser
        .rpc(GroupsServiceRpc.class)
        .getGroup(GetGroupRequest.newBuilder().setId(group.toString()).build());
  }
}
