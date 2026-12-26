package it.chalmers.gamma.groups;

import static it.chalmers.gamma.groups.Requests.group;
import static it.chalmers.gamma.groups.Requests.roster;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.entry;

import it.chalmers.gamma.rpc.v1.GroupsServiceRpc;
import it.chalmers.gamma.rpc.v1.MyPostName;
import it.chalmers.gamma.rpc.v1.UpdateMyPostNamesRequest;
import it.chalmers.gamma.rpc.v1.UpdateMyPostNamesResponse;
import it.chalmers.gamma.testing.GammaTest;
import it.chalmers.gamma.testing.Person;
import it.chalmers.gamma.testing.Refused;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class MyPostNamesTest extends GammaTest {

  private Person bruno;
  private UUID digit25;
  private UUID chairman;
  private UUID cashier;
  private GroupsServiceRpc groups;

  @BeforeEach
  void brunoHasTwoPosts() {
    this.bruno = this.given.member("bruno");
    this.digit25 = this.given.group("digit-25", this.given.committee("digit"));
    this.chairman = post("Chairman", 1);
    this.cashier = post("Cashier", 2);
    this.given.membership(this.bruno, this.digit25, this.chairman, "Boss");
    this.given.membership(this.bruno, this.digit25, this.cashier);
    this.groups = signIn(this.bruno).rpc(GroupsServiceRpc.class);
  }

  @Test
  void severalNamesAreChangedAtOnce() {
    given.membership(given.member("carl"), digit25, chairman, "Carl the first");

    var saved = rename(name(cashier, "", "  Banker "), name(chairman, "Boss", "Big boss"));

    assertThat(saved.getUnofficialPostNamesList()).containsExactly("Banker", "Big boss");
    assertThat(saved.getGroupVersion()).isEqualTo(2);
    assertThat(shown())
        .containsExactlyInAnyOrder(
            "bruno: Chairman (Big boss)",
            "carl: Chairman (Carl the first)",
            "bruno: Cashier (Banker)");
    assertThat(storedVersion()).isEqualTo(2);
  }

  @Test
  void namingMyPostLeavesMyAccountFreeWhileWaitingForTheGroup() {
    var saved =
        hold("SELECT 1 FROM g_group WHERE group_id=? FOR NO KEY UPDATE", digit25)
            .during(
                () -> rename(name(cashier, "", "Banker")),
                other -> other.queryForList("SELECT 1 FROM g_user FOR UPDATE NOWAIT"));

    assertThat(saved.getUnofficialPostNamesList()).containsExactly("Banker");
  }

  @Test
  void deletingMyAccountWhileNamingBothPostsLeavesTheGroupVersionAlone() {
    var refused =
        refused(() ->
            hold(bruno)
                .during(
                    () -> rename(name(chairman, "Boss", "King"), name(cashier, "", "Banker")),
                    other -> other.update("DELETE FROM g_user WHERE user_id=?", bruno.uuid())));

    assertThat(refused.code()).isEqualTo("not_found");
    assertThat(count("g_membership")).isZero();
    assertThat(storedVersion()).isOne();
  }

  @Test
  void aBlankNameRemovesTheName() {
    var saved = rename(name(chairman, "Boss", "   "));

    assertThat(saved.getUnofficialPostNamesList()).containsExactly("");
    assertThat(shown()).containsExactly("bruno: Chairman", "bruno: Cashier");
    assertThat(count("g_membership WHERE unofficial_post_name IS NULL")).isEqualTo(2);
  }

  @Test
  void onlyTheNamesThatAreSentChange() {
    rename(name(cashier, "", "Banker"));

    assertThat(shown()).containsExactly("bruno: Chairman (Boss)", "bruno: Cashier (Banker)");
  }

  @Test
  void theSamePostInAnotherGroupKeepsItsName() {
    var digit26 = given.group("digit-26", given.board("styrit"));
    given.membership(bruno, digit26, chairman, "Boss");

    rename(name(chairman, "Boss", "King"));

    assertThat(roster(groups.getGroup(group(digit26)).getGroup().getMembersList()))
        .containsExactly("bruno: Chairman (Boss)");
  }

  @Test
  void savingNoNamesChangesNothing() {
    var saved = rename();

    assertThat(saved.hasGroupVersion()).isFalse();
    assertThat(saved.getUnofficialPostNamesList()).isEmpty();
    assertUnchanged();
  }

  @Test
  void savingNoNamesIsAcceptedForAGroupThatDoesNotExist() {
    var saved =
        groups.updateMyPostNames(
            UpdateMyPostNamesRequest.newBuilder().setGroupId(UUID.randomUUID().toString()).build());

    assertThat(saved).isEqualTo(UpdateMyPostNamesResponse.getDefaultInstance());
  }

  @Test
  void anInvalidNameIsReportedAndNoneIsSaved() {
    var refused =
        refused(
            () -> rename(name(chairman, "Boss", "Big boss"), name(cashier, "", "x".repeat(51))));

    assertThat(refused.code()).isEqualTo("invalid_argument");
    assertThat(refused.fields())
        .containsExactly(entry("posts[1].unofficialPostName", "Must be between 1 and 50"));
    assertUnchanged();
  }

  @Test
  void aPostIsNamedOnlyOnce() {
    var refused =
        refused(() -> rename(name(chairman, "Boss", "Big boss"), name(chairman, "Boss", "King")));

    assertThat(refused.code()).isEqualTo("invalid_argument");
    assertThat(refused.text()).isEqualTo("Each post can only be named once.");
    assertUnchanged();
  }

  @Test
  void aNameThatSomeoneElseChangedIsKeptAndNoneIsSaved() {
    var refused =
        refused(() -> rename(name(cashier, "Outdated", "Banker"), name(chairman, "Boss", "King")));

    assertChangedMeanwhile(refused);
    assertUnchanged();
  }

  @Test
  void aNameThatIsChangedDuringTheSaveIsKept() {
    var refused =
        refused(() ->
            hold("SELECT 1 FROM g_group WHERE group_id=? FOR UPDATE", digit25)
                .during(
                    () -> rename(name(chairman, "Boss", "King")),
                    other ->
                        other.update(
                            "UPDATE g_membership SET unofficial_post_name='Queen' WHERE post_id=?",
                            chairman)));

    assertChangedMeanwhile(refused);
    assertThat(shown()).containsExactly("bruno: Chairman (Queen)", "bruno: Cashier");
    assertThat(storedVersion()).isEqualTo(1);
  }

  @Test
  void aLoadedNameThatNobodyCanHaveHasChangedMeanwhile() {
    assertChangedMeanwhile(refused(() -> rename(name(chairman, "x".repeat(51), "King"))));
    assertChangedMeanwhile(refused(() -> rename(name(chairman, "<b>", "King"))));
    assertUnchanged();
  }

  @Test
  void anInvalidNewNameIsReportedBeforeAChangedOne() {
    var refused = refused(() -> rename(name(chairman, "<b>", "<i>")));

    assertThat(refused.fields())
        .containsExactly(
            entry("posts[0].unofficialPostName", "Cannot have illegal html characters"));
  }

  @Test
  void aPostThatOneDoesNotHaveIsNotFoundAndNoneIsSaved() {
    var secretary = post("Secretary", 3);
    given.membership(given.member("carl"), digit25, secretary, "Carl");

    var refused =
        refused(() -> rename(name(chairman, "Boss", "King"), name(secretary, "Carl", "Bruno")));

    assertThat(refused.code()).isEqualTo("not_found");
    assertThat(refused.text()).isEqualTo("You don't have that post in the group");
    assertThat(shown())
        .containsExactly("bruno: Chairman (Boss)", "bruno: Cashier", "carl: Secretary (Carl)");
    assertThat(storedVersion()).isEqualTo(1);
  }

  @Test
  void aMalformedPostIsNotFoundAndNoneIsSaved() {
    var malformed = MyPostName.newBuilder().setPostId("cashier").setUnofficialPostName("Banker");

    var refused = refused(() -> rename(name(chairman, "Boss", "King"), malformed.build()));

    assertThat(refused.code()).isEqualTo("not_found");
    assertThat(refused.text()).isEqualTo("You don't have that post in the group");
    assertUnchanged();
  }

  @Test
  void aGroupThatDoesNotExistIsNotFound() {
    for (String id : List.of("digit-25", UUID.randomUUID().toString())) {
      var refused =
          refused(() ->
              groups.updateMyPostNames(
                  UpdateMyPostNamesRequest.newBuilder()
                      .setGroupId(id)
                      .addPosts(name(chairman, "Boss", "King"))
                      .build()));

      assertThat(refused.code()).isEqualTo("not_found");
      assertThat(refused.text()).isEqualTo("Group not found");
    }
    assertUnchanged();
  }

  @Test
  void lockedMembersStayInTheGroup() {
    given.membership(given.lockedMember("locke"), digit25, cashier, "John");

    rename(name(chairman, "Boss", "King"));

    var toAdmin = signIn(given.admin("alice")).rpc(GroupsServiceRpc.class).getGroup(group(digit25));
    assertThat(roster(toAdmin.getGroup().getMembersList())).contains("locke: Cashier (John)");
  }

  private UUID post(String name, int id) {
    var uuid = new UUID(0, id);
    db.update("UPDATE g_post SET post_id=? WHERE post_id=?", uuid, given.post(name));
    return uuid;
  }

  private static MyPostName name(UUID post, String loaded, String now) {
    return MyPostName.newBuilder()
        .setPostId(post.toString())
        .setLoadedUnofficialPostName(loaded)
        .setUnofficialPostName(now)
        .build();
  }

  private UpdateMyPostNamesResponse rename(MyPostName... names) {
    return groups.updateMyPostNames(
        UpdateMyPostNamesRequest.newBuilder()
            .setGroupId(digit25.toString())
            .addAllPosts(List.of(names))
            .build());
  }

  private List<String> shown() {
    return roster(groups.getGroup(group(digit25)).getGroup().getMembersList());
  }

  private int storedVersion() {
    return db.queryForObject("SELECT version FROM g_group", Integer.class);
  }

  private void assertUnchanged() {
    assertThat(shown()).containsExactly("bruno: Chairman (Boss)", "bruno: Cashier");
    assertThat(storedVersion()).isEqualTo(1);
  }

  private static void assertChangedMeanwhile(Refused refused) {
    assertThat(refused.code()).isEqualTo("aborted");
    assertThat(refused.text())
        .isEqualTo(
            "Someone else changed your unofficial post name since this page was loaded, so nothing"
                + " was saved. Reload the page to see it, then make your changes again.");
  }
}
