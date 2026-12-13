package it.chalmers.gamma.app.directory;

import it.chalmers.gamma.app.authentication.AccessGuard;
import it.chalmers.gamma.app.group.domain.GroupYears;
import it.chalmers.gamma.app.supergroup.domain.SuperGroupType;
import it.chalmers.gamma.app.user.DirectoryVisibility;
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
import java.util.stream.IntStream;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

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

  private DirectoryVisibility visibility() {
    return DirectoryVisibility.forUser(access.requireUser());
  }

  public Optional<PublicProfile> person(UUID id) {
    return queries.person(id, visibility());
  }

  public Optional<GroupRoster> group(UUID id) {
    return queries.group(id, visibility());
  }

  public List<PublicProfile> profiles() {
    return queries.people(visibility());
  }

  public List<GroupRoster> current() {
    return queries.current(visibility());
  }

  public List<SuperGroupSummary> superGroups() {
    access.requireUser();
    return queries.superGroups();
  }

  public record Term(int position, GroupRoster roster) {}

  public record Archive(SuperGroupSummary owner, List<Term> groups) {
    public Archive {
      groups = List.copyOf(groups);
    }
  }

  public record Edition(
      List<Term> groups, Optional<SuperGroupSummary> alumniOf, List<Archive> alumni) {
    public Edition {
      groups = List.copyOf(groups);
      alumni = List.copyOf(alumni);
    }
  }

  @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
  public Edition edition(UUID id) {
    DirectoryVisibility visibility = visibility();
    var history = queries.yearbook(id, visibility).stream().sorted(NEWEST_LAST.reversed()).toList();
    var byOwner =
        IntStream.range(0, history.size())
            .mapToObj(index -> new Term(index, history.get(index)))
            .collect(Collectors.groupingBy(term -> term.roster().group().superGroup().id()));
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

  @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
  public List<Person> people() {
    DirectoryVisibility visibility = visibility();
    return people(queries.people(visibility), queries.current(visibility));
  }

  static List<Person> people(List<PublicProfile> people, List<GroupRoster> groups) {
    Map<UUID, List<SuperGroupSummary>> current = currentGroupsByUser(groups);
    return people.stream()
        .sorted(Comparator.comparing(user -> user.nick().toLowerCase(Locale.ROOT)))
        .map(user -> new Person(user, current.getOrDefault(user.id(), List.of())))
        .toList();
  }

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

  public record Membership(GroupSummary group, RosterEntry member) {}

  public record Mate(PublicProfile user, GroupSummary group) {}

  public record History(List<Membership> memberships, List<Mate> mates) {}

  public History history(UUID userId) {
    return history(userId, queries.history(userId, visibility()));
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

  public record HolderRow(
      SuperGroupSummary superGroup, GroupSummary latest, List<Holder> holders) {}

  public record Holder(PublicProfile user, GroupSummary group) {}

  @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
  public List<HolderRow> holders(UUID postId) {
    return holders(
        postId, queries.holders(postId, visibility()), queries.newestGroupsWhereHeld(postId));
  }

  static List<HolderRow> holders(
      UUID postId, List<GroupRoster> matches, Map<UUID, GroupSummary> newest) {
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
                newest.getOrDefault(
                    superGroupGroups.getFirst().group().superGroup().id(),
                    superGroupGroups.getFirst().group()),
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
