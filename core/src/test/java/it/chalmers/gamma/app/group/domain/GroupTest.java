package it.chalmers.gamma.app.group.domain;

import static org.junit.jupiter.api.Assertions.*;

import it.chalmers.gamma.app.common.*;
import it.chalmers.gamma.app.image.domain.ImageUri;
import it.chalmers.gamma.app.post.domain.*;
import it.chalmers.gamma.app.supergroup.domain.*;
import it.chalmers.gamma.app.user.domain.*;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

class GroupTest {
  private final SuperGroupId parent = SuperGroupId.generate();
  private final UserId person = UserId.generate();
  private final GroupMember member = assignment();
  private final Group group =
      new Group(
          GroupId.generate(),
          4,
          new Name("digit-25"),
          new PrettyName("digIT"),
          Optional.of(GroupYears.single(2025)),
          parent,
          List.of(member),
          Optional.of(new ImageUri("photo.png")),
          Optional.of(new ImageUri("banner.png")),
          Instant.EPOCH);

  private GroupMember assignment() {
    return new GroupMember(person, PostId.generate(), UnofficialPostName.none());
  }

  @Test
  void membershipDependsOnlyOnIdentity() {
    assertTrue(group.hasMember(person));
    assertFalse(group.hasMember(UserId.generate()));
    assertFalse(group.withGroupMembers(List.of()).hasMember(person));
  }

  @Test
  void newGroupHasIndependentIdentityAndNoMembers() {
    var first = Group.create(group.name(), group.prettyName(), group.years(), parent);
    var second = Group.create(group.name(), group.prettyName(), group.years(), parent);
    assertNotEquals(first.id(), second.id());
    assertEquals(0, first.version());
    assertTrue(first.groupMembers().isEmpty());
  }

  @Test
  void revisingDetailsPreservesMembershipIdentityAndImages() {
    var changed =
        group.revise(
            4,
            new Name("digit-26"),
            group.prettyName(),
            Optional.of(GroupYears.single(2026)),
            parent);
    assertEquals("digIT 26", changed.displayName());
    assertEquals(group.id(), changed.id());
    assertEquals(group.createdAt(), changed.createdAt());
    assertEquals(group.groupMembers(), changed.groupMembers());
    assertEquals(group.avatarUri(), changed.avatarUri());
    assertEquals(group.bannerUri(), changed.bannerUri());
  }

  @Test
  void staleEditsAreRejectedBeforeWriting() {
    assertThrows(
        StaleDomainObjectException.class,
        () -> group.revise(3, group.name(), group.prettyName(), group.years(), parent));
  }

  @Test
  void theSamePostCannotBeAssignedTwiceByGivingItAnotherName() {
    var duplicate = new GroupMember(person, member.postId(), new UnofficialPostName("Captain"));
    assertThrows(
        IllegalArgumentException.class, () -> group.withGroupMembers(List.of(member, duplicate)));
  }

  @Test
  void multiplePostsAreAllowedAndTheRosterIsAnImmutableSnapshot() {
    var input = new ArrayList<>(List.of(member, assignment()));
    var updated = group.withGroupMembers(input);
    input.clear();
    assertEquals(2, updated.groupMembers().size());
    assertThrows(UnsupportedOperationException.class, () -> updated.groupMembers().clear());
  }

  @Test
  void aRosterChangeOnlyNamesTheAssignmentsThatDiffer() {
    var added = assignment();
    var removed = assignment();
    var unchanged = assignment();
    var nickname = new UnofficialPostName("Captain");
    var renamed = new GroupMember(person, member.postId(), nickname);
    var changes =
        group
            .withGroupMembers(List.of(added, unchanged, renamed))
            .rosterChangesSince(
                Map.of(
                    member.assignment(), UnofficialPostName.none(),
                    removed.assignment(), UnofficialPostName.none(),
                    unchanged.assignment(), UnofficialPostName.none()));
    assertEquals(Set.of(removed.assignment()), changes.removed());
    assertEquals(
        Map.of(added.assignment(), UnofficialPostName.none(), member.assignment(), nickname),
        changes.changed());
  }
}
