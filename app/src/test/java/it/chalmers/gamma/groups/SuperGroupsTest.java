package it.chalmers.gamma.groups;

import static it.chalmers.gamma.groups.Requests.STALE;
import static it.chalmers.gamma.groups.Requests.create;
import static it.chalmers.gamma.groups.Requests.superGroup;
import static it.chalmers.gamma.groups.Requests.superGroupFields;
import static it.chalmers.gamma.groups.Requests.update;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.entry;

import it.chalmers.gamma.rpc.v1.DeleteSuperGroupRequest;
import it.chalmers.gamma.rpc.v1.GetSuperGroupRequest;
import it.chalmers.gamma.rpc.v1.GetSuperGroupResponse;
import it.chalmers.gamma.rpc.v1.SuperGroup;
import it.chalmers.gamma.rpc.v1.SuperGroupAdminDetails;
import it.chalmers.gamma.rpc.v1.SuperGroupFields;
import it.chalmers.gamma.rpc.v1.SuperGroupsServiceRpc;
import it.chalmers.gamma.rpc.v1.UpdateSuperGroupRequest;
import it.chalmers.gamma.testing.Background;
import it.chalmers.gamma.testing.GammaTest;
import it.chalmers.gamma.testing.Person;
import it.chalmers.gamma.testing.Refused;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

class SuperGroupsTest extends GammaTest {

  private static final String DELETED =
      "This super group no longer exists. Your changes were not saved.";

  private Person alice;
  private UUID digit;
  private SuperGroupsServiceRpc superGroups;

  @BeforeEach
  void digit() {
    this.alice = this.given.admin("alice");
    this.digit = this.given.committee("digit");
    this.given.superGroupType("board");
    this.superGroups = signIn(this.alice).rpc(SuperGroupsServiceRpc.class);
  }

  @Test
  void aNewSuperGroupHasWhatTheFormSaid() {
    var created =
        superGroups.createSuperGroup(
            create(
                superGroupFields(" styrit ", " board ")
                    .setPrettyName(" styrIT ")
                    .setSvDescription(" Styrelsen ")
                    .setEnDescription(" The board ")));

    assertThat(superGroups.getSuperGroup(byId(created.getId())))
        .isEqualTo(
            GetSuperGroupResponse.newBuilder()
                .setSuperGroup(
                    SuperGroup.newBuilder()
                        .setId(created.getId())
                        .setPrettyName("styrIT")
                        .setType("board")
                        .setEnDescription("The board"))
                .setAdmin(
                    SuperGroupAdminDetails.newBuilder()
                        .setVersion(1)
                        .setName("styrit")
                        .setSvDescription("Styrelsen")
                        .addTypes("board")
                        .addTypes("committee"))
                .build());
  }

  @Test
  void onlyAdminsSeeWhatTheEditFormNeeds() {
    var member = signIn(given.member("bruno")).rpc(SuperGroupsServiceRpc.class);

    var shown = member.getSuperGroup(superGroup(digit));

    assertThat(shown)
        .isEqualTo(
            GetSuperGroupResponse.newBuilder()
                .setSuperGroup(
                    SuperGroup.newBuilder()
                        .setId(digit.toString())
                        .setPrettyName("digit")
                        .setType("committee")
                        .setEnDescription("Description of digit"))
                .build());
  }

  @Test
  void everyInvalidFieldIsReportedAtOnce() {
    var fields =
        SuperGroupFields.newBuilder()
            .setName("Digit")
            .setPrettyName("d")
            .setSvDescription("<b>")
            .setEnDescription("x".repeat(2049))
            .setType("committee!");

    var refused = refused(() -> superGroups.createSuperGroup(create(fields)));

    assertThat(refused.code()).isEqualTo("invalid_argument");
    assertThat(refused.fields())
        .containsExactly(
            entry("name", "Must be lowercase letters a - z, '-' and be of length between 3 - 30"),
            entry("prettyName", "Must be between 2 and 50"),
            entry("svDescription", "Cannot have illegal html characters"),
            entry("enDescription", "Must be between 1 and 2048"),
            entry("type", "must be made using a-z, with length between 3-30"));
    assertOnlyDigitExists();
  }

