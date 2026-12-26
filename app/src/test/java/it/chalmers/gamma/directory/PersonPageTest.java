package it.chalmers.gamma.directory;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import com.google.protobuf.ByteString;
import it.chalmers.gamma.rpc.v1.GetGroupRequest;
import it.chalmers.gamma.rpc.v1.GetPersonRequest;
import it.chalmers.gamma.rpc.v1.GetPersonResponse;
import it.chalmers.gamma.rpc.v1.GroupsServiceRpc;
import it.chalmers.gamma.rpc.v1.MeServiceRpc;
import it.chalmers.gamma.rpc.v1.PeopleServiceRpc;
import it.chalmers.gamma.rpc.v1.PersonMate;
import it.chalmers.gamma.rpc.v1.PersonMembership;
import it.chalmers.gamma.rpc.v1.RemoveAvatarRequest;
import it.chalmers.gamma.rpc.v1.SetAvatarRequest;
import it.chalmers.gamma.testing.Browser;
import it.chalmers.gamma.testing.GammaTest;
import it.chalmers.gamma.testing.Picture;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class PersonPageTest extends GammaTest {

  @Test
  void aPersonIsShownWithTheirPostsAndWhoTheyWorkedWith() {
    var chairman = given.post("Chairman");
    var digit = given.superGroup("digIT", "committee");
    var group = given.group("digIT", digit, 2024, 2025);
    given.images(group, null, "cover.jpg");
    var alice = given.member("alice", "Ali", "Alice", "Andersson");
    var bella = given.member("bella", "Bell", "Bella", "Berg");
    given.avatar(alice, "alice.png");
    given.avatar(bella, "bella.png");
    given.membership(alice, group, chairman, "Boss");
    given.membership(bella, group, chairman);

    assertThat(page(signIn(bella), alice.id()))
        .isEqualTo(
            GetPersonResponse.newBuilder()
                .setId(alice.id())
                .setNick("Ali")
                .setFirstName("Alice")
                .setLastName("Andersson")
                .setCid("alice")
                .setAvatarVersion(Picture.versionOf("alice.png"))
                .addMemberships(
                    PersonMembership.newBuilder()
                        .setGroupId(group.toString())
                        .setGroupName("digIT 24/25")
                        .setGroupBannerVersion(Picture.versionOf("cover.jpg"))
                        .setSuperGroupId(digit.toString())
                        .setPostId(chairman.toString())
                        .setPostName("Chairman")
                        .setUnofficialPostName("Boss"))
                .addMates(
                    PersonMate.newBuilder()
                        .setUserId(bella.id())
                        .setNick("Bell")
                        .setFirstName("Bella")
                        .setLastName("Berg")
                        .setAvatarVersion(Picture.versionOf("bella.png"))
                        .setGroupId(group.toString())
                        .setGroupName("digIT 24/25")
                        .setSuperGroupId(digit.toString()))
                .build());
  }

  @Test
  void postsAreListedNewestGroupFirst() {
    var chairman = given.post("Chairman");
    var treasurer = given.post("Treasurer");
    var digit = given.superGroup("digIT", "committee");
    var didit = given.superGroup("didIT", "alumni");
    var alice = given.member("alice");
    given.membership(alice, given.group("digIT", digit, 2023, null), treasurer);
    var newest = given.group("styrIT", given.superGroup("styrIT", "board"), 2024, null);
    given.membership(alice, newest, treasurer);
    given.membership(alice, newest, chairman);
    given.membership(alice, given.group("didIT", didit, 2020, null), chairman);
    given.group("digIT26", digit, 2026, null);

    assertThat(page(signIn(alice), alice.id()).getMembershipsList())
        .extracting(
            PersonMembership::getGroupName,
            PersonMembership::getPostName,
            PersonMembership::getAlumni)
        .containsExactly(
            tuple("styrIT 24", "Chairman", false),
            tuple("styrIT 24", "Treasurer", false),
            tuple("digIT 23", "Treasurer", false),
            tuple("didIT 20", "Chairman", true));
  }

  @Test
  void everyMateIsListedOnceWithTheNewestGroupTheyShared() {
    var chairman = given.post("Chairman");
    var member = given.post("Member");
    var digit = given.superGroup("digIT", "committee");
    var older = given.group("digIT-b", digit, 2023, null);
    var newer = given.group("digIT-a", digit, 2024, null);
    var alice = given.member("alice");
    var bella = given.member("bella");
    var caesar = given.member("caesar");
    var stranger = given.member("stranger");
    for (UUID group : new UUID[] {older, newer}) {
      given.membership(alice, group, chairman);
      given.membership(bella, group, member);
    }
    given.membership(bella, newer, chairman);
    given.membership(caesar, older, member);
    given.membership(
        stranger, given.group("other", given.superGroup("other", "committee")), member);

    assertThat(page(signIn(alice), alice.id()).getMatesList())
        .extracting(PersonMate::getNick, PersonMate::getGroupName)
        .containsExactly(tuple("bella", "digIT-a 24"), tuple("caesar", "digIT-b 23"));
  }

  @Test
  void aPersonWithoutGroupsHasNoHistory() {
    var alice = given.member("alice");

    var page = page(signIn(alice), alice.id());

    assertThat(page.getMembershipsList()).isEmpty();
    assertThat(page.getMatesList()).isEmpty();
  }

  @Test
  void someoneWhoDoesNotExistIsNotFound() {
    var alice = signIn(given.member("alice"));

    for (String id : new String[] {UUID.randomUUID().toString(), "../admins", ""}) {
      var refused = refused(() -> page(alice, id));
      assertThat(refused.code()).isEqualTo("not_found");
      assertThat(refused.text()).isEqualTo("The user was not found.");
    }
  }

  @Test
  void aNewAvatarHasTheSameVersionEverywhereUntilItIsRemoved() {
    var alice = given.member("alice");
    var group = given.group("digIT", given.superGroup("digIT", "committee"));
    given.membership(alice, group, given.post("Chairman"));
    var browser = signIn(alice);
    var me = browser.rpc(MeServiceRpc.class);

    var uploaded =
        me.setAvatar(
                SetAvatarRequest.newBuilder()
                    .setImage(ByteString.copyFrom(Picture.png(0).bytes()))
                    .build())
            .getAvatarVersion();

    assertThat(uploaded).matches("[0-9a-f]{16}").isNotEqualTo(Picture.NO_AVATAR);
    assertThat(page(browser, alice.id()).getAvatarVersion()).isEqualTo(uploaded);
    assertThat(avatarInGroup(browser, group)).isEqualTo(uploaded);
    assertThat(
            browser
                .get("/images/user/avatar/" + alice.id() + "?v=" + uploaded)
                .header("Cache-Control"))
        .contains("immutable");

    var removed = me.removeAvatar(RemoveAvatarRequest.getDefaultInstance()).getAvatarVersion();

    assertThat(removed).isEqualTo(Picture.NO_AVATAR);
    assertThat(page(browser, alice.id()).getAvatarVersion()).isEqualTo(Picture.NO_AVATAR);
    assertThat(avatarInGroup(browser, group)).isEqualTo(Picture.NO_AVATAR);
  }

  private static String avatarInGroup(Browser browser, UUID group) {
    return browser
        .rpc(GroupsServiceRpc.class)
        .getGroup(GetGroupRequest.newBuilder().setId(group.toString()).build())
        .getGroup()
        .getMembers(0)
        .getAvatarVersion();
  }

  private static GetPersonResponse page(Browser browser, String id) {
    return browser
        .rpc(PeopleServiceRpc.class)
        .getPerson(GetPersonRequest.newBuilder().setId(id).build());
  }
}
