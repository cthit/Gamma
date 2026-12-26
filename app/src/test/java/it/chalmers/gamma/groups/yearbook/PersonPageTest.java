package it.chalmers.gamma.groups.yearbook;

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
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.UUID;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.Test;

class PersonPageTest extends YearbookSetup {

  @Test
  void aPersonIsShownWithTheirPostsAndWhoTheyWorkedWith() {
    var chairman = given.post("Chairman");
    var digit = superGroup("digIT", "committee");
    var group = group("digIT", digit, 2024, 2025);
    images(group, null, "cover.jpg");
    var alice = member("alice", "Ali", "Alice", "Andersson");
    var bella = member("bella", "Bell", "Bella", "Berg");
    avatar(alice, "alice.png");
    avatar(bella, "bella.png");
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
                .setAvatarVersion(version("alice.png"))
                .addMemberships(
                    PersonMembership.newBuilder()
                        .setGroupId(group.toString())
                        .setGroupName("digIT 24/25")
                        .setGroupBannerVersion(version("cover.jpg"))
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
                        .setAvatarVersion(version("bella.png"))
                        .setGroupId(group.toString())
                        .setGroupName("digIT 24/25")
                        .setSuperGroupId(digit.toString()))
                .build());
  }

  @Test
  void postsAreListedNewestGroupFirst() {
    var chairman = given.post("Chairman");
    var treasurer = given.post("Treasurer");
    var digit = superGroup("digIT", "committee");
    var didit = superGroup("didIT", "alumni");
    var alice = given.member("alice");
    given.membership(alice, group("digIT", digit, 2023, null), treasurer);
    var newest = group("styrIT", superGroup("styrIT", "board"), 2024, null);
    given.membership(alice, newest, treasurer);
    given.membership(alice, newest, chairman);
    given.membership(alice, group("didIT", didit, 2020, null), chairman);
    group("digIT26", digit, 2026, null);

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
    var digit = superGroup("digIT", "committee");
    var older = group("digIT-b", digit, 2023, null);
    var newer = group("digIT-a", digit, 2024, null);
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
    given.membership(stranger, group("other", superGroup("other", "committee")), member);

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
  void aNewAvatarHasTheSameVersionEverywhereUntilItIsRemoved() throws IOException {
    var alice = given.member("alice");
    var group = group("digIT", superGroup("digIT", "committee"));
    given.membership(alice, group, given.post("Chairman"));
    var browser = signIn(alice);
    var me = browser.rpc(MeServiceRpc.class);

    var uploaded =
        me.setAvatar(SetAvatarRequest.newBuilder().setImage(png()).build()).getAvatarVersion();

    assertThat(uploaded).matches("[0-9a-f]{16}").isNotEqualTo(NO_AVATAR);
    assertThat(page(browser, alice.id()).getAvatarVersion()).isEqualTo(uploaded);
    assertThat(avatarInGroup(browser, group)).isEqualTo(uploaded);
    assertThat(
            browser
                .get("/images/user/avatar/" + alice.id() + "?v=" + uploaded)
                .header("Cache-Control"))
        .contains("immutable");

    var removed = me.removeAvatar(RemoveAvatarRequest.getDefaultInstance()).getAvatarVersion();

    assertThat(removed).isEqualTo(NO_AVATAR);
    assertThat(page(browser, alice.id()).getAvatarVersion()).isEqualTo(NO_AVATAR);
    assertThat(avatarInGroup(browser, group)).isEqualTo(NO_AVATAR);
  }

  private static String avatarInGroup(Browser browser, UUID group) {
    return browser
        .rpc(GroupsServiceRpc.class)
        .getGroup(GetGroupRequest.newBuilder().setId(group.toString()).build())
        .getGroup()
        .getMembers(0)
        .getAvatarVersion();
  }

  private static ByteString png() throws IOException {
    var bytes = new ByteArrayOutputStream();
    ImageIO.write(new BufferedImage(4, 4, BufferedImage.TYPE_INT_RGB), "png", bytes);
    return ByteString.copyFrom(bytes.toByteArray());
  }

  private static GetPersonResponse page(Browser browser, String id) {
    return browser
        .rpc(PeopleServiceRpc.class)
        .getPerson(GetPersonRequest.newBuilder().setId(id).build());
  }
}