  @Test
  void theNameOfAnotherSuperGroupIsRefusedAndLeavesNothingBehind() {
    var refused =
        refused(() -> superGroups.createSuperGroup(create(superGroupFields("digit", "board"))));

    assertThat(refused.code()).isEqualTo("invalid_argument");
    assertThat(refused.fields())
        .containsExactly(entry("name", "Super group with name already exists"));
    assertOnlyDigitExists();
  }

  @Test
  void aTypeThatDoesNotExistIsRefusedAndLeavesNothingBehind() {
    var refused =
        refused(() -> superGroups.createSuperGroup(create(superGroupFields("styrit", "society"))));

    assertThat(refused.code()).isEqualTo("invalid_argument");
    assertThat(refused.fields()).containsExactly(entry("type", "Choose a type"));
    assertOnlyDigitExists();
  }

  @Test
  void anEditChangesEveryFieldAndRaisesTheVersionByOne() {
    superGroups.updateSuperGroup(
        update(
            digit,
            1,
            superGroupFields("styrit", "board")
                .setPrettyName("styrIT")
                .setSvDescription("Styrelsen")
                .setEnDescription("")));

    var shown = shown();
    assertThat(shown.getSuperGroup().getPrettyName()).isEqualTo("styrIT");
    assertThat(shown.getSuperGroup().getType()).isEqualTo("board");
    assertThat(shown.getSuperGroup().getEnDescription()).isEmpty();
    assertThat(shown.getAdmin().getName()).isEqualTo("styrit");
    assertThat(shown.getAdmin().getSvDescription()).isEqualTo("Styrelsen");
    assertThat(shown.getAdmin().getVersion()).isEqualTo(2);
    assertThat(count("g_text")).isOne();
  }

  @Test
  void anEditOfAnOlderVersionIsRefused() {
    superGroups.updateSuperGroup(update(digit, 1, superGroupFields("digit", "board")));

    var refused =
        refused(() ->
            superGroups.updateSuperGroup(update(digit, 1, superGroupFields("mine", "committee"))));

    assertThat(refused.code()).isEqualTo("aborted");
    assertThat(refused.text()).isEqualTo(STALE);
    assertThat(shown().getAdmin().getName()).isEqualTo("digit");
    assertThat(shown().getSuperGroup().getType()).isEqualTo("board");
  }

  @Test
  void anEditToATakenNameOrAMissingTypeChangesNothing() {
    given.board("styrit");

    var taken =
        refused(() ->
            superGroups.updateSuperGroup(update(digit, 1, superGroupFields("styrit", "board"))));
    var untyped =
        refused(() ->
            superGroups.updateSuperGroup(update(digit, 1, superGroupFields("digit", "society"))));

    assertThat(taken.fields())
        .containsExactly(entry("name", "Super group with name already exists"));
    assertThat(untyped.fields()).containsExactly(entry("type", "Choose a type"));
    assertUnchanged();
  }

  @Test
  void onlyOneOfTwoSavesAtTheSameTimeIsAccepted() {
    var other = signIn(alice).rpc(SuperGroupsServiceRpc.class);
    var calls =
        hold("SELECT 1 FROM g_super_group WHERE super_group_id=? FOR UPDATE", digit)
            .inOrder(
                () ->
                    superGroups.updateSuperGroup(
                        update(digit, 1, superGroupFields("first", "board"))),
                () ->
                    other.updateSuperGroup(update(digit, 1, superGroupFields("second", "board"))));

    assertThat(calls).extracting(Background::outcome).containsExactlyInAnyOrder("done", "aborted");
    assertThat(shown().getAdmin().getVersion()).isEqualTo(2);
  }

