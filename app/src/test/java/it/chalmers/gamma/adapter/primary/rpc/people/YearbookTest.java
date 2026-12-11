package it.chalmers.gamma.adapter.primary.rpc.people;

import static org.junit.jupiter.api.Assertions.assertEquals;

import it.chalmers.gamma.app.group.GroupFacade.GroupMemberDTO;
import it.chalmers.gamma.app.group.GroupFacade.GroupWithMembersDTO;
import it.chalmers.gamma.app.post.PostFacade.PostDTO;
import it.chalmers.gamma.app.supergroup.SuperGroupFacade.SuperGroupDTO;
import it.chalmers.gamma.app.user.UserFacade.UserDTO;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class YearbookTest {

  private static final UserDTO JIM = user("Big Tuna");
  private static final UserDTO PAM = user("Pam-Pam");
  private static final UserDTO DWIGHT = user("Assistant Manager");
  private static final PostDTO CHAIR = post("Chairman");
  private static final PostDTO TREASURER = post("Treasurer");

  private static final SuperGroupDTO STYRIT = superGroup("styrIT", "committee");
  private static final SuperGroupDTO OLD = superGroup("Old boys", "alumni");

  private static final GroupWithMembersDTO STYRIT_23 =
      group(STYRIT, 2023, member(JIM, CHAIR), member(PAM, TREASURER));
  private static final GroupWithMembersDTO STYRIT_24 =
      group(STYRIT, 2024, member(PAM, CHAIR), member(DWIGHT, TREASURER));
  private static final GroupWithMembersDTO OLD_22 = group(OLD, 2022, member(JIM, CHAIR));

  private static final List<GroupWithMembersDTO> ALL = List.of(STYRIT_23, OLD_22, STYRIT_24);

  @Test
  void currentGroupsAreTheNewestOfEachSuperGroupThatIsNotAlumni() {
    var current = Yearbook.currentGroupsByUser(ALL);
    assertEquals(List.of(STYRIT_24), current.get(PAM.id()));
    assertEquals(List.of(STYRIT_24), current.get(DWIGHT.id()));
    assertEquals(null, current.get(JIM.id()));
  }

  @Test
  void historyIsNewestFirstWithEachMateOnceInTheNewestSharedGroup() {
    Yearbook.History pam = Yearbook.history(PAM.id(), ALL);
    assertEquals(
        List.of(STYRIT_24, STYRIT_23),
        pam.memberships().stream().map(Yearbook.Membership::group).toList());
    assertEquals(
        List.of(new Yearbook.Mate(DWIGHT, STYRIT_24), new Yearbook.Mate(JIM, STYRIT_23)),
        pam.mates());
  }

  @Test
  void holdersAreBySuperGroupTheMostRecentFirst() {
    List<Yearbook.HolderRow> chairs = Yearbook.holders(CHAIR.id(), ALL);
    assertEquals(2, chairs.size());
    assertEquals(STYRIT, chairs.get(0).superGroup());
    assertEquals(STYRIT_24, chairs.get(0).latest());
    assertEquals(
        List.of(new Yearbook.Holder(PAM, STYRIT_24), new Yearbook.Holder(JIM, STYRIT_23)),
        chairs.get(0).holders());
    assertEquals(List.of(new Yearbook.Holder(JIM, OLD_22)), chairs.get(1).holders());
  }

  private static UserDTO user(String nick) {
    return new UserDTO(nick.toLowerCase(), nick, "First", "Last", UUID.randomUUID(), 2020);
  }

  private static PostDTO post(String name) {
    return new PostDTO(UUID.randomUUID(), 0, name, name, "", 0);
  }

  private static SuperGroupDTO superGroup(String name, String type) {
    return new SuperGroupDTO(UUID.randomUUID(), 0, name, name, type, "", "");
  }

  private static GroupMemberDTO member(UserDTO user, PostDTO post) {
    return new GroupMemberDTO(user, post, "");
  }

  private static GroupWithMembersDTO group(
      SuperGroupDTO superGroup, int year, GroupMemberDTO... members) {
    return new GroupWithMembersDTO(
        UUID.randomUUID(),
        0,
        superGroup.name() + year,
        superGroup.prettyName() + " " + year,
        superGroup.prettyName(),
        year,
        null,
        String.valueOf(year),
        List.of(members),
        superGroup,
        Instant.parse(year + "-01-01T00:00:00Z"),
        "",
        "");
  }
}
