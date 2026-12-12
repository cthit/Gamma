package it.chalmers.gamma.app.directory;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import it.chalmers.gamma.app.authentication.AccessGuard;
import it.chalmers.gamma.app.group.GroupFacade;
import it.chalmers.gamma.app.group.GroupFacade.GroupMemberDTO;
import it.chalmers.gamma.app.group.GroupFacade.GroupWithMembersDTO;
import it.chalmers.gamma.app.post.PostFacade;
import it.chalmers.gamma.app.post.PostFacade.PostDTO;
import it.chalmers.gamma.app.supergroup.SuperGroupFacade.SuperGroupDTO;
import it.chalmers.gamma.app.user.UserFacade;
import it.chalmers.gamma.app.user.UserFacade.UserDTO;
import it.chalmers.gamma.security.authentication.AuthenticationExtractor;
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
  private static final SuperGroupDTO OLD = superGroup("Old boys", "Alumni");

  private static final GroupWithMembersDTO STYRIT_23 =
      group(STYRIT, 2023, member(JIM, CHAIR), member(PAM, TREASURER));
  private static final GroupWithMembersDTO STYRIT_24 =
      group(STYRIT, 2024, member(PAM, CHAIR), member(DWIGHT, TREASURER));
  private static final GroupWithMembersDTO OLD_22 = group(OLD, 2022, member(JIM, CHAIR));

  private static final List<GroupWithMembersDTO> ALL = List.of(STYRIT_23, OLD_22, STYRIT_24);

  @Test
  void currentGroupsAreTheNewestOfEachSuperGroupThatIsNotAlumni() {
    SuperGroupDTO board = superGroup("The Board", "board");
    GroupWithMembersDTO board24 = group(board, 2024, member(PAM, CHAIR), member(PAM, TREASURER));
    GroupFacade groups =
        new GroupFacade(null, null, null, null, null) {
          @Override
          public List<GroupWithMembersDTO> getAllWithMembers() {
            return List.of(board24, STYRIT_23, OLD_22, STYRIT_24);
          }
        };
    UserFacade users =
        new UserFacade(null, null, null, null, null, null, null, null, null) {
          @Override
          public List<UserDTO> getAll() {
            return List.of(PAM, JIM, DWIGHT);
          }
        };

    assertEquals(
        List.of(
            new Yearbook.Person(DWIGHT, List.of(STYRIT)),
            new Yearbook.Person(JIM, List.of()),
            new Yearbook.Person(PAM, List.of(STYRIT, board))),
        new Yearbook(groups, users, null).people());
  }

  @Test
  void historyRequiresSignInBeforeReadingGroups() {
    GroupFacade groups =
        new GroupFacade(
            new AccessGuard(new AuthenticationExtractor(), null), null, null, null, null);
    Yearbook yearbook = new Yearbook(groups, null, null);
    assertThrows(AccessGuard.AccessDeniedException.class, () -> yearbook.history(PAM.id()));
  }

  @Test
  void historyIsNewestFirstWithEachMateOnceInTheNewestSharedGroup() {
    GroupWithMembersDTO older =
        group(OLD, 2022, member(PAM, CHAIR), member(PAM, TREASURER), member(JIM, CHAIR));
    GroupFacade groups =
        new GroupFacade(null, null, null, null, null) {
          @Override
          public List<GroupWithMembersDTO> getAllByMember(UUID userId) {
            assertEquals(PAM.id(), userId);
            return List.of(STYRIT_23, older, STYRIT_24);
          }
        };

    Yearbook.History pam = new Yearbook(groups, null, null).history(PAM.id());
    assertEquals(
        List.of(
            new Yearbook.Membership(STYRIT_24, member(PAM, CHAIR)),
            new Yearbook.Membership(STYRIT_23, member(PAM, TREASURER)),
            new Yearbook.Membership(older, member(PAM, CHAIR)),
            new Yearbook.Membership(older, member(PAM, TREASURER))),
        pam.memberships());
    assertEquals(
        List.of(new Yearbook.Mate(DWIGHT, STYRIT_24), new Yearbook.Mate(JIM, STYRIT_23)),
        pam.mates());
  }

  @Test
  void holdersAreBySuperGroupTheMostRecentFirst() {
    PostFacade posts =
        new PostFacade(null, null, null) {
          @Override
          public List<GroupWithMembersDTO> getPostUsages(UUID postId) {
            assertEquals(CHAIR.id(), postId);
            return ALL;
          }
        };
    List<Yearbook.HolderRow> chairs = new Yearbook(null, null, posts).holders(CHAIR.id());
    assertEquals(2, chairs.size());
    assertEquals(STYRIT, chairs.get(0).superGroup());
    assertEquals(STYRIT_24, chairs.get(0).latest());
    assertEquals(
        List.of(new Yearbook.Holder(PAM, STYRIT_24), new Yearbook.Holder(JIM, STYRIT_23)),
        chairs.get(0).holders());
    assertEquals(List.of(new Yearbook.Holder(JIM, OLD_22)), chairs.get(1).holders());
  }

  private static UserDTO user(String nick) {
    return new UserDTO(
        nick.toLowerCase(), nick, "First", "Last", UUID.randomUUID(), 2020, "version");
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
