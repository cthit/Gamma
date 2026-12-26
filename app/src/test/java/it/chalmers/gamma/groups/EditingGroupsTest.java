package it.chalmers.gamma.groups;

import static it.chalmers.gamma.groups.Requests.STALE;
import static it.chalmers.gamma.groups.Requests.group;
import static it.chalmers.gamma.groups.Requests.groupFields;
import static it.chalmers.gamma.groups.Requests.holds;
import static it.chalmers.gamma.groups.Requests.outcome;
import static it.chalmers.gamma.groups.Requests.roster;
import static it.chalmers.gamma.groups.Requests.setImage;
import static it.chalmers.gamma.groups.Requests.update;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.entry;

import it.chalmers.gamma.rpc.v1.DeleteGroupRequest;
import it.chalmers.gamma.rpc.v1.GetGroupResponse;
import it.chalmers.gamma.rpc.v1.GroupImageKind;
import it.chalmers.gamma.rpc.v1.GroupsServiceRpc;
import it.chalmers.gamma.rpc.v1.UpdateGroupRequest;
import it.chalmers.gamma.rpc.v1.YearKind;
import it.chalmers.gamma.testing.GammaTest;
import it.chalmers.gamma.testing.Person;
import it.chalmers.gamma.testing.Refused;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class EditingGroupsTest extends GammaTest {

  private Person alice;
  private Person bruno;
  private UUID digit;
  private UUID digit25;
  private UUID chairman;
  private UUID cashier;
  private GroupsServiceRpc groups;

  @BeforeEach
  void digitWithTwoMembers() {
    this.alice = this.given.admin("alice");
    this.bruno = this.given.member("bruno");
    this.digit = this.given.superGroup("digit", "committee");
    this.digit25 = this.given.group("digit-25", this.digit);
    this.chairman = this.given.post("Chairman");
    this.cashier = this.given.post("Cashier");
    this.given.membership(this.alice, this.digit25, this.chairman);
    this.given.membership(this.bruno, this.digit25, this.cashier);
    this.groups = signIn(this.alice).rpc(GroupsServiceRpc.class);
  }

  @Test
  void theDetailsAndTheRosterAreSavedTogether() {
    var styrit = given.superGroup("styrit", "board");

    groups.updateGroup(
        update(
            digit25,
            1,
            groupFields("digit-26", styrit, holds(bruno, chairman, "Boss"))
                .setPrettyName("digIT")
                .setYearKind(YearKind.YEAR_KIND_ONE)
                .setYearStart(2026)));

    var saved = shown();
    assertThat(saved.getAdmin().getName()).isEqualTo("digit-26");
    assertThat(saved.getGroup().getPrettyName()).isEqualTo("digIT 26");
    assertThat(saved.getGroup().getSuperGroup().getId()).isEqualTo(styrit.toString());
    assertThat(roster(saved.getGroup().getMembersList())).containsExactly("bruno: Chairman (Boss)");
  }

  @Test
  void everySaveOfTheFormRaisesTheVersionByTwo() {
    groups.updateGroup(update(digit25, 1, groupFields("digit-26", digit)));
    assertThat(shown().getGroup().getVersion()).isEqualTo(3);

    groups.updateGroup(update(digit25, 3, groupFields("digit-27", digit)));
    assertThat(shown().getGroup().getVersion()).isEqualTo(5);
  }

  @Test
  void theImagesAndTheAgeOfTheGroupStayWhenItsDetailsChange() {
    var avatar = Picture.png(0xff0000);
    var banner = Picture.jpg(0x00ff00);
    groups.setGroupImage(setImage(digit25, GroupImageKind.GROUP_IMAGE_KIND_AVATAR, avatar));
    groups.setGroupImage(setImage(digit25, GroupImageKind.GROUP_IMAGE_KIND_BANNER, banner));
    db.update("UPDATE g_group SET created_at='2020-05-01'");

    groups.updateGroup(update(digit25, 3, groupFields("digit-26", digit)));

    assertThat(browser().get("/images/group/avatar/" + digit25).body()).isEqualTo(avatar.asBody());
    assertThat(browser().get("/images/group/banner/" + digit25).body()).isEqualTo(banner.asBody());
    assertThat(db.queryForObject("SELECT created_at::date::text FROM g_group", String.class))
        .isEqualTo("2020-05-01");
  }

  @Test
  void anEditOfAnOlderVersionIsRefused() {
    groups.updateGroup(update(digit25, 1, groupFields("digit-26", digit)));

    var refused =
        refused(() ->
            groups.updateGroup(
                update(digit25, 1, groupFields("mine", digit, holds(alice, cashier)))));

    assertThat(refused.code()).isEqualTo("aborted");
    assertThat(refused.text()).isEqualTo(STALE);
    assertThat(shown().getAdmin().getName()).isEqualTo("digit-26");
    assertThat(shown().getGroup().getMembersList()).isEmpty();
  }

  @Test
  void invalidFieldsAreReportedAndNothingIsSaved() {
    var refused = refused(() -> groups.updateGroup(update(digit25, 1, groupFields("no", digit))));

    assertThat(refused.fields())
        .containsExactly(
            entry("name", "Must be lowercase letters a - z, '-' and be of length between 3 - 30"));
    assertUnchanged();
  }

  @Test
  void theNameOfAnotherGroupIsRefused() {
    given.group("digit-26", digit);

    var refused =
        refused(() -> groups.updateGroup(update(digit25, 1, groupFields("digit-26", digit))));

    assertNameIsTaken(refused);
  }

  @Test
  void aNameTakenAfterItWasCheckedIsRefusedToo() throws Exception {
    try (var other = hold("SELECT 1")) {
      other
          .db()
          .update(
              """
              INSERT INTO g_group(group_id,e_name,pretty_name,super_group_id,version,created_at,updated_at)
              VALUES(gen_random_uuid(),'digit-26','digit-26',?,1,now(),now())
              """,
              digit);
      var save =
          inBackground(
              () -> groups.updateGroup(update(digit25, 1, groupFields("digit-26", digit))));
      other.awaitWaiter();
      other.commit();

      assertNameIsTaken(refused(save::answer));
    }
  }

  @Test
  void aMissingPostLeavesTheGroupAsItWas() {
    var fields =
        groupFields("digit-26", digit, holds(bruno, chairman), holds(alice, UUID.randomUUID()));

    var refused = refused(() -> groups.updateGroup(update(digit25, 1, fields)));

    assertSomethingIsGone(refused);
  }

  @Test
  void aMissingPersonLeavesTheGroupAsItWas() {
    var nobody = new Person(UUID.randomUUID(), "nobody", "nobody@example.org");
    var fields = groupFields("digit-26", digit, holds(bruno, chairman), holds(nobody, cashier));

    var refused = refused(() -> groups.updateGroup(update(digit25, 1, fields)));

    assertSomethingIsGone(refused);
  }

  @Test
  void aMissingSuperGroupLeavesTheGroupAsItWas() {
    var fields = groupFields("digit-26", UUID.randomUUID(), holds(bruno, chairman));

    var refused = refused(() -> groups.updateGroup(update(digit25, 1, fields)));

    assertThat(refused.code()).isEqualTo("invalid_argument");
    assertThat(refused.fields()).containsExactly(entry("superGroupId", "Choose a super group"));
    assertUnchanged();
  }

  @Test
  void aGroupThatDoesNotExistIsNotFound() {
    var fields = groupFields("digit-26", digit);

    assertNotFound(refused(() -> groups.updateGroup(update(UUID.randomUUID(), 0, fields))));
    assertNotFound(
        refused(() ->
            groups.updateGroup(
                UpdateGroupRequest.newBuilder().setId("digit-25").setGroup(fields).build())));
    assertThat(db.queryForObject("SELECT count(*) FROM g_group", Integer.class)).isOne();
  }

  @Test
  void onlyOneOfTwoSavesAtTheSameTimeIsAccepted() throws Exception {
    var other = signIn(alice).rpc(GroupsServiceRpc.class);
    try (var lock = hold("SELECT 1 FROM g_group WHERE group_id=? FOR UPDATE", digit25)) {
      var first =
          inBackground(() -> groups.updateGroup(update(digit25, 1, groupFields("first", digit))));
      var second =
          inBackground(() -> other.updateGroup(update(digit25, 1, groupFields("second", digit))));
      lock.awaitWaiters(2);
      lock.commit();

      assertThat(List.of(outcome(first::answer), outcome(second::answer)))
          .containsExactlyInAnyOrder("ok", "aborted");
    }
    assertThat(shown().getGroup().getVersion()).isEqualTo(3);
    assertThat(shown().getGroup().getMembersList()).isEmpty();
  }

  @Test
  void aGroupDeletedDuringTheSaveDoesNotComeBack() throws Exception {
    try (var lock = hold("SELECT 1 FROM g_group WHERE group_id=? FOR UPDATE", digit25)) {
      var save =
          inBackground(
              () -> groups.updateGroup(update(digit25, 1, groupFields("digit-26", digit))));
      lock.awaitWaiter();
      lock.db().update("DELETE FROM g_group WHERE group_id=?", digit25);
      lock.commit();

      assertThat(refused(save::answer).code()).isEqualTo("aborted");
    }
    assertThat(db.queryForObject("SELECT count(*) FROM g_group", Integer.class)).isZero();
  }

  @Test
  void anOldGroupWithoutAVersionThatIsDeletedDuringTheSaveComesBack() throws Exception {
    db.update("UPDATE g_group SET version=NULL");
    try (var lock = hold("SELECT 1 FROM g_group WHERE group_id=? FOR UPDATE", digit25)) {
      var save =
          inBackground(
              () -> groups.updateGroup(update(digit25, 0, groupFields("digit-26", digit))));
      lock.awaitWaiter();
      lock.db().update("DELETE FROM g_group WHERE group_id=?", digit25);
      lock.commit();

      assertThat(outcome(save::answer)).isEqualTo("ok");
    }
    assertThat(shown().getAdmin().getName()).isEqualTo("digit-26");
  }

  @Test
  void anOldGroupWithoutAVersionIsSavedOnceFromTheSameForm() {
    db.update("UPDATE g_group SET version=NULL");
    assertThat(shown().getAdmin().getVersion()).isZero();

    groups.updateGroup(update(digit25, 0, groupFields("digit-26", digit)));
    var second =
        refused(() -> groups.updateGroup(update(digit25, 0, groupFields("digit-27", digit))));

    assertThat(second.code()).isEqualTo("aborted");
    assertThat(shown().getAdmin().getName()).isEqualTo("digit-26");
    assertThat(shown().getAdmin().getVersion()).isEqualTo(2);
  }

  @Test
  void anOldGroupWithoutAVersionIsNotSavedOverANewImage() {
    db.update("UPDATE g_group SET version=NULL");
    var changed =
        groups.setGroupImage(
            setImage(digit25, GroupImageKind.GROUP_IMAGE_KIND_AVATAR, Picture.png(0)));

    var refused =
        refused(() -> groups.updateGroup(update(digit25, 0, groupFields("digit-26", digit))));

    assertThat(changed.getGroupVersion()).isEqualTo(1);
    assertThat(refused.code()).isEqualTo("aborted");
    assertThat(shown().getAdmin().getVersion()).isEqualTo(1);
    assertThat(shown().getGroup().getHasAvatar()).isTrue();
  }

  @Test
  void aDeletedGroupIsGoneWithItsMembershipsOnly() {
    var other = given.group("digit-24", digit);
    given.membership(bruno, other, chairman);

    groups.deleteGroup(DeleteGroupRequest.newBuilder().setId(digit25.toString()).build());

    assertNotFound(refused(() -> groups.getGroup(group(digit25))));
    assertThat(db.queryForList("SELECT group_id FROM g_membership", UUID.class))
        .containsExactly(other);
    assertThat(db.queryForObject("SELECT count(*) FROM g_user", Integer.class)).isEqualTo(2);
  }

  @Test
  void deletingAGroupThatDoesNotExistIsNotFound() {
    assertNotFound(refused(() -> delete(UUID.randomUUID().toString())));
    assertNotFound(refused(() -> delete("digit-25")));
  }

  private void delete(String id) {
    groups.deleteGroup(DeleteGroupRequest.newBuilder().setId(id).build());
  }

  private GetGroupResponse shown() {
    return groups.getGroup(group(digit25));
  }

  private void assertUnchanged() {
    assertThat(shown().getAdmin().getName()).isEqualTo("digit-25");
    assertThat(shown().getAdmin().getVersion()).isEqualTo(1);
    assertThat(roster(shown().getGroup().getMembersList()))
        .containsExactly("alice: Chairman", "bruno: Cashier");
  }

  private void assertNameIsTaken(Refused refused) {
    assertThat(refused.code()).isEqualTo("invalid_argument");
    assertThat(refused.fields()).containsExactly(entry("name", "Group with name already exists"));
    assertUnchanged();
    assertThat(
            db.queryForList("SELECT e_name FROM g_group WHERE group_id<>?", String.class, digit25))
        .containsExactly("digit-26");
  }

  private void assertSomethingIsGone(Refused refused) {
    assertThat(refused.code()).isEqualTo("failed_precondition");
    assertThat(refused.text())
        .isEqualTo("A member or post no longer exists. Reload the page and try again.");
    assertUnchanged();
  }

  private static void assertNotFound(Refused refused) {
    assertThat(refused.code()).isEqualTo("not_found");
    assertThat(refused.text()).isEqualTo("Group not found");
  }
}
