package it.chalmers.gamma.groups;

import static it.chalmers.gamma.groups.Requests.STALE;
import static it.chalmers.gamma.groups.Requests.create;
import static it.chalmers.gamma.groups.Requests.roster;
import static it.chalmers.gamma.groups.Requests.superGroup;
import static it.chalmers.gamma.groups.Requests.superGroupFields;
import static it.chalmers.gamma.groups.Requests.update;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.entry;
import static org.assertj.core.api.Assertions.tuple;

import it.chalmers.gamma.rpc.v1.DeleteSuperGroupRequest;
import it.chalmers.gamma.rpc.v1.GetSuperGroupResponse;
import it.chalmers.gamma.rpc.v1.SuperGroupFields;
import it.chalmers.gamma.rpc.v1.SuperGroupRef;
import it.chalmers.gamma.rpc.v1.SuperGroupsServiceRpc;
import it.chalmers.gamma.rpc.v1.YearbookGroup;
import it.chalmers.gamma.testing.GammaTest;
import it.chalmers.gamma.testing.Person;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** An alumni group can say which current group its members were in. */
class AlumniLinksTest extends GammaTest {

  private Person alice;
  private UUID digit;
  private UUID didit;
  private SuperGroupsServiceRpc superGroups;

  @BeforeEach
  void digitAndItsAlumni() {
    this.alice = this.given.admin("alice");
    this.digit = this.given.superGroup("digit", "committee");
    this.didit = this.given.superGroup("didit", "alumni");
    this.superGroups = signIn(this.alice).rpc(SuperGroupsServiceRpc.class);
  }

  @Test
  void aNewAlumniGroupIsLinkedToItsCurrentGroup() {
    var styrit = given.superGroup("styrit", "board");

    var created =
        superGroups.createSuperGroup(
            create(superGroupFields("dstyrit", "alumni").setAlumniOf(" " + styrit + " ")));

    var alumni = shown(UUID.fromString(created.getId()));
    assertThat(alumni.getAlumniOf())
        .isEqualTo(
            SuperGroupRef.newBuilder()
                .setId(styrit.toString())
                .setPrettyName("styrit")
                .setType("board")
                .build());
    assertThat(shown(styrit).getAlumniList())
        .singleElement()
        .satisfies(link -> assertThat(link.getSuperGroup().getId()).isEqualTo(created.getId()));
    assertThat(version(styrit)).as("its yearbook changed").isEqualTo(2);
  }

  @Test
  void aNewAlumniGroupWithABadLinkIsNotCreated() {
    var other = given.superGroup("dstyrit", "alumni");
    int texts = db.queryForObject("SELECT count(*) FROM g_text", Integer.class);

    for (String target : List.of(UUID.randomUUID().toString(), other.toString(), "digit")) {
      assertInvalidLink(superGroupFields("new", "alumni").setAlumniOf(target));
    }
    assertInvalidLink(superGroupFields("new", "committee").setAlumniOf(digit.toString()));

    assertThat(db.queryForObject("SELECT count(*) FROM g_super_group", Integer.class)).isEqualTo(3);
    assertThat(db.queryForObject("SELECT count(*) FROM g_text", Integer.class)).isEqualTo(texts);
  }

  @Test
  void anAlumniGroupCannotBeLinkedToItself() {
    var refused =
        refused(() ->
            superGroups.updateSuperGroup(
                update(
                    didit, 1, superGroupFields("didit", "alumni").setAlumniOf(didit.toString()))));

    assertThat(refused.fields()).containsOnlyKeys("alumniOf");
    assertThat(shown(didit).hasAlumniOf()).isFalse();
    assertThat(version(didit)).isEqualTo(1);
  }

  @Test
  void movingALinkRaisesTheVersionOfEveryoneInvolved() {
    var styrit = given.superGroup("styrit", "board");
    link();

    superGroups.updateSuperGroup(
        update(didit, 2, superGroupFields("didit", "alumni").setAlumniOf(styrit.toString())));

    assertThat(shown(didit).getAlumniOf().getId()).isEqualTo(styrit.toString());
    assertThat(shown(digit).getAlumniList()).isEmpty();
    assertThat(version(didit)).isEqualTo(3);
    assertThat(version(digit)).isEqualTo(3);
    assertThat(version(styrit)).isEqualTo(2);
  }

  @Test
  void anEditThatDoesNotMentionTheLinkKeepsIt() {
    link();

    superGroups.updateSuperGroup(update(didit, 2, superGroupFields("former", "alumni")));

    assertThat(shown(didit).getAlumniOf().getId()).isEqualTo(digit.toString());
    assertThat(version(digit)).as("its yearbook did not change").isEqualTo(2);
  }

  @Test
  void aBlankLinkRemovesIt() {
    link();

    superGroups.updateSuperGroup(
        update(didit, 2, superGroupFields("didit", "alumni").setAlumniOf(" ")));

    assertThat(shown(didit).hasAlumniOf()).isFalse();
    assertThat(shown(digit).getAlumniList()).isEmpty();
    assertThat(version(didit)).isEqualTo(3);
    assertThat(version(digit)).isEqualTo(3);
  }

  @Test
  void aGroupThatIsNoLongerAlumniLosesItsLink() {
    link();

    superGroups.updateSuperGroup(update(didit, 2, superGroupFields("didit", "committee")));

    assertThat(shown(didit).hasAlumniOf()).isFalse();
    assertThat(shown(digit).getAlumniList()).isEmpty();
  }

