package it.chalmers.gamma.adapter.secondary.jdbc.directory;

import static it.chalmers.gamma.adapter.secondary.jdbc.JdbcRows.*;
import static it.chalmers.gamma.adapter.secondary.jdbc.directory.DirectoryRows.*;

import it.chalmers.gamma.adapter.secondary.jdbc.user.PublicProfileRows;
import it.chalmers.gamma.app.apikey.domain.ApiKeyId;
import it.chalmers.gamma.app.directory.DirectoryQueries;
import it.chalmers.gamma.app.directory.GroupRoster;
import it.chalmers.gamma.app.directory.GroupSummary;
import it.chalmers.gamma.app.directory.MembershipQueries;
import it.chalmers.gamma.app.directory.PostSummary;
import it.chalmers.gamma.app.directory.RosterEntry;
import it.chalmers.gamma.app.directory.SuperGroupSummary;
import it.chalmers.gamma.app.supergroup.domain.SuperGroupId;
import it.chalmers.gamma.app.user.DirectoryVisibility;
import it.chalmers.gamma.app.user.PublicProfile;
import it.chalmers.gamma.app.user.domain.UserId;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Repository
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
public class JdbcDirectoryQueries implements DirectoryQueries, MembershipQueries {
  private final JdbcTemplate db;

  public JdbcDirectoryQueries(JdbcTemplate db) {
    this.db = db;
  }

  private static final String PEOPLE =
      "SELECT "
          + PublicProfileRows.PERSON
          + " FROM g_public_profile u WHERE "
          + PublicProfileRows.visible("u");
  private static final String NEWEST =
      """
      COALESCE(g.year_start,EXTRACT(YEAR FROM g.created_at AT TIME ZONE 'UTC')) DESC,
      g.created_at DESC, g.group_id
      """;
  private static final String ROSTER =
      "SELECT "
          + HEADER
          + ", "
          + PublicProfileRows.PERSON
          + """
          ,m.unofficial_post_name,p.post_id,p.version AS post_version,p.post_order,pt.sv AS post_sv,pt.en AS post_en
          """
          + GROUPS
          + """
          LEFT JOIN g_membership m ON m.group_id=g.group_id
          LEFT JOIN g_public_profile u ON u.user_id=m.user_id AND %s
          LEFT JOIN g_post p ON p.post_id=m.post_id
          LEFT JOIN g_text pt ON pt.text_id=p.post_name
          """
              .formatted(PublicProfileRows.visible("u"));

  @Override
  public List<Membership> memberships(UserId user) {
    return memberships("", user.value());
  }

  @Override
  public List<Membership> membershipsForInfoKey(UserId user, ApiKeyId key) {
    return memberships(
        "AND s.super_group_type_name IN " + ALLOWED_TYPES, user.value(), key.value());
  }

  private List<Membership> memberships(String scope, Object... parameters) {
    return db.query(
        "SELECT "
            + HEADER
            + """
            ,m.unofficial_post_name,p.post_id,p.version AS post_version,p.email_prefix,p.post_order,
            pt.sv AS post_sv,pt.en AS post_en
            """
            + GROUPS
            + """
            JOIN g_membership m ON m.group_id=g.group_id
            JOIN g_post p ON p.post_id=m.post_id
            JOIN g_text pt ON pt.text_id=p.post_name
            WHERE m.user_id=?
            """
            + scope,
        (r, n) ->
            new Membership(
                header(r),
                post(r, r.getString("email_prefix")),
                r.getString("unofficial_post_name")),
        parameters);
  }

  @Override
  public Set<SuperGroupId> superGroupsOf(UserId user) {
    return Set.copyOf(
        db.query(
            """
            SELECT DISTINCT g.super_group_id
            FROM g_membership m JOIN g_group g USING(group_id)
            WHERE m.user_id=?
            """,
            (r, n) -> new SuperGroupId(uuid(r, "super_group_id")),
            user.value()));
  }

  @Override
  public List<PublicProfile> people(DirectoryVisibility visibility) {
    return db.query(PEOPLE, PublicProfileRows::profile, visibility.includesLockedAccounts());
  }

  @Override
  public Optional<PublicProfile> person(UUID id, DirectoryVisibility visibility) {
    return one(
        db,
        PEOPLE + " AND u.user_id=?",
        PublicProfileRows::profile,
        visibility.includesLockedAccounts(),
        id);
  }

  @Override
  public List<SuperGroupSummary> superGroups() {
    return db.query("SELECT " + SUPER_GROUP + " FROM " + SUPER_FROM, DirectoryRows::superGroup);
  }

  @Override
  public Optional<GroupRoster> group(UUID id, DirectoryVisibility visibility) {
    return rosters(" WHERE g.group_id=?", visibility.includesLockedAccounts(), id).stream()
        .findFirst();
  }

  @Override
  public List<GroupRoster> current(DirectoryVisibility visibility) {
    return rosters(
        """
        WHERE g.group_id = ANY(ARRAY(
          SELECT DISTINCT ON (g.super_group_id) g.group_id FROM g_group g
          ORDER BY g.super_group_id, %s
        ))
        """
            .formatted(NEWEST),
        visibility.includesLockedAccounts());
  }

