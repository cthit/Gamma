package it.chalmers.gamma.groups.yearbook;

import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.rpc.v1.ListPeopleRequest;
import it.chalmers.gamma.rpc.v1.ListedPerson;
import it.chalmers.gamma.rpc.v1.PeopleServiceRpc;
import it.chalmers.gamma.rpc.v1.PersonSuperGroup;
import it.chalmers.gamma.testing.Person;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class PeopleListTest extends YearbookSetup {

  @Test
  void everyoneIsListedByNickIgnoringCase() {
    var caesar = member("caesar", "ada", "Caesar", "Carlsson");
    member("bella", "Zoe", "Bella", "Berg");
    member("alice", "bob", "Alice", "Andersson");
    avatar(caesar, "caesar.png");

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
                .setAvatarVersion(version("caesar.png"))
                .build());
  }

  @Test
  void aPersonHasTheSuperGroupsWhoseCurrentGroupTheyAreInEachOnceByName() {
    var alice = given.member("alice");
    var chairman = given.post("Chairman");
    var treasurer = given.post("Treasurer");
    var styrit = superGroup("styrIT", "board");
    var digit = superGroup("DigIT", "committee");
    var armit = superGroup("armIT", "committee");
    for (UUID superGroup : List.of(styrit, digit, armit)) {
      var group = group("current-" + superGroup, superGroup, 2024, null);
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
    var digit = superGroup("digIT", "committee");
    given.membership(alice, group("digit23", digit, 2023, null), chairman);
    group("digit24", digit, 2024, null);
    var alumni = superGroup("Old boys", "alumni");
    given.membership(alice, group("oldboys24", alumni, 2024, null), chairman);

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
