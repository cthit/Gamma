package it.chalmers.gamma.images;

import static it.chalmers.gamma.rpc.v1.GroupImageKind.GROUP_IMAGE_KIND_AVATAR;
import static it.chalmers.gamma.rpc.v1.GroupImageKind.GROUP_IMAGE_KIND_BANNER;
import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.testing.GammaTest;
import it.chalmers.gamma.testing.HeldLock;
import it.chalmers.gamma.testing.Page;
import it.chalmers.gamma.testing.Person;
import it.chalmers.gamma.testing.Picture;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

/** Images that change at the same time as something else in the group. */
class GroupImageRacesTest extends GammaTest {

  private static final Picture RED = Picture.png(0xff0000);
  private static final Picture BLUE = Picture.jpg(0x0000ff);

  private Person alice;
  private UUID group;
  private GroupPictures member;

  @BeforeEach
  void aGroupWithAMemberAndABanner() {
    this.alice = given.member("alice");
    this.group = given.group("digit-25", given.committee("digit"));
    given.membership(this.alice, this.group, given.post("Chairman"));
    this.member = new GroupPictures(signIn(this.alice), this.group);
    this.member.set(GROUP_IMAGE_KIND_BANNER, BLUE);
  }

  @Test
  void aMemberRemovedFromTheGroupDuringTheUploadIsRefusedAndTheirFileDeleted() {
    var files = Uploads.in(uploads);

    var refused =
        refused(() ->
            holdGroup()
                .during(
                    () -> this.member.set(GROUP_IMAGE_KIND_AVATAR, RED), this::removeTheMember));

    assertThat(refused.code()).isEqualTo("permission_denied");
    assertThat(Uploads.in(uploads)).isEqualTo(files);
    assertThat(this.member.shown().getVersion()).isEqualTo(2);
    assertThat(this.member.shown().getHasAvatar()).isFalse();
  }

  @Test
  void aMemberRemovedFromTheGroupMeanwhileCannotRemoveAnImage() {
    var refused =
        refused(() ->
            holdGroup()
                .during(() -> this.member.remove(GROUP_IMAGE_KIND_BANNER), this::removeTheMember));

    assertThat(refused.code()).isEqualTo("permission_denied");
    assertThat(this.member.shown().getVersion()).isEqualTo(2);
    assertThat(this.member.shown().getHasBanner()).isTrue();
    assertThat(count("g_image_removal")).isZero();
  }

  @Test
  void evenRemovingAnAbsentAvatarReportsAGroupDeletedMeanwhile() {
    var admin = new GroupPictures(signIn(given.admin("root")), this.group);

    var refused =
        refused(() ->
            holdGroup()
                .during(
                    () -> admin.remove(GROUP_IMAGE_KIND_AVATAR),
                    other -> {
                      other.update("DELETE FROM g_membership WHERE group_id=?", this.group);
                      other.update("DELETE FROM g_group WHERE group_id=?", this.group);
                    }));

    assertThat(refused.code()).isEqualTo("not_found");
    assertThat(refused.text()).isEqualTo("Group not found");
  }

  @Test
  void anUploadToAGroupThatIsDeletedMeanwhileLeavesNoFile() {
    var admin = new GroupPictures(signIn(given.admin("root")), this.group);
    var files = Uploads.in(uploads);

    var refused =
        refused(() ->
            holdGroup()
                .during(
                    () -> admin.set(GROUP_IMAGE_KIND_AVATAR, RED),
                    other -> {
                      other.update("DELETE FROM g_membership");
                      other.update("DELETE FROM g_group");
                    }));

    assertThat(refused.code()).isEqualTo("not_found");
    assertThat(refused.text()).isEqualTo("Group not found");
    assertThat(Uploads.in(uploads)).isEqualTo(files);
  }

  @Test
  void anAvatarAndABannerUploadedAtTheSameTimeAreBothKept() {
    var other = new GroupPictures(signIn(this.alice), this.group);

    var calls =
        holdGroup()
            .inOrder(
                () -> this.member.set(GROUP_IMAGE_KIND_AVATAR, RED),
                () -> other.set(GROUP_IMAGE_KIND_BANNER, RED));

    assertThat(calls).extracting(call -> call.answer().getGroupVersion()).containsExactly(3, 4);
    assertThat(RED.isShownBy(served("avatar"))).isTrue();
    assertThat(RED.isShownBy(served("banner"))).isTrue();
  }

  @Test
  void twoAvatarsUploadedAtTheSameTimeEachAnswerWithTheirOwnVersion() {
    var other = new GroupPictures(signIn(this.alice), this.group);

    var calls =
        holdGroup()
            .inOrder(
                () -> this.member.set(GROUP_IMAGE_KIND_AVATAR, RED),
                () -> other.set(GROUP_IMAGE_KIND_AVATAR, BLUE));

    var first = calls.getFirst().answer();
    var last = calls.getLast().answer();
    assertThat(last.getGroupVersion()).isGreaterThan(first.getGroupVersion());
    assertThat(last.getVersion()).isNotEqualTo(first.getVersion());
    assertThat(this.member.shown().getAvatarVersion()).isEqualTo(last.getVersion());
    assertThat(BLUE.isShownBy(served("avatar"))).isTrue();
    assertThat(count("g_image_removal")).isOne();
  }

  private HeldLock holdGroup() {
    return hold("SELECT 1 FROM g_group WHERE group_id=? FOR UPDATE", this.group);
  }

  private void removeTheMember(JdbcTemplate other) {
    other.update("DELETE FROM g_membership WHERE user_id=?", this.alice.uuid());
  }

  private Page served(String kind) {
    return browser().get("/images/group/" + kind + "/" + this.group);
  }
}
