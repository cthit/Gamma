package it.chalmers.gamma.groups;

import static java.util.Comparator.comparing;
import static java.util.function.Function.identity;
import static java.util.stream.Collectors.toUnmodifiableMap;

import it.chalmers.gamma.access.Caller;
import it.chalmers.gamma.access.UserId;
import it.chalmers.gamma.people.PublicProfile;
import it.chalmers.gamma.platform.db.Db;
import it.chalmers.gamma.platform.db.Row;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Stream;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;

/**
 * People and the groups they are or were in, as members see them.
 *
 * <p>Only administrators see locked accounts. Everything here leaves them out for others, also from
 * the groups they were in. Groups always come with the newest first.
 */
@Service
public class Yearbook {
  /** The first argument is whether to include locked accounts. */
  private static final String PEOPLE =
      "SELECT "
          + PublicProfile.COLUMNS
          + " FROM g_public_profile u WHERE "
          + PublicProfile.VISIBLE
          + " ";

  /** A row for each member, and one without a member for a group where the caller sees nobody. */
  private static final String ROSTERS =
      "SELECT "
          + GroupSummary.COLUMNS
          + ","
          + PublicProfile.COLUMNS
          + ","
          + Post.COLUMNS
          + ",m.unofficial_post_name FROM "
          + GroupSummary.TABLES
          + """
          LEFT JOIN g_membership m ON m.group_id=g.group_id
          LEFT JOIN g_public_profile u ON u.user_id=m.user_id AND %s
          LEFT JOIN g_post p ON p.post_id=m.post_id
          LEFT JOIN g_text pt ON pt.text_id=p.post_name
          """
              .formatted(PublicProfile.VISIBLE);

  private static final String NEWEST_OF_EACH_SUPER_GROUP =
      """
      g.group_id = ANY(ARRAY(
        SELECT DISTINCT ON (g.super_group_id) g.group_id FROM g_group g
        ORDER BY g.super_group_id,
      """
          + GroupSummary.NEWEST_FIRST
          + "))";

  private final Db db;

  Yearbook(Db db) {
    this.db = db;
  }

  /** Everyone, in no particular order. */
  public List<PublicProfile> profiles() {
    return this.db.list(PEOPLE, PublicProfile::read, Caller.isAdmin());
  }

  Optional<GroupRoster> group(GroupId id) {
    return rosters("WHERE g.group_id=?", id).stream().findFirst();
  }

  /** The newest group of each super group. */
  List<GroupRoster> current() {
    return rosters("WHERE " + NEWEST_OF_EACH_SUPER_GROUP);
  }

  /** {@code arguments} are those of {@code where}. */
  private List<GroupRoster> rosters(String where, Object... arguments) {
    var members = new LinkedHashMap<GroupSummary, List<RosterEntry>>();
    var lines =
        this.db.list(
            ROSTERS + where + " ORDER BY " + GroupSummary.NEWEST_FIRST + ",p.post_order",
            RosterLine::read,
            Stream.concat(Stream.of(Caller.isAdmin()), Stream.of(arguments)).toArray());
    for (var line : lines) {
      var roster = members.computeIfAbsent(line.group(), group -> new ArrayList<>());
      if (line.member() != null) roster.add(line.member());
    }
    return members.entrySet().stream()
        .map(roster -> new GroupRoster(roster.getKey(), roster.getValue()))
        .toList();
  }

  /** The member is null if the caller sees nobody in the group. */
  private record RosterLine(GroupSummary group, @Nullable RosterEntry member) {
    static RosterLine read(Row row) {
      boolean hasMember = row.uuid("user_id") != null;
      return new RosterLine(
          GroupSummary.read(row),
          hasMember
              ? new RosterEntry(
                  PublicProfile.read(row), Post.read(row), row.text("unofficial_post_name"))
              : null);
    }
  }

  /** Someone's post in a group, for a page that has the names already. */
  public record Assignment(
      UUID groupId, UUID userId, UUID postId, @Nullable String unofficialPostName) {}

  /** In every group there is or was. In a group they come in the order of the posts. */
  public List<Assignment> assignments() {
    return this.db.list(
        """
        SELECT m.group_id,m.user_id,m.post_id,m.unofficial_post_name
        FROM g_membership m
        JOIN g_public_profile u ON u.user_id=m.user_id
        JOIN g_post p ON p.post_id=m.post_id
        WHERE %s ORDER BY p.post_order
        """
            .formatted(PublicProfile.VISIBLE),
        row ->
            new Assignment(
                row.uuid("group_id"),
                row.uuid("user_id"),
                row.uuid("post_id"),
                row.text("unofficial_post_name")),
        Caller.isAdmin());
  }

  /** {@code currentSuperGroups} are those where they are in the newest group, except alumni. */
  public record Person(PublicProfile user, List<SuperGroupSummary> currentSuperGroups) {}

  /** Everyone, by nick. */
  public List<Person> people() {
    var profiles = profiles();
    var superGroups = currentSuperGroupsByUser();
    return profiles.stream()
        .sorted(comparing(user -> user.nick().toLowerCase(Locale.ROOT)))
        .map(user -> new Person(user, superGroups.getOrDefault(user.id(), List.of())))
        .toList();
  }

