package it.chalmers.gamma.app.directory;

import it.chalmers.gamma.app.authentication.AccessGuard;
import it.chalmers.gamma.app.group.GroupFacade.GroupMemberDTO;
import it.chalmers.gamma.app.group.GroupFacade.GroupWithMembersDTO;
import it.chalmers.gamma.app.group.domain.GroupYears;
import it.chalmers.gamma.app.supergroup.SuperGroupFacade.SuperGroupDTO;
import it.chalmers.gamma.app.user.PublicProfile;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;

/** Who has been in which group, as the people, person and post pages show it. */
@Service
public class Yearbook {

  public static final Comparator<GroupWithMembersDTO> NEWEST_LAST =
      Comparator.comparingInt((GroupWithMembersDTO group) ->
              GroupYears.yearOf(group.yearStart(), group.createdAt()))
          .thenComparing(GroupWithMembersDTO::createdAt);

  private final AccessGuard access;
  private final DirectoryQueries queries;

  public Yearbook(AccessGuard access, DirectoryQueries queries) {
    this.access = access;
    this.queries = queries;
  }

  public Optional<PublicProfile> person(UUID id) {
    return queries.person(id, access.requireUser().isAdmin());
  }

  public Optional<GroupWithMembersDTO> group(UUID id) {
    return queries.group(id, access.requireUser().isAdmin());
  }

  public List<PublicProfile> profiles() {
    return queries.people(access.requireUser().isAdmin());
  }

  public List<GroupWithMembersDTO> current() {
    return queries.current(access.requireUser().isAdmin());
  }

  public List<SuperGroupDTO> superGroups() {
    access.requireUser();
    return queries.superGroups();
  }

  public List<GroupWithMembersDTO> groups(UUID superGroup) {
    return queries.yearbook(superGroup, access.requireUser().isAdmin());
  }

  public static boolean isAlumni(String type) {
    return "alumni".equalsIgnoreCase(type);
  }

  public record Person(PublicProfile user, List<SuperGroupDTO> currentSuperGroups) {}

  public List<Person> people() {
    boolean admin = access.requireUser().isAdmin();
    return people(queries.people(admin), queries.current(admin));
  }

  static List<Person> people(List<PublicProfile> people, List<GroupWithMembersDTO> groups) {
    Map<UUID, List<SuperGroupDTO>> current = currentGroupsByUser(groups);
    return people.stream()
        .sorted(Comparator.comparing(user -> user.nick().toLowerCase(Locale.ROOT)))
        .map(user -> new Person(user, current.getOrDefault(user.id(), List.of())))
        .toList();
  }

  /**
   * The current group of every super group that isn't alumni, by the people in it. The groups of a
   * person are ordered by the name of their super group.
   */
  private static Map<UUID, List<SuperGroupDTO>> currentGroupsByUser(
      List<GroupWithMembersDTO> groups) {
    Map<UUID, List<SuperGroupDTO>> current = new HashMap<>();
    groups.stream()
        .collect(Collectors.groupingBy(group -> group.superGroup().id()))
        .values()
        .stream()
        .map(superGroupGroups -> superGroupGroups.stream().max(NEWEST_LAST).orElseThrow())
        .filter(group -> !isAlumni(group.superGroup().type()))
        .sorted(
            Comparator.comparing(group -> group.superGroup().prettyName().toLowerCase(Locale.ROOT)))
        .forEach(group ->
            group.groupMembers().stream()
                .map(member -> member.user().id())
                .distinct()
                .forEach(userId ->
                    current
                        .computeIfAbsent(userId, id -> new ArrayList<>())
                        .add(group.superGroup())));
    return current;
  }

  /** A post someone held in a group. */
  public record Membership(GroupWithMembersDTO group, GroupMemberDTO member) {}

  /** Someone who was in a group together with the person, and the newest such group. */
  public record Mate(PublicProfile user, GroupWithMembersDTO group) {}

  public record History(List<Membership> memberships, List<Mate> mates) {}

  /** Every group the person has been in, newest first, and everyone they were in them with. */
  public History history(UUID userId) {
    return history(userId, queries.history(userId, access.requireUser().isAdmin()));
  }

  static History history(UUID userId, List<GroupWithMembersDTO> matches) {
    List<GroupWithMembersDTO> groups = matches.stream().sorted(NEWEST_LAST.reversed()).toList();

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
  public record HolderRow(
      SuperGroupDTO superGroup, GroupWithMembersDTO latest, List<Holder> holders) {}

  public record Holder(PublicProfile user, GroupWithMembersDTO group) {}

  /**
   * The people who held the post, by super group. The super group that had the post most recently
   * comes first, and the newest holders first within it.
   */
  public List<HolderRow> holders(UUID postId) {
    return holders(postId, queries.holders(postId, access.requireUser().isAdmin()));
  }

  static List<HolderRow> holders(UUID postId, List<GroupWithMembersDTO> matches) {
    Map<UUID, List<GroupWithMembersDTO>> bySuperGroup =
        matches.stream()
            .sorted(NEWEST_LAST.reversed())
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
