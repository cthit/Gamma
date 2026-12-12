package it.chalmers.gamma.adapter.secondary.jdbc.directory;

import static it.chalmers.gamma.adapter.secondary.jdbc.JdbcRows.*;

import it.chalmers.gamma.adapter.secondary.jdbc.user.PublicProfileRows;
import it.chalmers.gamma.app.directory.DirectoryQueries;
import it.chalmers.gamma.app.group.GroupFacade.GroupDTO;
import it.chalmers.gamma.app.group.GroupFacade.GroupMemberDTO;
import it.chalmers.gamma.app.group.GroupFacade.GroupWithMembersDTO;
import it.chalmers.gamma.app.group.domain.GroupYears;
import it.chalmers.gamma.app.image.domain.ImageUri;
import it.chalmers.gamma.app.post.PostFacade.PostDTO;
import it.chalmers.gamma.app.supergroup.SuperGroupFacade.SuperGroupDTO;
import it.chalmers.gamma.app.user.PublicProfile;
import java.sql.*;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
@Transactional(readOnly = true)
public class JdbcDirectoryQueries implements DirectoryQueries {
  private final JdbcTemplate db;

  public JdbcDirectoryQueries(JdbcTemplate db) {
    this.db = db;
  }

  private static final String PEOPLE =
      "SELECT "
          + PublicProfileRows.PERSON
          + """
          FROM g_user u LEFT JOIN g_user_avatar_uri a USING(user_id)
          WHERE (NOT u.locked OR ?)
          """;
  private static final String SUPER_GROUP =
      """
      s.super_group_id,s.version AS super_version,s.e_name AS super_name,s.pretty_name AS super_pretty,
      s.super_group_type_name,st.sv AS super_sv,st.en AS super_en
      """;
  private static final String SUPER_FROM =
      " g_super_group s JOIN g_text st ON st.text_id=s.description ";
  private static final String HEADER =
      """
      g.group_id,g.version,g.e_name,g.pretty_name,g.year_start,g.year_end,g.created_at,
      i.avatar_uri,i.banner_uri,
      """
          + SUPER_GROUP;
  private static final String GROUPS =
      """
      FROM g_group g
      JOIN (%s) ON s.super_group_id=g.super_group_id
      LEFT JOIN g_group_images_uri i ON i.group_id=g.group_id
      """
          .formatted(SUPER_FROM);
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
          LEFT JOIN g_user u ON u.user_id=m.user_id AND (NOT u.locked OR ?)
          LEFT JOIN g_user_avatar_uri a ON a.user_id=u.user_id
          LEFT JOIN g_post p ON p.post_id=m.post_id
          LEFT JOIN g_text pt ON pt.text_id=p.post_name
          """;

  @Override
  public List<PublicProfile> people(boolean admin) {
    return db.query(PEOPLE, PublicProfileRows::profile, admin);
  }

  @Override
  public Optional<PublicProfile> person(UUID id, boolean admin) {
    return one(db, PEOPLE + " AND u.user_id=?", PublicProfileRows::profile, admin, id);
  }

  @Override
  public List<SuperGroupDTO> superGroups() {
    return db.query(
        "SELECT " + SUPER_GROUP + " FROM " + SUPER_FROM, JdbcDirectoryQueries::superGroup);
  }

  @Override
  public Optional<GroupWithMembersDTO> group(UUID id, boolean admin) {
    return rosters(" WHERE g.group_id=?", admin, id).stream().findFirst();
  }

  @Override
  public List<GroupWithMembersDTO> current(boolean admin) {
    return rosters(
        " WHERE g.group_id IN (SELECT DISTINCT ON (g.super_group_id) g.group_id FROM g_group g ORDER BY g.super_group_id,"
            + NEWEST
            + ")",
        admin);
  }

  @Override
  public List<GroupWithMembersDTO> history(UUID user, boolean admin) {
    return rosters(
        """
        WHERE EXISTS (SELECT 1 FROM g_membership own JOIN g_user person USING(user_id)
                       WHERE own.group_id=g.group_id AND own.user_id=? AND (NOT person.locked OR ?))
        """,
        admin,
        user,
        admin);
  }

  @Override
  public List<GroupWithMembersDTO> holders(UUID post, boolean admin) {
    return rosters(" WHERE m.post_id=?", admin, post);
  }

  @Override
  public List<GroupWithMembersDTO> yearbook(UUID superGroup, boolean admin) {
    return rosters(" WHERE g.super_group_id=?", admin, superGroup);
  }

  private record Roster(GroupDTO group, List<GroupMemberDTO> members) {
    GroupWithMembersDTO view() {
      return new GroupWithMembersDTO(
          group.id(),
          group.version(),
          group.name(),
          group.prettyName(),
          group.baseName(),
          group.yearStart(),
          group.yearEnd(),
          group.years(),
          List.copyOf(members),
          group.superGroup(),
          group.createdAt(),
          group.avatarVersion(),
          group.bannerVersion());
    }
  }

  private List<GroupWithMembersDTO> rosters(String filter, Object... args) {
    Map<UUID, Roster> rows = new LinkedHashMap<>();
    db.query(
        ROSTER + filter + " ORDER BY " + NEWEST + ",p.post_order",
        (RowCallbackHandler)
            r -> {
              var id = uuid(r, "group_id");
              if (!rows.containsKey(id)) rows.put(id, new Roster(header(r), new ArrayList<>()));
              if (uuid(r, "user_id") != null) {
                var post =
                    new PostDTO(
                        uuid(r, "post_id"),
                        r.getInt("post_version"),
                        r.getString("post_sv"),
                        r.getString("post_en"),
                        null,
                        r.getInt("post_order"));
                rows.get(id)
                    .members()
                    .add(
                        new GroupMemberDTO(
                            PublicProfileRows.profile(r, 0),
                            post,
                            r.getString("unofficial_post_name")));
              }
            },
        args);
    return rows.values().stream().map(Roster::view).toList();
  }

  @Override
  public SearchIndex search(boolean admin) {
    var groups = db.query("SELECT " + HEADER + GROUPS + " ORDER BY " + NEWEST, (r, n) -> header(r));
    var assignments = new HashMap<UUID, List<Assignment>>();
    db.query(
        """
        SELECT m.group_id,m.user_id,m.post_id,m.unofficial_post_name
        FROM g_membership m JOIN g_user u ON u.user_id=m.user_id JOIN g_post p ON p.post_id=m.post_id
        WHERE NOT u.locked OR ? ORDER BY p.post_order
        """,
        (RowCallbackHandler)
            r ->
                assignments
                    .computeIfAbsent(uuid(r, "group_id"), id -> new ArrayList<>())
                    .add(
                        new Assignment(
                            uuid(r, "user_id"),
                            uuid(r, "post_id"),
                            r.getString("unofficial_post_name"))),
        admin);
    var posts =
        db.query(
            """
            SELECT p.post_id,p.version,pt.sv,pt.en,p.post_order,CASE WHEN ? THEN p.email_prefix END AS prefix
            FROM g_post p JOIN g_text pt ON pt.text_id=p.post_name ORDER BY p.post_order
            """,
            (r, n) ->
                new PostDTO(
                    uuid(r, "post_id"),
                    r.getInt("version"),
                    r.getString("sv"),
                    r.getString("en"),
                    r.getString("prefix"),
                    r.getInt("post_order")),
            admin);
    return new SearchIndex(
        people(admin),
        superGroups(),
        groups.stream()
            .map(g -> new SearchGroup(g, List.copyOf(assignments.getOrDefault(g.id(), List.of()))))
            .toList(),
        posts);
  }

  private static SuperGroupDTO superGroup(ResultSet r, int row) throws SQLException {
    return new SuperGroupDTO(
        uuid(r, "super_group_id"),
        r.getInt("super_version"),
        r.getString("super_name"),
        r.getString("super_pretty"),
        r.getString("super_group_type_name"),
        r.getString("super_sv"),
        r.getString("super_en"));
  }

  private static GroupDTO header(ResultSet r) throws SQLException {
    var start = r.getObject("year_start", Integer.class);
    var end = r.getObject("year_end", Integer.class);
    var years = GroupYears.of(start, end);
    String base = r.getString("pretty_name");
    return new GroupDTO(
        uuid(r, "group_id"),
        r.getString("e_name"),
        GroupYears.displayName(base, years),
        base,
        start,
        end,
        years.map(GroupYears::label).orElse(null),
        superGroup(r, 0),
        r.getInt("version"),
        instant(r, "created_at"),
        Optional.ofNullable(r.getString("avatar_uri"))
            .map(ImageUri::new)
            .orElseGet(ImageUri::defaultGroupAvatar)
            .version(),
        Optional.ofNullable(r.getString("banner_uri"))
            .map(ImageUri::new)
            .orElseGet(ImageUri::defaultGroupBanner)
            .version());
  }
}