  private Map<UUID, List<SuperGroupSummary>> currentSuperGroupsByUser() {
    var superGroups = new HashMap<UUID, List<SuperGroupSummary>>();
    current().stream()
        .filter(roster -> !SuperGroupTypes.isAlumni(roster.group().superGroup().type()))
        .sorted(
            comparing(roster -> roster.group().superGroup().prettyName().toLowerCase(Locale.ROOT)))
        .forEach(roster ->
            roster.members().stream()
                .map(member -> member.user().id())
                .distinct()
                .forEach(user ->
                    superGroups
                        .computeIfAbsent(user, id -> new ArrayList<>())
                        .add(roster.group().superGroup())));
    return superGroups;
  }

  /** {@code mates} are the others in those groups, each named once. */
  public record History(PublicProfile user, List<Membership> memberships, List<Mate> mates) {}

  /** {@code group} is the newest group they were in together. */
  public record Mate(PublicProfile user, GroupSummary group) {}

  /** Empty if there is no such person, or if the caller may not know that there is. */
  public Optional<History> history(UserId person) {
    return this.db
        .find(PEOPLE + "AND u.user_id=?", PublicProfile::read, Caller.isAdmin(), person)
        .map(this::history);
  }

  private History history(PublicProfile person) {
    var memberships = new ArrayList<Membership>();
    var mates = new LinkedHashMap<UUID, Mate>();
    var groups =
        rosters(
            """
            WHERE g.group_id = ANY(ARRAY(SELECT group_id FROM g_membership WHERE user_id=?))
            """,
            person.id());
    for (var roster : groups) {
      for (var member : roster.members()) {
        var user = member.user();
        if (user.id().equals(person.id())) {
          memberships.add(
              new Membership(roster.group(), member.post(), member.unofficialPostName()));
        } else {
          mates.putIfAbsent(user.id(), new Mate(user, roster.group()));
        }
      }
    }
    return new History(person, memberships, List.copyOf(mates.values()));
  }

  /**
   * The groups on the page of a super group.
   *
   * @param alumniOf the super group that its former members come from, if it is one of alumni
   * @param alumni those of its own former members
   */
  record Edition(List<Term> groups, Optional<SuperGroupSummary> alumniOf, List<Archive> alumni) {}

  /** {@code position} is among all groups on the page, also those of the alumni. */
  record Term(int position, GroupRoster roster) {}

  record Archive(SuperGroupSummary owner, List<Term> groups) {}

  Edition edition(SuperGroupId superGroup) {
    var terms = new HashMap<UUID, List<Term>>();
    int position = 0;
    for (var roster : rosters("WHERE ? IN (g.super_group_id,s.alumni_of)", superGroup)) {
      terms
          .computeIfAbsent(roster.group().superGroup().id(), id -> new ArrayList<>())
          .add(new Term(position++, roster));
    }
    var alumniOf = Optional.<SuperGroupSummary>empty();
    var alumni = new ArrayList<Archive>();
    for (var linked : linkedTo(superGroup)) {
      if (SuperGroupTypes.isAlumni(linked.type())) {
        alumni.add(new Archive(linked, terms.getOrDefault(linked.id(), List.of())));
      } else {
        alumniOf = Optional.of(linked);
      }
    }
    return new Edition(terms.getOrDefault(superGroup.value(), List.of()), alumniOf, alumni);
  }

  /** Its alumni, or the one super group that it has the alumni of. */
  private List<SuperGroupSummary> linkedTo(SuperGroupId superGroup) {
    return this.db.list(
        SuperGroupSummary.SELECT
            + """
            WHERE s.alumni_of=?
               OR s.super_group_id=(SELECT alumni_of FROM g_super_group WHERE super_group_id=?)
            ORDER BY s.pretty_name
            """,
        SuperGroupSummary::read,
        superGroup,
        superGroup);
  }

  /**
   * Those who have or had a post in the groups of one super group.
   *
   * @param newest its newest group, also if nobody has the post there
   */
  record PostHolders(GroupSummary newest, List<Holder> holders) {}

  record Holder(PublicProfile user, GroupSummary group) {}

  List<PostHolders> holders(PostId post) {
    var holders = new LinkedHashMap<UUID, List<Holder>>();
    for (var roster : rosters("WHERE m.post_id=?", post)) {
      var ofSuperGroup =
          holders.computeIfAbsent(roster.group().superGroup().id(), id -> new ArrayList<>());
      for (var member : roster.members()) {
        ofSuperGroup.add(new Holder(member.user(), roster.group()));
      }
    }
    var newest = newestGroups(holders.keySet());
    return holders.entrySet().stream()
        .filter(superGroup -> !superGroup.getValue().isEmpty())
        .map(superGroup -> new PostHolders(newest.get(superGroup.getKey()), superGroup.getValue()))
        .toList();
  }

  /** By the id of the super group. */
  private Map<UUID, GroupSummary> newestGroups(Set<UUID> superGroups) {
    return this.db
        .list(
            GroupSummary.SELECT
                + " WHERE g.super_group_id = ANY (?) AND "
                + NEWEST_OF_EACH_SUPER_GROUP,
            GroupSummary::read,
            superGroups)
        .stream()
        .collect(toUnmodifiableMap(group -> group.superGroup().id(), identity()));
  }
}
