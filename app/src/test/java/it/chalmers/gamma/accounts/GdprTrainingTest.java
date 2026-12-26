package it.chalmers.gamma.accounts;

import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.rpc.v1.AdminPageUser;
import it.chalmers.gamma.rpc.v1.ChangeGdprTrainedRequest;
import it.chalmers.gamma.rpc.v1.GdprTrainingServiceRpc;
import it.chalmers.gamma.rpc.v1.ListGdprTrainedRequest;
import it.chalmers.gamma.rpc.v1.ListGdprTrainedResponse;
import it.chalmers.gamma.rpc.v1.SetGdprTrainedRequest;
import it.chalmers.gamma.testing.Background;
import it.chalmers.gamma.testing.GammaTest;
import it.chalmers.gamma.testing.Person;
import it.chalmers.gamma.testing.Refused;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class GdprTrainingTest extends GammaTest {

  private static final String STALE =
      "Someone else changed who is GDPR trained since this page was loaded, so nothing was saved."
          + " Reload the page to see who is GDPR trained now, then make your changes again.";

  private Person alice;
  private Person bob;
  private Person carol;
  private GdprTrainingServiceRpc training;

  @BeforeEach
  void anAdminIsSignedInAndBobIsTrained() {
    this.alice = given.admin("alice");
    this.bob = given.member("bobby");
    this.carol = given.member("carol");
    this.training = signIn(alice).rpc(GdprTrainingServiceRpc.class);
    given.gdprTraining(bob);
  }

  @Test
  void thoseWhoAreTrainedAreListedFirstAndEveryoneIsSortedByNick() {
    given.lockedMember("aaron");
    given.gdprTraining(carol);

    var listed = list().getUsersList();

    assertThat(listed)
        .extracting(AdminPageUser::getCid)
        .containsExactly("bobby", "carol", "aaron", "alice");
    assertThat(listed)
        .extracting(AdminPageUser::getChecked)
        .containsExactly(true, true, false, false);
  }

  @Test
  void anInvalidAvatarPathDoesNotHideWhoIsTrained() {
    given.avatar(bob, "avatar-without-an-extension");

    assertThat(list().getUsersList())
        .filteredOn(AdminPageUser::getChecked)
        .extracting(AdminPageUser::getCid)
        .containsExactly("bobby");
  }

  @Test
  void aChangeIsSavedAndTheNextOneContinuesFromItsRevision() {
    var loaded = list().getRevision();

    var next = change(loaded, List.of(carol, alice), List.of(bob));

    assertThat(trained()).containsExactly("alice", "carol");
    assertThat(next).isNotEqualTo(loaded).isEqualTo(list().getRevision());
    change(next, List.of(), List.of(alice));
    assertThat(trained()).containsExactly("carol");
  }

  @Test
  void theSamePeopleHaveTheSameRevision() {
    var loaded = list().getRevision();

    var changed = change(loaded, List.of(carol), List.of());
    var changedBack = change(changed, List.of(), List.of(carol));

    assertThat(changedBack).isEqualTo(loaded);
  }

  @Test
  void aChangeToAListThatSomeoneElseChangedIsRefused() {
    var loaded = list().getRevision();
    change(loaded, List.of(carol), List.of());

    var refused = refused(() -> change(loaded, List.of(alice), List.of(bob)));

    assertThat(refused.code()).isEqualTo("aborted");
    assertThat(refused.text()).isEqualTo(STALE);
    assertThat(trained()).containsExactly("bobby", "carol");
  }

  @Test
  void trainingWhoIsTrainedAndUntrainingWhoIsNotChangesNothing() {
    var before = everythingStored();

    var next = change(list().getRevision(), List.of(bob), List.of(carol));

    assertThat(next).isEqualTo(list().getRevision());
    assertThat(everythingStored()).isEqualTo(before);
  }

  @Test
  void thePageThatSendsTheWholeListSavesIt() {
    replace(List.of(bob), carol, alice, carol);

    assertThat(trained()).containsExactly("alice", "carol");
  }

  @Test
  void theWholeListIsRefusedWhenSomeoneElseChangedIt() {
    for (var loaded : List.of(List.<Person>of(), List.of(bob, carol))) {
      var refused = refused(() -> replace(loaded, alice));

      assertThat(refused.code()).isEqualTo("aborted");
      assertThat(refused.text()).isEqualTo(STALE);
    }
    assertThat(trained()).containsExactly("bobby");
  }

  @Test
  void whenOneOfThemNoLongerExistsNobodyIsChanged() {
    var gone = given.member("gone");
    var loaded = list().getRevision();
    db.update("DELETE FROM g_user WHERE user_id=?", gone.uuid());

    var change = refused(() -> change(loaded, List.of(carol, gone), List.of(bob)));
    var wholeList = refused(() -> replace(List.of(bob), carol, gone));

    assertThat(change.text()).isEqualTo(STALE);
    assertThat(wholeList.text()).isEqualTo(STALE);
    assertThat(trained()).containsExactly("bobby");
  }

  @Test
  void whenOneOfThemIsDeletedAtTheSameTimeNobodyIsChanged() {
    var loaded = list().getRevision();
    var refused =
        refused(() ->
            hold(carol)
                .during(
                    () -> change(loaded, List.of(alice, carol), List.of(bob)),
                    other -> other.update("DELETE FROM g_user WHERE user_id=?", carol.uuid())));

    assertThat(refused.text()).isEqualTo(STALE);
    assertThat(trained()).containsExactly("bobby");
  }

  @Test
  void ofTwoChangesToTheSameListAtTheSameTimeOneIsRefused() {
    var loaded = list().getRevision();

    var changes =
        holdGdprTrainingChanges()
            .inOrder(
                () -> change(loaded, List.of(alice), List.of()),
                () -> change(loaded, List.of(carol), List.of()));

    assertThat(changes).extracting(Background::outcome).containsExactly("done", "aborted");
    assertThat(trained()).containsExactlyInAnyOrder("alice", "bobby");
  }

  @Test
  void ofTwoWholeListsSavedAtTheSameTimeOneIsRefused() {
    var saves =
        holdGdprTrainingChanges()
            .inOrder(
                () -> replace(List.of(bob), bob, alice), () -> replace(List.of(bob), bob, carol));

    assertThat(saves).extracting(Background::outcome).containsExactly("done", "aborted");
    assertThat(trained()).containsExactlyInAnyOrder("alice", "bobby");
  }

  @Test
  void whatIsNotAnIdIsReportedAtItsField() {
    var set = SetGdprTrainedRequest.newBuilder();
    var change = ChangeGdprTrainedRequest.newBuilder().setLoadedRevision(list().getRevision());

    var wrong =
        List.of(
            refused(() -> training.setGdprTrained(set.clone().addUserIds("x").build())),
            refused(() -> training.setGdprTrained(set.clone().addLoadedUserIds("x").build())),
            refused(() -> training.changeGdprTrained(change.clone().addAddedUserIds("x").build())),
            refused(
                () -> training.changeGdprTrained(change.clone().addRemovedUserIds("x").build())));

    assertThat(wrong).extracting(Refused::code).containsOnly("invalid_argument");
    assertThat(wrong)
        .extracting(Refused::fields)
        .containsExactly(
            Map.of("userIds", "Not a user"),
            Map.of("loadedUserIds", "Not a user"),
            Map.of("addedUserIds", "Not a user"),
            Map.of("removedUserIds", "Not a user"));
    assertThat(trained()).containsExactly("bobby");
  }

  @Test
  void aChangeAmongThousandsTakesOnlyAFewQueries() {
    db.update(
        """
        INSERT INTO g_user(user_id,cid,nick,first_name,last_name,email,language,acceptance_year,version,created_at,updated_at)
        SELECT gen_random_uuid(),'p'||n,'p'||n,'x','x','p'||n||'@example.org','EN',2020,1,now(),now()
        FROM generate_series(1,6000) n
        """);
    db.update(
        "INSERT INTO g_gdpr_trained(user_id,created_at) SELECT user_id,now() FROM g_user WHERE cid LIKE 'p%' LIMIT 5000");
    assertThat(list().getUsersCount()).isEqualTo(6003);

    var loaded = withinQueries(4, this::list);
    var next = withinQueries(5, () -> change(loaded.getRevision(), List.of(carol), List.of(bob)));

    assertThat(list().getRevision()).isEqualTo(next);
    assertThat(trained()).hasSize(5001).contains("carol").doesNotContain("bobby");
  }

  private ListGdprTrainedResponse list() {
    return training.listGdprTrained(ListGdprTrainedRequest.getDefaultInstance());
  }

  private List<String> trained() {
    return list().getUsersList().stream()
        .filter(AdminPageUser::getChecked)
        .map(AdminPageUser::getCid)
        .toList();
  }

  private String change(String revision, List<Person> added, List<Person> removed) {
    return training
        .changeGdprTrained(
            ChangeGdprTrainedRequest.newBuilder()
                .setLoadedRevision(revision)
                .addAllAddedUserIds(added.stream().map(Person::id).toList())
                .addAllRemovedUserIds(removed.stream().map(Person::id).toList())
                .build())
        .getRevision();
  }

  private void replace(List<Person> loaded, Person... chosen) {
    training.setGdprTrained(
        SetGdprTrainedRequest.newBuilder()
            .addAllLoadedUserIds(loaded.stream().map(Person::id).toList())
            .addAllUserIds(Stream.of(chosen).map(Person::id).toList())
            .build());
  }
}
