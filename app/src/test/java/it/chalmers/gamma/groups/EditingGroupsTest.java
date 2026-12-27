package it.chalmers.gamma.groups;

import static it.chalmers.gamma.groups.Requests.STALE;
import static it.chalmers.gamma.groups.Requests.group;
import static it.chalmers.gamma.groups.Requests.groupFields;
import static it.chalmers.gamma.groups.Requests.holds;
import static it.chalmers.gamma.groups.Requests.roster;
import static it.chalmers.gamma.groups.Requests.update;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.entry;

import com.google.protobuf.ByteString;
import it.chalmers.gamma.rpc.v1.DeleteGroupRequest;
import it.chalmers.gamma.rpc.v1.GetGroupResponse;
import it.chalmers.gamma.rpc.v1.GroupImageKind;
import it.chalmers.gamma.rpc.v1.GroupsServiceRpc;
import it.chalmers.gamma.rpc.v1.SetGroupImageRequest;
import it.chalmers.gamma.rpc.v1.UpdateGroupRequest;
import it.chalmers.gamma.rpc.v1.YearKind;
import it.chalmers.gamma.testing.Background;
import it.chalmers.gamma.testing.GammaTest;
import it.chalmers.gamma.testing.Person;
import it.chalmers.gamma.testing.Picture;
import it.chalmers.gamma.testing.Refused;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

class EditingGroupsTest extends GammaTest {