  @Override
  public List<GroupRoster> history(UUID user, DirectoryVisibility visibility) {
    return rosters(
        """
        WHERE g.group_id = ANY(ARRAY(
          SELECT own.group_id FROM g_membership own JOIN g_public_profile person USING(user_id)
          WHERE own.user_id=? AND %s
        ))
        """
            .formatted(PublicProfileRows.visible("person")),
        visibility.includesLockedAccounts(),
        user,
        visibility.includesLockedAccounts());
  }

  @Override
  public List<GroupRoster> holders(UUID post, DirectoryVisibility visibility) {
    return rosters(" WHERE m.post_id=?", visibility.includesLockedAccounts(), post);
  }

  @Override
  public Map<UUID, GroupSummary> newestGroupsWhereHeld(UUID post) {
    var newest = new HashMap<UUID, GroupSummary>();
    db.query(
        "SELECT DISTINCT ON (g.super_group_id) "
            + HEADER
            + GROUPS
            + """
            WHERE g.super_group_id IN (
              SELECT held.super_group_id FROM g_membership m JOIN g_group held USING(group_id)
              WHERE m.post_id=?
            )
            ORDER BY g.super_group_id,
            """
            + NEWEST,
        (RowCallbackHandler)
            r -> {
              var group = header(r);
              newest.put(group.superGroup().id(), group);
            },
        post);
    return newest;
  }

  @Override
  public List<GroupRoster> yearbook(UUID superGroup, DirectoryVisibility visibility) {
    return rosters(
        " WHERE g.super_group_id=? OR s.alumni_of=?",
        visibility.includesLockedAccounts(),
        superGroup,
        superGroup);
  }

  @Override
  public List<SuperGroupSummary> related(UUID superGroup) {
    return db.query(
        "SELECT "
            + SUPER_GROUP
            + " FROM "
            + SUPER_FROM
            + """
            WHERE s.alumni_of=? OR s.super_group_id=(SELECT alumni_of FROM g_super_group WHERE super_group_id=?)
            ORDER BY s.pretty_name
            """,
        DirectoryRows::superGroup,
        superGroup,
        superGroup);
  }

  private record Roster(GroupSummary group, List<RosterEntry> members) {
    GroupRoster view() {
      return new GroupRoster(group, members);
    }
  }

  private List<GroupRoster> rosters(String filter, Object... args) {
    Map<UUID, Roster> rows = new LinkedHashMap<>();
    db.query(
        ROSTER + filter + " ORDER BY " + NEWEST + ",p.post_order",
        (RowCallbackHandler)
            r -> {
              var id = uuid(r, "group_id");
              if (!rows.containsKey(id)) rows.put(id, new Roster(header(r), new ArrayList<>()));
              if (uuid(r, "user_id") != null) {
                var post = post(r, null);
                rows.get(id)
                    .members()
                    .add(
                        new RosterEntry(
                            PublicProfileRows.profile(r, 0),
                            post,
                            r.getString("unofficial_post_name")));
              }
            },
        args);
    return rows.values().stream().map(Roster::view).toList();
  }

  @Override
  public SearchIndex search(DirectoryVisibility visibility) {
    var groups = db.query("SELECT " + HEADER + GROUPS + " ORDER BY " + NEWEST, (r, n) -> header(r));
    var assignments = new HashMap<UUID, List<Assignment>>();
    db.query(
        """
        SELECT m.group_id,m.user_id,m.post_id,m.unofficial_post_name
        FROM g_membership m JOIN g_public_profile u ON u.user_id=m.user_id JOIN g_post p ON p.post_id=m.post_id
        WHERE %s ORDER BY p.post_order
        """
            .formatted(PublicProfileRows.visible("u")),
        (RowCallbackHandler)
            r ->
                assignments
                    .computeIfAbsent(uuid(r, "group_id"), id -> new ArrayList<>())
                    .add(
                        new Assignment(
                            uuid(r, "user_id"),
                            uuid(r, "post_id"),
                            r.getString("unofficial_post_name"))),
        visibility.includesLockedAccounts());
    var posts =
        db.query(
            """
            SELECT p.post_id,p.version,pt.sv,pt.en,p.post_order,CASE WHEN ? THEN p.email_prefix END AS prefix
            FROM g_post p JOIN g_text pt ON pt.text_id=p.post_name ORDER BY p.post_order
            """,
            (r, n) ->
                new PostSummary(
                    uuid(r, "post_id"),
                    r.getInt("version"),
                    r.getString("sv"),
                    r.getString("en"),
                    r.getString("prefix"),
                    r.getInt("post_order")),
            visibility.includesPostEmail());
    return new SearchIndex(
        people(visibility),
        superGroups(),
        groups.stream()
            .map(g -> new SearchGroup(g, List.copyOf(assignments.getOrDefault(g.id(), List.of()))))
            .toList(),
        posts);
  }
}
