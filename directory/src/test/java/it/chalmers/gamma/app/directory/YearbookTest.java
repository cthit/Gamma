package it.chalmers.gamma.app.directory;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import it.chalmers.gamma.app.authentication.AccessGuard;
import it.chalmers.gamma.app.authentication.TestActor;
import it.chalmers.gamma.app.user.PublicProfile;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class YearbookTest {

  private static final PublicProfile JIM = user("Big Tuna");
  private static final PublicProfile PAM = user("Pam-Pam");
  private static final PublicProfile DWIGHT = user("Assistant Manager");
  private static final PostSummary CHAIR = post("Chairman");
  private static final PostSummary TREASURER = post("Treasurer");

  private static final SuperGroupSummary STYRIT = superGroup("styrIT", "committee");
  private static final SuperGroupSummary OLD = superGroup("Old boys", "Alumni");

  private static final GroupRoster STYRIT_23 =
      group(STYRIT, 2023, member(JIM, CHAIR), member(PAM, TREASURER));
  private static final GroupRoster STYRIT_24 =
      group(STYRIT, 2024, member(PAM, CHAIR), member(DWIGHT, TREASURER));
  private static final GroupRoster OLD_22 = group(OLD, 2022, member(JIM, CHAIR));

  private static final List<GroupRoster> ALL = List.of(STYRIT_23, OLD_22, STYRIT_24);

  @Test
  void currentGroupsAreTheNewestOfEachSuperGroupThatIsNotAlumni() {
    SuperGroupSummary board = superGroup("The Board", "board");
    GroupRoster board24 = group(board, 2024, member(PAM, CHAIR), member(PAM, TREASURER));
    assertEquals(
        List.of(
            new Yearbook.Person(DWIGHT, List.of(STYRIT)),
            new Yearbook.Person(JIM, List.of()),
            new Yearbook.Person(PAM, List.of(STYRIT, board))),
        Yearbook.people(List.of(PAM, JIM, DWIGHT), List.of(board24, STYRIT_23, OLD_22, STYRIT_24)));
  }

  @Test
  void historyRequiresSignInBeforeReadingGroups() {
    Yearbook yearbook = new Yearbook(new AccessGuard(new TestActor(), null), null);
    assertThrows(AccessGuard.AccessDeniedException.class, () -> yearbook.history(PAM.id()));
  }

  @Test
  void historyIsNewestFirstWithEachMateOnceInTheNewestSharedGroup() {
    GroupRoster older =
        group(OLD, 2022, member(PAM, CHAIR), member(PAM, TREASURER), member(JIM, CHAIR));
    Yearbook.History pam = Yearbook.history(PAM.id(), List.of(STYRIT_23, older, STYRIT_24));
    assertEquals(
        List.of(
            new Yearbook.Membership(STYRIT_24.group(), member(PAM, CHAIR)),
            new Yearbook.Membership(STYRIT_23.group(), member(PAM, TREASURER)),
            new Yearbook.Membership(older.group(), member(PAM, CHAIR)),
            new Yearbook.Membership(older.group(), member(PAM, TREASURER))),
        pam.memberships());
    assertEquals(
        List.of(
            new Yearbook.Mate(DWIGHT, STYRIT_24.group()),
            new Yearbook.Mate(JIM, STYRIT_23.group())),
        pam.mates());
  }

  @Test
  void holdersAreBySuperGroupTheMostRecentFirst() {
    GroupRoster withoutChair = group(STYRIT, 2025, member(DWIGHT, TREASURER));
    List<Yearbook.HolderRow> chairs =
        Yearbook.holders(CHAIR.id(), ALL, Map.of(STYRIT.id(), withoutChair.group()));
    assertEquals(2, chairs.size());
    assertEquals(STYRIT, chairs.get(0).superGroup());
    assertEquals(withoutChair.group(), chairs.get(0).latest());
    assertEquals(OLD_22.group(), chairs.get(1).latest());
    assertEquals(
        List.of(
            new Yearbook.Holder(PAM, STYRIT_24.group()),
            new Yearbook.Holder(JIM, STYRIT_23.group())),
        chairs.get(0).holders());
    assertEquals(List.of(new Yearbook.Holder(JIM, OLD_22.group())), chairs.get(1).holders());
  }

  private static PublicProfile user(String nick) {
    return new PublicProfile(
        nick.toLowerCase(), nick, "First", "Last", UUID.randomUUID(), 2020, "version");
  }

  private static PostSummary post(String name) {
    return new PostSummary(UUID.randomUUID(), 0, name, name, "", 0);
  }

  private static SuperGroupSummary superGroup(String name, String type) {
    return new SuperGroupSummary(UUID.randomUUID(), 0, name, name, type, "", "");
  }

  private static RosterEntry member(PublicProfile user, PostSummary post) {
    return new RosterEntry(user, post, "");
  }

  private static GroupRoster group(SuperGroupSummary superGroup, int year, RosterEntry... members) {
    var summary =
        new GroupSummary(
            UUID.randomUUID(),
            superGroup.name() + year,
            superGroup.prettyName() + " " + year,
            superGroup.prettyName(),
            year,
            null,
            String.valueOf(year),
            superGroup,
            0,
            Instant.parse(year + "-01-01T00:00:00Z"),
            "",
            "");
    return new GroupRoster(summary, List.of(members));
  }
}
