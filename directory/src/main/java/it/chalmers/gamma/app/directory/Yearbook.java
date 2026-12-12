package it.chalmers.gamma.app.directory;

import it.chalmers.gamma.app.authentication.AccessGuard;
import it.chalmers.gamma.app.group.domain.GroupYears;
import it.chalmers.gamma.app.supergroup.domain.SuperGroupType;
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
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

/** Who has been in which group, as the people, person and post pages show it. */
@Service
public class Yearbook {

  public static final Comparator<GroupRoster> NEWEST_LAST =
      Comparator.comparingInt((GroupRoster roster) ->
              GroupYears.yearOf(roster.group().yearStart(), roster.group().createdAt()))
          .thenComparing(roster -> roster.group().createdAt());

  private final AccessGuard access;
  private final DirectoryQueries queries;

  public Yearbook(AccessGuard access, DirectoryQueries queries) {
    this.access = access;
    this.queries = queries;
  }

  public Optional<PublicProfile> person(UUID id) {
    return queries.person(id, access.requireUser().isAdmin());
  }

  public Optional<GroupRoster> group(UUID id) {
    return queries.group(id, access.requireUser().isAdmin());
  }

  public List<PublicProfile> profiles() {
    return queries.people(access.requireUser().isAdmin());
  }

  public List<GroupRoster> current() {
    return queries.current(access.requireUser().isAdmin());
  }

  public List<SuperGroupSummary> superGroups() {
    access.requireUser();
    return queries.superGroups();
  }

  public record Archive(SuperGroupSummary owner, List<GroupRoster> groups) {
    public Archive {
      groups = List.copyOf(groups);
    }
  }

  public record Edition(
      List<GroupRoster> groups, Optional<SuperGroupSummary> alumniOf, List<Archive> alumni) {
    public Edition {
      groups = List.copyOf(groups);
      alumni = List.copyOf(alumni);
    }
  }

  @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
  public Edition edition(UUID id) {
    boolean admin = access.requireUser().isAdmin();
    var byOwner =
        queries.yearbook(id, admin).stream()
            .sorted(NEWEST_LAST.reversed())
            .collect(Collectors.groupingBy(group -> group.group().superGroup().id()));
    var linked = queries.related(id);
    var parent = linked.stream().filter(group -> !isAlumni(group.type())).findFirst();
    var alumni =
        linked.stream()
            .filter(group -> isAlumni(group.type()))
            .map(group -> new Archive(group, byOwner.getOrDefault(group.id(), List.of())))
            .toList();
    return new Edition(byOwner.getOrDefault(id, List.of()), parent, alumni);
  }

  public static boolean isAlumni(String type) {
    return SuperGroupType.isAlumni(type);
  }

  public record Person(PublicProfile user, List<SuperGroupSummary> currentSuperGroups) {}

  public List<Person> people() {
    boolean admin = access.requireUser().isAdmin();
    return people(queries.people(admin), queries.current(admin));
  }

  static List<Person> people(List<PublicProfile> people, List<GroupRoster> groups) {
    Map<UUID, List<SuperGroupSummary>> current = currentGroupsByUser(groups);
    return people.stream()
        .sorted(Comparator.comparing(user -> user.nick().toLowerCase(Locale.ROOT)))
        .map(user -> new Person(user, current.getOrDefault(user.id(), List.of())))
        .toList();
  }

  /**
   * The current group of every super group that isn't alumni, by the people in it. The groups of a
   * person are ordered by the name of their super group.
   */
  private static Map<UUID, List<SuperGroupSummary>> currentGroupsByUser(List<GroupRoster> groups) {
    Map<UUID, List<SuperGroupSummary>> current = new HashMap<>();
    groups.stream()
        .collect(Collectors.groupingBy(roster -> roster.group().superGroup().id()))
        .values()
        .stream()
        .map(superGroupGroups -> superGroupGroups.stream().max(NEWEST_LAST).orElseThrow())
        .filter(roster -> !isAlumni(roster.group().superGroup().type()))
        .sorted(
            Comparator.comparing(
                roster -> roster.group().superGroup().prettyName().toLowerCase(Locale.ROOT)))
        .forEach(roster ->
            roster.members().stream()
                .map(member -> member.user().id())
                .distinct()
                .forEach(userId ->
                    current
                        .computeIfAbsent(userId, id -> new ArrayList<>())
                        .add(roster.group().superGroup())));
    return current;
  }

  /** A post someone held in a group. */
  public record Membership(GroupSummary group, RosterEntry member) {}

  /** Someone who was in a group together with the person, and the newest such group. */
  public record Mate(PublicProfile user, GroupSummary group) {}

  public record History(List<Membership> memberships, List<Mate> mates) {}

  /** Every group the person has been in, newest first, and everyone they were in them with. */
  public History history(UUID userId) {
    return history(userId, queries.history(userId, access.requireUser().isAdmin()));
  }

  static History history(UUID userId, List<GroupRoster> matches) {
    List<GroupRoster> groups = matches.stream().sorted(NEWEST_LAST.reversed()).toList();

    List<Membership> memberships =
        groups.stream()
            .flatMap(roster ->
                roster.members().stream()
                    .filter(member -> member.user().id().equals(userId))
                    .map(member -> new Membership(roster.group(), member)))
            .toList();

    Map<UUID, Mate> mates = new LinkedHashMap<>();
    groups.forEach(roster ->
        roster.members().stream()
            .filter(member -> !member.user().id().equals(userId))
            .forEach(member ->
                mates.putIfAbsent(member.user().id(), new Mate(member.user(), roster.group()))));

    return new History(memberships, List.copyOf(mates.values()));
  }

  /** Everyone who held a post in the groups of a super group. */
  public record HolderRow(
      SuperGroupSummary superGroup, GroupSummary latest, List<Holder> holders) {}

  public record Holder(PublicProfile user, GroupSummary group) {}

  /**
   * The people who held the post, by super group. The super group that had the post most recently
   * comes first, and the newest holders first within it.
   */
  public List<HolderRow> holders(UUID postId) {
    return holders(postId, queries.holders(postId, access.requireUser().isAdmin()));
  }

  static List<HolderRow> holders(UUID postId, List<GroupRoster> matches) {
    Map<UUID, List<GroupRoster>> bySuperGroup =
        matches.stream()
            .sorted(NEWEST_LAST.reversed())
            .collect(
                Collectors.groupingBy(
                    roster -> roster.group().superGroup().id(),
                    LinkedHashMap::new,
                    Collectors.toList()));

    return bySuperGroup.values().stream()
        .map(superGroupGroups ->
            new HolderRow(
                superGroupGroups.getFirst().group().superGroup(),
                superGroupGroups.getFirst().group(),
                superGroupGroups.stream()
                    .flatMap(roster ->
                        roster.members().stream()
                            .filter(member -> member.post().id().equals(postId))
                            .map(member -> new Holder(member.user(), roster.group())))
                    .toList()))
        .filter(row -> !row.holders().isEmpty())
        .toList();
  }
}
