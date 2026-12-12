package it.chalmers.gamma.app.group.domain;

import it.chalmers.gamma.app.common.PrettyName;
import it.chalmers.gamma.app.common.StaleDomainObjectException;
import it.chalmers.gamma.app.group.domain.GroupMember.Assignment;
import it.chalmers.gamma.app.image.domain.ImageUri;
import it.chalmers.gamma.app.supergroup.domain.SuperGroupId;
import it.chalmers.gamma.app.user.domain.Name;
import it.chalmers.gamma.app.user.domain.UserId;
import java.time.Instant;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

public record Group(
    GroupId id,
    int version,
    Name name,
    PrettyName prettyName,
    Optional<GroupYears> years,
    SuperGroupId superGroupId,
    List<GroupMember> groupMembers,
    Optional<ImageUri> avatarUri,
    Optional<ImageUri> bannerUri,
    Instant createdAt) {

  public Group {
    Objects.requireNonNull(id);
    Objects.requireNonNull(name);
    Objects.requireNonNull(prettyName);
    Objects.requireNonNull(years);
    Objects.requireNonNull(superGroupId);
    Objects.requireNonNull(avatarUri);
    Objects.requireNonNull(bannerUri);
    Objects.requireNonNull(createdAt);
    groupMembers = List.copyOf(groupMembers);
    var assignments = new HashSet<Assignment>();
    for (var member : groupMembers) {
      if (!assignments.add(member.assignment())) {
        throw new IllegalArgumentException("A member can hold the same post only once in a group");
      }
    }
  }

  public static Group create(
      Name name, PrettyName prettyName, Optional<GroupYears> years, SuperGroupId parent) {
    return new Group(
        GroupId.generate(),
        0,
        name,
        prettyName,
        years,
        parent,
        List.of(),
        Optional.empty(),
        Optional.empty(),
        Instant.now());
  }

  public Group revise(
      int expectedVersion,
      Name name,
      PrettyName prettyName,
      Optional<GroupYears> years,
      SuperGroupId parent) {
    if (version != expectedVersion) throw new StaleDomainObjectException();
    return new Group(
        id,
        version,
        name,
        prettyName,
        years,
        parent,
        groupMembers,
        avatarUri,
        bannerUri,
        createdAt);
  }

  public record RosterChanges(
      Set<Assignment> removed, Map<Assignment, UnofficialPostName> changed) {
    public RosterChanges {
      removed = Set.copyOf(removed);
      changed = Map.copyOf(changed);
    }
  }

  public RosterChanges rosterChangesSince(Map<Assignment, UnofficialPostName> original) {
    var removed = new HashSet<>(original.keySet());
    var changed = new HashMap<Assignment, UnofficialPostName>();
    for (var member : groupMembers) {
      Assignment assignment = member.assignment();
      removed.remove(assignment);
      if (!member.unofficialPostName().equals(original.get(assignment))) {
        changed.put(assignment, member.unofficialPostName());
      }
    }
    return new RosterChanges(removed, changed);
  }

  public boolean hasMember(UserId user) {
    return groupMembers.stream().anyMatch(member -> member.userId().equals(user));
  }

  public Group withGroupMembers(List<GroupMember> members) {
    return new Group(
        id,
        version,
        name,
        prettyName,
        years,
        superGroupId,
        members,
        avatarUri,
        bannerUri,
        createdAt);
  }

  /** The name people see, such as "digIT 25", "RevisIT 24/25" or "Kandidatmiddagen". */
  public String displayName() {
    return GroupYears.displayName(prettyName.value(), years);
  }
}
