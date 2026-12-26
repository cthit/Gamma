package it.chalmers.gamma.directory;

import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.rpc.v1.ListPeopleRequest;
import it.chalmers.gamma.rpc.v1.ListedPerson;
import it.chalmers.gamma.rpc.v1.PeopleServiceRpc;
import it.chalmers.gamma.rpc.v1.PersonSuperGroup;
import it.chalmers.gamma.testing.GammaTest;
import it.chalmers.gamma.testing.Person;
import it.chalmers.gamma.testing.Picture;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class PeopleListTest extends GammaTest {

  @Test
  void everyoneIsListedByNickIgnoringCase() {
    var caesar = given.member("caesar", "ada", "Caesar", "Carlsson");
    given.member("bella", "Zoe", "Bella", "Berg");
    given.member("alice", "bob", "Alice", "Andersson");
    given.avatar(caesar, "caesar.png");

    var people = people(caesar);

    assertThat(people).extracting(ListedPerson::getNick).containsExactly("ada", "bob", "Zoe");
    assertThat(people.getFirst())
        .isEqualTo(
            ListedPerson.newBuilder()
                .setId(caesar.id())
                .setNick("ada")
                .setFirstName("Caesar")
                .setLastName("Carlsson")
                .setCid("caesar")
                .setAvatarVersion(Picture.versionOf("caesar.png"))
                .build());
  }

  @Test
  void aPersonHasTheSuperGroupsWhoseCurrentGroupTheyAreInEachOnceByName() {
    var alice = given.member("alice");
    var chairman = given.post("Chairman");
    var treasurer = given.post("Treasurer");
    var styrit = given.superGroup("styrIT", "board");
    var digit = given.superGroup("DigIT", "committee");
    var armit = given.superGroup("armIT", "committee");
    for (UUID superGroup : List.of(styrit, digit, armit)) {
      var group = given.group("current-" + superGroup, superGroup, 2024, null);
      given.membership(alice, group, chairman);
      given.membership(alice, group, treasurer);
    }

    assertThat(people(alice).getFirst().getCurrentSuperGroupsList())
        .containsExactly(ref(armit, "armIT"), ref(digit, "DigIT"), ref(styrit, "styrIT"));
  }

  @Test
  void olderGroupsAndAlumniAreNotSomeonesCurrentGroups() {
    var alice = given.member("alice");
    var chairman = given.post("Chairman");
    var digit = given.superGroup("digIT", "committee");
    given.membership(alice, given.group("digit23", digit, 2023, null), chairman);
    given.group("digit24", digit, 2024, null);
    var alumni = given.superGroup("Old boys", "alumni");
    given.membership(alice, given.group("oldboys24", alumni, 2024, null), chairman);

    assertThat(people(alice).getFirst().getCurrentSuperGroupsList()).isEmpty();
  }

  @Test
  void aTypeFromBeforeTypesHadOnlySmallLettersCountsAsAlumniToo() {
    var alice = given.member("alice");
    var alumni = given.superGroup("Old boys", "Alumni");
    given.membership(alice, given.group("oldboys24", alumni), given.post("Chairman"));

    assertThat(people(alice).getFirst().getCurrentSuperGroupsList()).isEmpty();
  }

  private static PersonSuperGroup ref(UUID superGroup, String name) {
    return PersonSuperGroup.newBuilder().setId(superGroup.toString()).setName(name).build();
  }

  private List<ListedPerson> people(Person viewer) {
    return signIn(viewer)
        .rpc(PeopleServiceRpc.class)
        .listPeople(ListPeopleRequest.getDefaultInstance())
        .getPeopleList();
  }
}
