package it.chalmers.gamma.groups;

import static it.chalmers.gamma.groups.Requests.create;
import static it.chalmers.gamma.groups.Requests.group;
import static it.chalmers.gamma.groups.Requests.groupFields;
import static it.chalmers.gamma.groups.Requests.holds;
import static it.chalmers.gamma.groups.Requests.roster;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.entry;
import static org.assertj.core.api.Assertions.tuple;

import it.chalmers.gamma.rpc.v1.GetGroupFormOptionsRequest;
import it.chalmers.gamma.rpc.v1.GetGroupRequest;
import it.chalmers.gamma.rpc.v1.GroupFields;
import it.chalmers.gamma.rpc.v1.GroupsServiceRpc;
import it.chalmers.gamma.rpc.v1.MemberFields;
import it.chalmers.gamma.rpc.v1.PostRef;
import it.chalmers.gamma.rpc.v1.SuperGroupRef;
import it.chalmers.gamma.rpc.v1.YearKind;
import it.chalmers.gamma.testing.GammaTest;
import it.chalmers.gamma.testing.Person;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class CreatingGroupsTest extends GammaTest {

  private static final String GONE =
      "A member or post no longer exists. Reload the page and try again.";

  private Person alice;
  private Person bruno;
  private UUID digit;
  private UUID chairman;
  private UUID cashier;
  private GroupsServiceRpc groups;

  @BeforeEach
  void digitWithTwoPosts() {
    this.alice = this.given.admin("alice");
    this.bruno = this.given.member("bruno");
    this.digit = this.given.superGroup("digit", "committee");
    this.chairman = this.given.post("Chairman");
    this.cashier = this.given.post("Cashier");
    this.groups = signIn(this.alice).rpc(GroupsServiceRpc.class);
  }

  @Test
  void aNewGroupHasWhatTheFormSaid() {
    var fields =
        groupFields(
                "  digit-25 ",
                digit,
                holds(bruno, cashier, "  Money man "),
                holds(alice, chairman, "   "))
            .setPrettyName("  digIT ")
            .setYearKind(YearKind.YEAR_KIND_ONE)
            .setYearStart(2025);

    var created = groups.getGroup(GetGroupRequest.newBuilder().setId(createdId(fields)).build());

    var group = created.getGroup();
    assertThat(group.getPrettyName()).isEqualTo("digIT 25");
    assertThat(group.getYearsOrName()).isEqualTo("25");
    assertThat(group.getSuperGroup().getId()).isEqualTo(digit.toString());
    assertThat(group.getVersion()).isEqualTo(2);
    assertThat(group.getHasAvatar()).isFalse();
    assertThat(group.getHasBanner()).isFalse();
    assertThat(roster(group.getMembersList()))
        .containsExactly("alice: Chairman", "bruno: Cashier (Money man)");
    var admin = created.getAdmin();
    assertThat(admin.getVersion()).isEqualTo(2);
    assertThat(admin.getName()).isEqualTo("digit-25");
    assertThat(admin.getBaseName()).isEqualTo("digIT");
    assertThat(admin.getYearKind()).isEqualTo(YearKind.YEAR_KIND_ONE);
    assertThat(admin.getYearStart()).isEqualTo(2025);
  }

  @Test
  void aTermOfTwoYearsEndsTheYearAfterItStarts() {
    var fields =
        groupFields("digit-2526", digit)
            .setPrettyName("digIT")
            .setYearKind(YearKind.YEAR_KIND_TWO)
            .setYearStart(2025);

    var created = groups.getGroup(GetGroupRequest.newBuilder().setId(createdId(fields)).build());

    assertThat(created.getGroup().getPrettyName()).isEqualTo("digIT 25/26");
    assertThat(created.getAdmin().getYearKind()).isEqualTo(YearKind.YEAR_KIND_TWO);
    assertThat(db.queryForMap("SELECT year_start,year_end FROM g_group"))
        .containsEntry("year_start", 2025)
        .containsEntry("year_end", 2026);
  }

  @Test
  void theFirstYearIsFrom1990To2199() {
    for (int year : List.of(1990, 2199)) {
      createdId(startingIn(year));
    }
    for (int year : List.of(1989, 2200)) {
      var refused = refused(() -> groups.createGroup(create(startingIn(year))));

      assertThat(refused.fields())
          .containsExactly(entry("yearStart", "Enter a year between 1990 and 2199"));
    }

    assertThat(db.queryForList("SELECT year_end FROM g_group ORDER BY year_end", Integer.class))
        .containsExactly(1991, 2200);
  }

  @Test
  void theYearOfAGroupWithoutYearsIsIgnored() {
    var fields = groupFields("digit-old", digit).setPrettyName("Old digIT").setYearStart(3);

    var created = groups.getGroup(GetGroupRequest.newBuilder().setId(createdId(fields)).build());

    assertThat(created.getGroup().getPrettyName()).isEqualTo("Old digIT");
    assertThat(created.getGroup().getYearsOrName()).isEqualTo("Old digIT");
    assertThat(created.getAdmin().getYearKind()).isEqualTo(YearKind.YEAR_KIND_NONE);
    assertThat(created.getAdmin().hasYearStart()).isFalse();
  }

  @Test
  void onePersonMayHaveSeveralPostsAndOnePostSeveralPeople() {
    var fields =
        groupFields(
            "digit-25",
            digit,
            holds(bruno, cashier),
            holds(bruno, chairman),
            holds(alice, chairman));

    var id = UUID.fromString(createdId(fields));

    assertThat(roster(groups.getGroup(group(id)).getGroup().getMembersList()))
        .containsExactlyInAnyOrder("bruno: Chairman", "alice: Chairman", "bruno: Cashier");
  }

  @Test
  void everyInvalidFieldIsReportedAtOnce() {
    var fields =
        GroupFields.newBuilder()
            .setName("Digit 25")
            .setPrettyName("<b>digIT</b>")
            .setYearKind(YearKind.YEAR_KIND_ONE)
            .setYearStart(2200)
            .setSuperGroupId("digit")
            .addMembers(MemberFields.newBuilder().setPostId(chairman.toString()))
            .addMembers(MemberFields.newBuilder().setUserId(alice.id()))
            .addMembers(holds(bruno, cashier, "x".repeat(51)));

    var refused = refused(() -> groups.createGroup(create(fields)));

    assertThat(refused.code()).isEqualTo("invalid_argument");
    assertThat(refused.fields())
        .containsExactly(
            entry("name", "Must be lowercase letters a - z, '-' and be of length between 3 - 30"),
            entry("prettyName", "Cannot have illegal html characters"),
            entry("yearStart", "Enter a year between 1990 and 2199"),
            entry("superGroupId", "Choose a super group"),
            entry("members[0]", "Choose a user"),
            entry("members[1]", "Choose a post"),
            entry("members[2].unofficialPostName", "Must be between 1 and 50"));
    assertNoGroups();
  }

  @Test
  void aPostCannotBeGivenTwiceToTheSamePersonEvenWithAnotherOwnName() {
    var fields =
        groupFields(
            "digit-25", digit, holds(bruno, cashier, "Money man"), holds(bruno, cashier, "Banker"));

    var refused = refused(() -> groups.createGroup(create(fields)));

    assertThat(refused.fields()).containsExactly(entry("members[1]", "Duplicate user/post entry"));
    assertNoGroups();
  }

  @Test
  void theNameOfAnotherGroupIsRefused() {
    var existing = given.group("digit-25", digit);

    var refused = refused(() -> groups.createGroup(create(groupFields("digit-25", digit))));

    assertThat(refused.code()).isEqualTo("invalid_argument");
    assertThat(refused.fields()).containsExactly(entry("name", "Group with name already exists"));
    assertThat(db.queryForList("SELECT group_id FROM g_group", UUID.class))
        .containsExactly(existing);
  }

  @Test
  void aNameTakenAfterItWasCheckedIsRefusedToo() {
    var request = create(groupFields("digit-25", digit, holds(bruno, cashier)));

    var refused =
        refused(() ->
            hold(
                    """
                    INSERT INTO g_group(group_id,e_name,pretty_name,super_group_id,version,created_at,updated_at)
                    VALUES(gen_random_uuid(),'digit-25','The first',?,1,now(),now())
                    """,
                    digit)
                .during(() -> groups.createGroup(request)));

    assertThat(refused.code()).isEqualTo("invalid_argument");
    assertThat(refused.fields()).containsExactly(entry("name", "Group with name already exists"));
    assertThat(db.queryForList("SELECT pretty_name FROM g_group", String.class))
        .containsExactly("The first");
    assertThat(count("g_membership")).isZero();
  }

  @Test
  void nothingIsLeftOfAGroupWithAPostThatIsGone() {
    var fields =
        groupFields("digit-25", digit, holds(alice, chairman), holds(bruno, UUID.randomUUID()));

    var refused = refused(() -> groups.createGroup(create(fields)));

    assertThat(refused.code()).isEqualTo("failed_precondition");
    assertThat(refused.text()).isEqualTo(GONE);
    assertNoGroups();
  }

  @Test
  void nothingIsLeftOfAGroupWithAPersonWhoIsGone() {
    var nobody = new Person(UUID.randomUUID(), "nobody", "nobody@example.org");
    var fields = groupFields("digit-25", digit, holds(alice, chairman), holds(nobody, cashier));

    var refused = refused(() -> groups.createGroup(create(fields)));

    assertThat(refused.code()).isEqualTo("failed_precondition");
    assertThat(refused.text()).isEqualTo(GONE);
    assertNoGroups();
  }

  @Test
  void aSuperGroupThatIsGoneMustBeChosenAgain() {
    var fields = groupFields("digit-25", UUID.randomUUID(), holds(alice, chairman));

    var refused = refused(() -> groups.createGroup(create(fields)));

    assertThat(refused.code()).isEqualTo("invalid_argument");
    assertThat(refused.fields()).containsExactly(entry("superGroupId", "Choose a super group"));
    assertNoGroups();
  }

  @Test
  void theFormOffersSuperGroupsAndPostsInTheOrderOfTheAlphabet() {
    given.superGroup("armIT", "society");
    given.superGroup("StyrIT", "board");
    var auditor = given.post("auditor");

    var options = groups.getGroupFormOptions(GetGroupFormOptionsRequest.getDefaultInstance());

    assertThat(options.getSuperGroupsList())
        .extracting(SuperGroupRef::getPrettyName, SuperGroupRef::getType)
        .containsExactly(
            tuple("armIT", "society"), tuple("digit", "committee"), tuple("StyrIT", "board"));
    assertThat(options.getPostsList())
        .containsExactly(
            PostRef.newBuilder().setId(auditor.toString()).setEnName("auditor").build(),
            PostRef.newBuilder().setId(cashier.toString()).setEnName("Cashier").build(),
            PostRef.newBuilder().setId(chairman.toString()).setEnName("Chairman").build());
  }

  private GroupFields.Builder startingIn(int year) {
    return groupFields("digit-" + year, digit)
        .setYearKind(YearKind.YEAR_KIND_TWO)
        .setYearStart(year);
  }

  private String createdId(GroupFields.Builder fields) {
    return groups.createGroup(create(fields)).getId();
  }

  private void assertNoGroups() {
    assertThat(count("g_group")).isZero();
    assertThat(count("g_membership")).isZero();
  }
}
