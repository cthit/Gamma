package it.chalmers.gamma.adapter.primary.rpc.people;

import it.chalmers.gamma.adapter.primary.rpc.directory.SuperGroupTypes;
import it.chalmers.gamma.app.group.GroupFacade.GroupMemberDTO;
import it.chalmers.gamma.app.group.GroupFacade.GroupWithMembersDTO;
import it.chalmers.gamma.app.supergroup.SuperGroupFacade.SuperGroupDTO;
import it.chalmers.gamma.app.user.UserFacade.UserDTO;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

/** Who has been in which group, as the people, person and post pages show it. */
final class Yearbook {

  private Yearbook() {}

  /**
   * The current group of every super group that isn't alumni, by the people in it. The groups of a
   * person are ordered by the name of their super group.
   */
  static Map<UUID, List<GroupWithMembersDTO>> currentGroupsByUser(
      List<GroupWithMembersDTO> groups) {
    Map<UUID, List<GroupWithMembersDTO>> current = new HashMap<>();
    groups.stream()
        .collect(Collectors.groupingBy(group -> group.superGroup().id()))
        .values()
        .stream()
        .map(superGroupGroups ->
            superGroupGroups.stream().max(SuperGroupTypes.NEWEST_LAST).orElseThrow())
        .filter(group -> !SuperGroupTypes.isAlumni(group.superGroup().type()))
        .sorted(
            Comparator.comparing(group -> group.superGroup().prettyName().toLowerCase(Locale.ROOT)))
        .forEach(group ->
            group.groupMembers().stream()
                .map(member -> member.user().id())
                .distinct()
                .forEach(
                    userId -> current.computeIfAbsent(userId, id -> new ArrayList<>()).add(group)));
    return current;
  }

  /** A post someone held in a group. */
  record Membership(GroupWithMembersDTO group, GroupMemberDTO member) {}

  /** Someone who was in a group together with the person, and the newest such group. */
  record Mate(UserDTO user, GroupWithMembersDTO group) {}

  record History(List<Membership> memberships, List<Mate> mates) {}

  /** Every group the person has been in, newest first, and everyone they were in them with. */
  static History history(UUID userId, List<GroupWithMembersDTO> allGroups) {
    List<GroupWithMembersDTO> groups =
        allGroups.stream()
            .filter(
                group -> group.groupMembers().stream().anyMatch(m -> m.user().id().equals(userId)))
            .sorted(SuperGroupTypes.NEWEST_LAST.reversed())
            .toList();

    List<Membership> memberships =
        groups.stream()
            .flatMap(group ->
                group.groupMembers().stream()
                    .filter(member -> member.user().id().equals(userId))
                    .map(member -> new Membership(group, member)))
            .toList();

    Map<UUID, Mate> mates = new LinkedHashMap<>();
    groups.forEach(group ->
        group.groupMembers().stream()
            .filter(member -> !member.user().id().equals(userId))
            .forEach(
                member -> mates.putIfAbsent(member.user().id(), new Mate(member.user(), group))));

    return new History(memberships, List.copyOf(mates.values()));
  }

  /** Everyone who held a post in the groups of a super group. */
  record HolderRow(SuperGroupDTO superGroup, GroupWithMembersDTO latest, List<Holder> holders) {}

  record Holder(UserDTO user, GroupWithMembersDTO group) {}

  /**
   * The people who held the post, by super group. The super group that had the post most recently
   * comes first, and the newest holders first within it.
   */
  static List<HolderRow> holders(UUID postId, List<GroupWithMembersDTO> groups) {
    Map<UUID, List<GroupWithMembersDTO>> bySuperGroup =
        groups.stream()
            .sorted(SuperGroupTypes.NEWEST_LAST.reversed())
            .collect(
                Collectors.groupingBy(
                    group -> group.superGroup().id(), LinkedHashMap::new, Collectors.toList()));

    return bySuperGroup.values().stream()
        .map(superGroupGroups ->
            new HolderRow(
                superGroupGroups.getFirst().superGroup(),
                superGroupGroups.getFirst(),
                superGroupGroups.stream()
                    .flatMap(group ->
                        group.groupMembers().stream()
                            .filter(member -> member.post().id().equals(postId))
                            .map(member -> new Holder(member.user(), group)))
                    .toList()))
        .filter(row -> !row.holders().isEmpty())
        .toList();
  }
}