  @Test
  void savingVersionZeroCannotRestoreASuperGroupDeletedByAnotherAdmin() {
    db.update("UPDATE g_super_group SET version=0 WHERE super_group_id=?", digit);
    var loaded = shown().getAdmin();
    assertThat(loaded.getVersion()).isZero();
    var fields = superGroupFields("digit", "board").setEnDescription("A new description");
    var other = signIn(given.admin("bruno")).rpc(SuperGroupsServiceRpc.class);
    other.deleteSuperGroup(DeleteSuperGroupRequest.newBuilder().setId(digit.toString()).build());

    var refused =
        refused(() -> superGroups.updateSuperGroup(update(digit, loaded.getVersion(), fields)));

    assertThat(refused.code()).isEqualTo("not_found");
    assertThat(refused.text()).isEqualTo(DELETED);
    assertThat(count("g_super_group")).isZero();
    assertThat(count("g_text")).isZero();
  }

  @ParameterizedTest
  @NullSource
  @ValueSource(ints = {0, 1})
  void aSuperGroupDeletedDuringTheSaveDoesNotComeBack(Integer storedVersion) {
    db.update("UPDATE g_super_group SET version=? WHERE super_group_id=?", storedVersion, digit);
    int version = shown().getAdmin().getVersion();

    var refused =
        refused(() ->
            hold("SELECT 1 FROM g_super_group WHERE super_group_id=? FOR UPDATE", digit)
                .during(
                    () ->
                        superGroups.updateSuperGroup(
                            update(digit, version, superGroupFields("digit", "board"))),
                    other ->
                        other.update("DELETE FROM g_super_group WHERE super_group_id=?", digit)));

    assertThat(refused.code()).isEqualTo("aborted");
    assertThat(refused.text()).isEqualTo(DELETED);
    assertThat(count("g_super_group")).isZero();
    assertThat(count("g_text")).isZero();
  }

  @Test
  void anOldSuperGroupWithoutAVersionIsSavedOnceFromTheSameForm() {
    db.update("UPDATE g_super_group SET version=NULL");
    assertThat(shown().getAdmin().getVersion()).isZero();

    superGroups.updateSuperGroup(update(digit, 0, superGroupFields("digit", "board")));
    var second =
        refused(() ->
            superGroups.updateSuperGroup(update(digit, 0, superGroupFields("digit", "committee"))));

    assertThat(second.code()).isEqualTo("aborted");
    assertThat(shown().getSuperGroup().getType()).isEqualTo("board");
    assertThat(shown().getAdmin().getVersion()).isEqualTo(1);
  }

  @Test
  void aSuperGroupThatDoesNotExistIsNotFound() {
    var id = UUID.randomUUID();
    var fields = superGroupFields("styrit", "board");
    assertNotFound(refused(() -> superGroups.getSuperGroup(superGroup(id))));
    assertNotFound(refused(() -> superGroups.getSuperGroup(byId("digit"))));
    assertNotFound(
        refused(() ->
            superGroups.updateSuperGroup(
                UpdateSuperGroupRequest.newBuilder()
                    .setId("digit")
                    .setSuperGroup(fields)
                    .build())));

    var missing = refused(() -> superGroups.updateSuperGroup(update(id, 0, fields)));
    assertThat(missing.code()).isEqualTo("not_found");
    assertThat(missing.text()).isEqualTo(DELETED);
    assertOnlyDigitExists();
  }

  private static GetSuperGroupRequest byId(String id) {
    return GetSuperGroupRequest.newBuilder().setId(id).build();
  }

  private GetSuperGroupResponse shown() {
    return superGroups.getSuperGroup(superGroup(digit));
  }

  private void assertUnchanged() {
    var shown = shown();
    assertThat(shown.getAdmin().getName()).isEqualTo("digit");
    assertThat(shown.getAdmin().getVersion()).isEqualTo(1);
    assertThat(shown.getAdmin().getSvDescription()).isEqualTo("Beskrivning av digit");
    assertThat(shown.getSuperGroup().getType()).isEqualTo("committee");
  }

  private void assertOnlyDigitExists() {
    assertUnchanged();
    assertThat(count("g_super_group")).isOne();
    assertThat(count("g_text")).isOne();
  }

  private static void assertNotFound(Refused refused) {
    assertThat(refused.code()).isEqualTo("not_found");
    assertThat(refused.text()).isEqualTo("Super group not found");
  }
}