  private static final String DELETED = "This group no longer exists. Your changes were not saved.";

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
    this.digit = this.given.committee("digit");
    this.digit25 = this.given.group("digit-25", this.digit);
    this.chairman = this.given.post("Chairman");
    this.cashier = this.given.post("Cashier");
    this.given.membership(this.alice, this.digit25, this.chairman);
    this.given.membership(this.bruno, this.digit25, this.cashier);
    this.groups = signIn(this.alice).rpc(GroupsServiceRpc.class);
  }

  @Test
  void theDetailsAndTheRosterAreSavedTogether() {
    var styrit = given.board("styrit");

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
    given.images(digit25, "avatar.png", "banner.jpg");
    db.update("UPDATE g_group SET created_at='2020-05-01'");

    groups.updateGroup(update(digit25, 1, groupFields("digit-26", digit)));

    assertThat(shown().getGroup().getAvatarVersion()).isEqualTo(Picture.versionOf("avatar.png"));
    assertThat(shown().getGroup().getBannerVersion()).isEqualTo(Picture.versionOf("banner.jpg"));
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
  void aNameTakenAfterItWasCheckedIsRefusedToo() {
    var refused =
        refused(() ->
            hold(
                    """
                    INSERT INTO g_group(group_id,e_name,pretty_name,super_group_id,version,created_at,updated_at)
                    VALUES(gen_random_uuid(),'digit-26','digit-26',?,1,now(),now())
                    """,
                    digit)
                .during(
                    () -> groups.updateGroup(update(digit25, 1, groupFields("digit-26", digit)))));

    assertNameIsTaken(refused);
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
  void deletingAMemberWhileMovingThemToAnotherPostLeavesTheGroupIntact() {
    var fields = groupFields("digit-26", digit, holds(bruno, chairman));

    var refused =
        refused(() ->
            hold(bruno)
                .during(
                    () -> groups.updateGroup(update(digit25, 1, fields)),
                    other -> other.update("DELETE FROM g_user WHERE user_id=?", bruno.uuid())));

    assertMissingMemberOrPost(refused);
    var saved = shown();
    assertThat(saved.getAdmin().getName()).isEqualTo("digit-25");
    assertThat(saved.getAdmin().getVersion()).isOne();
    assertThat(roster(saved.getGroup().getMembersList())).containsExactly("alice: Chairman");
  }

  @Test
  void removingAMemberWithTwoPostsWaitsForTheirAccountDeletion() {
    given.membership(bruno, digit25, chairman);
    var withoutBruno = groupFields("digit-26", digit, holds(alice, chairman));

    hold(bruno)
        .during(
            () -> groups.updateGroup(update(digit25, 1, withoutBruno)),
            other -> other.update("DELETE FROM g_user WHERE user_id=?", bruno.uuid()));

    var saved = shown();
    assertThat(saved.getAdmin().getVersion()).isEqualTo(3);
    assertThat(roster(saved.getGroup().getMembersList())).containsExactly("alice: Chairman");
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

    var missing = refused(() -> groups.updateGroup(update(UUID.randomUUID(), 0, fields)));
    assertThat(missing.code()).isEqualTo("not_found");
    assertThat(missing.text()).isEqualTo(DELETED);
    assertNotFound(
        refused(() ->
            groups.updateGroup(
                UpdateGroupRequest.newBuilder().setId("digit-25").setGroup(fields).build())));
    assertThat(count("g_group")).isOne();
  }

  @Test
  void aRosterSaveWaitingForTheGroupLeavesCurrentAndIncomingAccountsFree() {
    var carl = given.member("carl");
    var fields = groupFields("digit-25", digit, holds(bruno, chairman), holds(carl, cashier));

    assertAccountsFreeWhileWaitingForGroup(() -> groups.updateGroup(update(digit25, 1, fields)));

    assertThat(roster(shown().getGroup().getMembersList()))
        .containsExactlyInAnyOrder("bruno: Chairman", "carl: Cashier");
  }

  @Test
  void waitingToDeleteAGroupDoesNotLockItsMembers() {
    assertAccountsFreeWhileWaitingForGroup(() -> delete(digit25.toString()));

    assertThat(count("g_group")).isZero();
  }

  private void assertAccountsFreeWhileWaitingForGroup(Runnable change) {
    hold("SELECT 1 FROM g_group WHERE group_id=? FOR NO KEY UPDATE", digit25)
        .during(change, other -> other.queryForList("SELECT 1 FROM g_user FOR UPDATE NOWAIT"));
  }

  @Test
  void savingAndDeletingARosterDoNotNeedAQueryPerMembership() {
    var fields = groupFields("digit-25", digit);
    for (var cid : List.of("carl", "diana", "erik", "frida", "gustav", "helen")) {
      var person = given.member(cid);
      fields.addMembers(holds(person, chairman)).addMembers(holds(person, cashier));
    }

    var version = shown().getAdmin().getVersion();
    withinQueries(10, () -> groups.updateGroup(update(digit25, version, fields)));
    assertThat(count("g_membership")).isEqualTo(fields.getMembersCount());

    withinQueries(7, () -> delete(digit25.toString()));
    assertThat(count("g_membership")).isZero();
  }

  @Test
  void onlyOneOfTwoSavesAtTheSameTimeIsAccepted() {
    var other = signIn(alice).rpc(GroupsServiceRpc.class);
    var calls =
        hold("SELECT 1 FROM g_group WHERE group_id=? FOR UPDATE", digit25)
            .inOrder(
                () -> groups.updateGroup(update(digit25, 1, groupFields("first", digit))),
                () -> other.updateGroup(update(digit25, 1, groupFields("second", digit))));

    assertThat(calls).extracting(Background::outcome).containsExactlyInAnyOrder("done", "aborted");
    assertThat(shown().getGroup().getVersion()).isEqualTo(3);
    assertThat(shown().getGroup().getMembersList()).isEmpty();
  }

  @Test
  void savingVersionZeroCannotRestoreAGroupDeletedByAnotherAdmin() {
    db.update("UPDATE g_group SET version=0 WHERE group_id=?", digit25);
    var loaded = shown().getAdmin();
    assertThat(loaded.getVersion()).isZero();
    var fields = groupFields("digit-26", digit, holds(alice, chairman), holds(bruno, cashier));
    var other = signIn(given.admin("carl")).rpc(GroupsServiceRpc.class);
    other.deleteGroup(DeleteGroupRequest.newBuilder().setId(digit25.toString()).build());

    var refused = refused(() -> groups.updateGroup(update(digit25, loaded.getVersion(), fields)));

    assertThat(refused.code()).isEqualTo("not_found");
    assertThat(refused.text()).isEqualTo(DELETED);
    assertThat(count("g_group")).isZero();
    assertThat(count("g_membership")).isZero();
  }

  @ParameterizedTest
  @NullSource
  @ValueSource(ints = {0, 1})
  void aGroupDeletedDuringTheSaveDoesNotComeBack(Integer storedVersion) {
    db.update("UPDATE g_group SET version=? WHERE group_id=?", storedVersion, digit25);
    int version = shown().getAdmin().getVersion();

    var refused =
        refused(() ->
            hold("SELECT 1 FROM g_group WHERE group_id=? FOR UPDATE", digit25)
                .during(
                    () ->
                        groups.updateGroup(
                            update(digit25, version, groupFields("digit-26", digit))),
                    other -> other.update("DELETE FROM g_group WHERE group_id=?", digit25)));

    assertThat(refused.code()).isEqualTo("aborted");
    assertThat(refused.text()).isEqualTo(DELETED);
    assertThat(count("g_group")).isZero();
    assertThat(count("g_membership")).isZero();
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
            SetGroupImageRequest.newBuilder()
                .setGroupId(digit25.toString())
                .setKind(GroupImageKind.GROUP_IMAGE_KIND_AVATAR)
                .setImage(ByteString.copyFrom(Picture.png(0).bytes()))
                .build());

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
    assertThat(count("g_user")).isEqualTo(2);
  }

  @Test
  void deletingAGroupWaitsForAccountDeletionBeforeRemovingBothPosts() {
    given.membership(bruno, digit25, chairman);

    hold(bruno)
        .during(
            () -> delete(digit25.toString()),
            other -> other.update("DELETE FROM g_user WHERE user_id=?", bruno.uuid()));

    assertThat(count("g_group")).isZero();
    assertThat(count("g_membership")).isZero();
  }

  @Test
  void waitingForOneMemberDoesNotBlockEditsToGroupsTheyDoNotBelongTo() {
    var digit24 = given.group("digit-24", digit);
    given.membership(alice, digit24, chairman);
    var editor = signIn(alice).rpc(GroupsServiceRpc.class);
    var edit = update(digit24, 1, groupFields("digit-24", digit, holds(alice, cashier)));

    try (var account = hold(bruno)) {
      var deleting = account.next(() -> delete(digit25.toString()));
      inBackground(() -> editor.updateGroup(edit)).answer();
      account.commit();
      deleting.answer();
    }

    assertThat(roster(editor.getGroup(group(digit24)).getGroup().getMembersList()))
        .containsExactly("alice: Cashier");
    assertThat(count("g_group")).isOne();
  }

  @Test
  void groupDeletionUsesTheRosterCommittedByTheLastEdit() {
    var carl = given.member("carl");
    try (var editing = hold("SELECT 1 FROM g_group WHERE group_id=? FOR NO KEY UPDATE", digit25)) {
      var deletingGroup = editing.next(() -> delete(digit25.toString()));
      given.membership(carl, digit25, chairman);
      given.membership(carl, digit25, cashier);
      try (var deletingAccount = hold(carl)) {
        editing.commit();
        deletingAccount.awaitWaiter(deletingGroup);
        deletingAccount.db().update("DELETE FROM g_user WHERE user_id=?", carl.uuid());
        deletingAccount.commit();
      }
      deletingGroup.answer();
    }

    assertThat(count("g_group")).isZero();
    assertThat(count("g_membership")).isZero();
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
    assertMissingMemberOrPost(refused);
    assertUnchanged();
  }

  private static void assertMissingMemberOrPost(Refused refused) {
    assertThat(refused.code()).isEqualTo("failed_precondition");
    assertThat(refused.text())
        .isEqualTo("A member or post no longer exists. Reload the page and try again.");
  }

  private static void assertNotFound(Refused refused) {
    assertThat(refused.code()).isEqualTo("not_found");
    assertThat(refused.text()).isEqualTo("Group not found");
  }
}
