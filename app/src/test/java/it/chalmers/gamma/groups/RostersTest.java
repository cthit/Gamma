package it.chalmers.gamma.groups;

import static it.chalmers.gamma.groups.Requests.group;
import static it.chalmers.gamma.groups.Requests.groupFields;
import static it.chalmers.gamma.groups.Requests.holds;
import static it.chalmers.gamma.groups.Requests.roster;
import static it.chalmers.gamma.groups.Requests.update;
import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.rpc.v1.GetGroupResponse;
import it.chalmers.gamma.rpc.v1.GroupFields;
import it.chalmers.gamma.rpc.v1.GroupMember;
import it.chalmers.gamma.rpc.v1.GroupsServiceRpc;
import it.chalmers.gamma.rpc.v1.MemberFields;
import it.chalmers.gamma.testing.GammaTest;
import it.chalmers.gamma.testing.Person;
import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Who is in a group, and who gets to see and do what because of it. */
class RostersTest extends GammaTest {

  private Person alice;
  private Person bruno;
  private UUID digit;
  private UUID digit25;
  private UUID chairman;
  private UUID cashier;

  @BeforeEach
  void digitWithoutMembers() {
    this.alice = this.given.admin("alice");
    this.bruno = this.given.member("bruno");
    this.digit = this.given.superGroup("digit", "committee");
    this.digit25 = this.given.group("digit-25", this.digit);
    this.chairman = this.given.post("Chairman");
    this.cashier = this.given.post("Cashier");
  }

  @Test
  void aNewRosterReplacesTheOldOne() {
    given.membership(alice, digit25, chairman, "Boss");
    given.membership(bruno, digit25, cashier);

    save(1, holds(alice, chairman, "Big boss"), holds(alice, cashier));

    assertThat(roster(shownTo(alice).getGroup().getMembersList()))
        .containsExactly("alice: Chairman (Big boss)", "alice: Cashier");
  }

  @Test
  void aNewRosterLeavesTheOtherGroupsAlone() {
    var digit24 = given.group("digit-24", digit);
    given.membership(bruno, digit24, cashier, "Banker");
    given.membership(bruno, digit25, cashier);

    save(1, holds(alice, chairman));

    assertThat(count("g_membership WHERE group_id=? AND unofficial_post_name='Banker'", digit24))
        .isOne();
  }

  @Test
  void leavingTheGroupTakesAwayTheRightsItGave() {
    given.membership(bruno, digit25, cashier);
    var client = given.officialClient("calendar");
    given.approval(bruno, client);
    db.update(
        "INSERT INTO g_client_authority(client_uid,authority_name,created_at) VALUES(?,'editor',now())",
        client.uuid());
    db.update(
        "INSERT INTO g_client_authority_super_group(client_uid,authority_name,super_group_id,created_at) VALUES(?,'editor',?,now())",
        client.uuid(),
        digit);
    var calendar = with(given.keyOf(client));
    String authorities = "/api/client/v1/authorities/for/" + bruno.id();
    assertThat(calendar.getJson(authorities).body()).isEqualTo("[\"editor\"]");

    save(1, holds(alice, chairman));

    assertThat(calendar.getJson(authorities).body()).isEqualTo("[]");
    assertThat(shownTo(bruno).getCanEditImages()).isFalse();
  }

  @Test
  void membershipsThatAreNotChangedKeepTheirAge() {
    var carl = given.member("carl");
    given.membership(alice, digit25, chairman);
    given.membership(bruno, digit25, cashier);
    db.update("UPDATE g_membership SET created_at='2020-05-01'");

    save(1, holds(alice, chairman), holds(bruno, cashier, "Banker"), holds(carl, cashier));

    assertThat(
            db.queryForList(
                """
                SELECT u.cid FROM g_membership m JOIN g_user u USING(user_id)
                WHERE m.created_at='2020-05-01' ORDER BY u.cid
                """,
                String.class))
        .containsExactly("alice", "bruno");
  }