  @Test
  void deletingTheCurrentGroupEndsTheLinkAndMakesAnOpenFormOld() {
    link();

    superGroups.deleteSuperGroup(
        DeleteSuperGroupRequest.newBuilder().setId(digit.toString()).build());

    assertLinkEnded();
  }

  @Test
  void theLinkEndsWhenTheCurrentGroupBecomesAlumniItself() {
    link();

    superGroups.updateSuperGroup(update(digit, 2, superGroupFields("digit", "alumni")));

    assertLinkEnded();
    assertThat(shown(digit).getSuperGroup().getType()).isEqualTo("alumni");
  }

  @Test
  void deletingAnAlumniGroupRaisesTheVersionOfTheCurrentGroup() {
    link();

    superGroups.deleteSuperGroup(
        DeleteSuperGroupRequest.newBuilder().setId(didit.toString()).build());

    assertThat(shown(digit).getAlumniList()).isEmpty();
    assertThat(version(digit)).isEqualTo(3);
  }

  @Test
  void theYearbookOfTheCurrentGroupIncludesTheAlumniButNotTheOtherWay() {
    link();
    term("digit26", digit, 2026);
    term("digit24", digit, 2024);
    term("digit25", didit, 2025);

    var current = shown(digit);
    var alumni = shown(didit);

    assertThat(current.getGroupsList())
        .extracting(YearbookGroup::getPrettyName, YearbookGroup::getPosition)
        .containsExactly(tuple("digit26 26", 0), tuple("digit24 24", 2));
    assertThat(current.getAlumni(0).getSuperGroup().getId()).isEqualTo(didit.toString());
    assertThat(current.getAlumni(0).getGroupsList())
        .extracting(YearbookGroup::getPrettyName, YearbookGroup::getPosition)
        .containsExactly(tuple("digit25 25", 1));
    assertThat(alumni.getGroupsList())
        .extracting(YearbookGroup::getPrettyName)
        .containsExactly("digit25 25");
    assertThat(alumni.getAlumniList()).isEmpty();
  }

  @Test
  void onlyAdminsSeeLockedPeopleAmongTheAlumni() {
    link();
    var digit25 = term("digit25", didit, 2025);
    var chairman = given.post("Chairman");
    var bruno = given.member("bruno");
    given.membership(bruno, digit25, chairman);
    given.membership(given.lockedMember("locke"), digit25, chairman);

    var toBruno = signIn(bruno).rpc(SuperGroupsServiceRpc.class).getSuperGroup(superGroup(digit));

    assertThat(roster(toBruno.getAlumni(0).getGroups(0).getMembersList()))
        .containsExactly("bruno: Chairman");
    assertThat(roster(shown(digit).getAlumni(0).getGroups(0).getMembersList()))
        .containsExactlyInAnyOrder("bruno: Chairman", "locke: Chairman");
  }

  @Test
  void alumniDoNotGetTheRightsOfTheCurrentGroup() {
    link();
    var bruno = given.member("bruno");
    var carl = given.member("carl");
    var chairman = given.post("Chairman");
    given.membership(bruno, term("digit25", didit, 2025), chairman);
    given.membership(carl, term("digit26", digit, 2026), chairman);
    var client = given.officialClient("calendar");
    given.approval(bruno, client);
    given.approval(carl, client);
    authority(client.uuid(), "current", digit);
    authority(client.uuid(), "former", didit);
    var calendar = with(given.keyOf(client));

    assertThat(calendar.getJson("/api/client/v1/authorities/for/" + bruno.id()).body())
        .isEqualTo("[\"former\"]");
    assertThat(calendar.getJson("/api/client/v1/authorities/for/" + carl.id()).body())
        .isEqualTo("[\"current\"]");
  }

  /** Links them from the form, which makes both version 2. */
  private void link() {
    superGroups.updateSuperGroup(
        update(didit, 1, superGroupFields("didit", "alumni").setAlumniOf(digit.toString())));
  }

  private UUID term(String name, UUID superGroup, int year) {
    return given.group(name, superGroup, year, null);
  }

  private void authority(UUID client, String name, UUID superGroup) {
    db.update(
        "INSERT INTO g_client_authority(client_uid,authority_name,created_at) VALUES(?,?,now())",
        client,
        name);
    db.update(
        "INSERT INTO g_client_authority_super_group(client_uid,authority_name,super_group_id,created_at) VALUES(?,?,?,now())",
        client,
        name,
        superGroup);
  }

  private GetSuperGroupResponse shown(UUID id) {
    return superGroups.getSuperGroup(superGroup(id));
  }

  private int version(UUID id) {
    return shown(id).getAdmin().getVersion();
  }

  private void assertInvalidLink(SuperGroupFields.Builder fields) {
    var refused = refused(() -> superGroups.createSuperGroup(create(fields)));

    assertThat(refused.code()).isEqualTo("invalid_argument");
    assertThat(refused.fields())
        .containsExactly(
            entry("alumniOf", "Choose an existing group outside Alumni or remove the link."));
  }

  private void assertLinkEnded() {
    assertThat(shown(didit).hasAlumniOf()).isFalse();
    assertThat(version(didit)).isEqualTo(3);
    var openForm =
        refused(() ->
            superGroups.updateSuperGroup(update(didit, 2, superGroupFields("didit", "alumni"))));
    assertThat(openForm.code()).isEqualTo("aborted");
    assertThat(openForm.text()).isEqualTo(STALE);
  }
}