  @Test
  void aVeryLongRosterIsSavedAndEmptiedWhole() {
    var posts = IntStream.range(0, 257).mapToObj(n -> given.post("Post " + n)).toList();
    var fields = groupFields("digit-25", digit);
    for (int i = 0; i < posts.size(); i++) {
      fields.addMembers(holds(bruno, posts.get(i), i % 2 == 0 ? "Own " + i : ""));
    }
    var groups = signIn(alice).rpc(GroupsServiceRpc.class);

    groups.updateGroup(update(digit25, 1, fields));

    assertThat(shownTo(alice).getGroup().getMembersList())
        .hasSize(257)
        .extracting(GroupMember::getUnofficialPostName)
        .startsWith("Own 0", "", "Own 2")
        .endsWith("", "Own 256");

    groups.updateGroup(update(digit25, 3, groupFields("digit-25", digit)));

    assertThat(shownTo(alice).getGroup().getMembersList()).isEmpty();
  }

  @Test
  void membersAreListedInTheOrderOfTheirPosts() {
    given.membership(alice, digit25, cashier);
    given.membership(bruno, digit25, chairman);

    assertThat(roster(shownTo(bruno).getGroup().getMembersList()))
        .containsExactly("bruno: Chairman", "alice: Cashier");

    db.update("UPDATE g_post SET post_order=1-post_order");

    assertThat(roster(shownTo(bruno).getGroup().getMembersList()))
        .containsExactly("alice: Cashier", "bruno: Chairman");
  }

  @Test
  void onlyAdminsSeeLockedMembers() {
    var locked = given.lockedMember("locke");
    given.membership(locked, digit25, chairman);
    given.membership(bruno, digit25, cashier);

    assertThat(roster(shownTo(bruno).getGroup().getMembersList()))
        .containsExactly("bruno: Cashier");
    assertThat(roster(shownTo(alice).getGroup().getMembersList()))
        .containsExactly("locke: Chairman", "bruno: Cashier");
  }

  @Test
  void aMemberSeesTheirOwnPostsAndMayChangeTheImages() {
    given.membership(bruno, digit25, cashier, "Banker");
    given.membership(bruno, digit25, chairman);
    given.membership(alice, digit25, chairman);

    var shown = shownTo(bruno);

    assertThat(roster(shown.getMyPostsList()))
        .containsExactly("bruno: Chairman", "bruno: Cashier (Banker)");
    assertThat(shown.getCanEditImages()).isTrue();
    assertThat(shown.hasAdmin()).isFalse();
  }

  @Test
  void someoneElseSeesTheGroupWithoutBeingAbleToChangeIt() {
    given.membership(alice, digit25, chairman);

    var shown = shownTo(bruno);

    assertThat(roster(shown.getGroup().getMembersList())).containsExactly("alice: Chairman");
    assertThat(shown.getMyPostsList()).isEmpty();
    assertThat(shown.getCanEditImages()).isFalse();
    assertThat(shown.hasAdmin()).isFalse();
  }

  @Test
  void anAdminMayChangeTheImagesOfEveryGroup() {
    assertThat(shownTo(alice).getCanEditImages()).isTrue();
  }

  @Test
  void aLongerRosterDoesNotNeedMoreQueries() {
    given.membership(alice, digit25, chairman);
    var groups = signIn(alice).rpc(GroupsServiceRpc.class);
    groups.getGroup(group(digit25));
    for (String cid : List.of("carl", "dora", "emil", "fred", "gina", "hugo", "irma", "jens")) {
      given.membership(given.member(cid), digit25, cashier);
    }

    var shown = withinQueries(6, () -> groups.getGroup(group(digit25)));

    assertThat(shown.getGroup().getMembersList()).hasSize(9);
  }

  private void save(int version, MemberFields... members) {
    GroupFields.Builder fields = groupFields("digit-25", digit, members);
    signIn(alice).rpc(GroupsServiceRpc.class).updateGroup(update(digit25, version, fields));
  }

  private GetGroupResponse shownTo(Person person) {
    return signIn(person).rpc(GroupsServiceRpc.class).getGroup(group(digit25));
  }
}
