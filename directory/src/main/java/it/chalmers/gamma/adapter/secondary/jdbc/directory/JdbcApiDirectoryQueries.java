package it.chalmers.gamma.adapter.secondary.jdbc.directory;

import static it.chalmers.gamma.adapter.secondary.jdbc.JdbcRows.*;
import static it.chalmers.gamma.adapter.secondary.jdbc.directory.DirectoryRows.*;

import it.chalmers.gamma.adapter.secondary.jdbc.user.PublicProfileRows;
import it.chalmers.gamma.app.apikey.domain.ApiKeyId;
import it.chalmers.gamma.app.directory.ApiDirectoryQueries;
import it.chalmers.gamma.app.directory.GroupSummary;
import it.chalmers.gamma.app.directory.PostSummary;
import it.chalmers.gamma.app.directory.RosterEntry;
import it.chalmers.gamma.app.user.DirectoryVisibility;
import it.chalmers.gamma.app.user.PublicProfile;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Repository
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
public class JdbcApiDirectoryQueries implements ApiDirectoryQueries {
  private static final boolean SHOW_LOCKED = DirectoryVisibility.PUBLIC.includesLockedAccounts();

  private static final String ACTIVE_CTE = "WITH active_groups AS (" + ACTIVE_GROUP_IDS + ") ";

  private static final String SUPER_VIEW_COLUMNS = SUPER_GROUP + ", s.alumni_of ";

  private static final String GROUP_VIEW_COLUMNS =
      HEADER + ", (ag.group_id IS NOT NULL) AS is_active ";

  private static final String GROUP_VIEW_FROM =
      GROUPS + " LEFT JOIN active_groups ag ON ag.group_id = g.group_id ";

  private final JdbcTemplate db;

  public JdbcApiDirectoryQueries(JdbcTemplate db) {
    this.db = db;
  }

  @Override
  public List<PublicProfile> users(Integer acceptanceYear) {
    var sql =
        new StringBuilder(
            "SELECT "
                + PublicProfileRows.PERSON
                + " FROM g_public_profile u WHERE "
                + PublicProfileRows.visible("u"));
    var params = new ArrayList<Object>();
    params.add(SHOW_LOCKED);
    if (acceptanceYear != null) {
      sql.append(" AND u.acceptance_year = ?");
      params.add(acceptanceYear);
    }
    sql.append(" ORDER BY u.nick, u.user_id");
    return db.query(sql.toString(), PublicProfileRows::profile, params.toArray());
  }

  @Override
  public Optional<PublicProfile> user(UUID id) {
    return one(
        db,
        "SELECT "
            + PublicProfileRows.PERSON
            + " FROM g_public_profile u WHERE "
            + PublicProfileRows.visible("u")
            + " AND u.user_id = ?",
        PublicProfileRows::profile,
        SHOW_LOCKED,
        id);
  }

  @Override
  public Optional<List<Membership>> userGroups(UUID userId, ApiKeyId key, Boolean active) {
    return loadUserGroups(userId, key, active);
  }

  @Override
  public Optional<List<Membership>> userGroupsUnfiltered(UUID userId, Boolean active) {
    return loadUserGroups(userId, null, active);
  }

  private Optional<List<Membership>> loadUserGroups(UUID userId, ApiKeyId key, Boolean active) {
    if (!exists(
        db,
        "SELECT 1 FROM g_public_profile u WHERE u.user_id = ? AND "
            + PublicProfileRows.visible("u"),
        userId,
        SHOW_LOCKED)) {
      return Optional.empty();
    }
    var sql =
        new StringBuilder(
            ACTIVE_CTE
                + "SELECT "
                + GROUP_VIEW_COLUMNS
                + ", m.unofficial_post_name, p.post_id, p.version AS post_version, "
                + "p.email_prefix, p.post_order, pt.sv AS post_sv, pt.en AS post_en "
                + GROUP_VIEW_FROM
                + "JOIN g_membership m ON m.group_id = g.group_id "
                + "JOIN g_post p ON p.post_id = m.post_id "
                + "JOIN g_text pt ON pt.text_id = p.post_name "
                + "WHERE m.user_id = ?");
    var params = new ArrayList<Object>();
    params.add(userId);
    if (key != null) {
      sql.append(" AND s.super_group_type_name IN ").append(ALLOWED_TYPES);
      params.add(key.value());
    }
    appendActiveFilter(sql, active);
    sql.append(" ORDER BY ").append(NEWEST_ORDER).append(", p.post_order");
    return Optional.of(
        db.query(
            sql.toString(),
            (r, n) ->
                new Membership(
                    header(r),
                    r.getBoolean("is_active"),
                    post(r, r.getString("email_prefix")),
                    r.getString("unofficial_post_name")),
            params.toArray()));
  }

  @Override
  public List<String> superGroupTypes(ApiKeyId key) {
    return db.queryForList(
        "SELECT super_group_type_name FROM g_key_directory_super_group_type "
            + "WHERE api_key_id = ? ORDER BY super_group_type_name",
        String.class,
        key.value());
  }

  @Override
  public List<SuperGroupView> superGroups(ApiKeyId key, String type) {
    var sql =
        new StringBuilder(
            "SELECT "
                + SUPER_VIEW_COLUMNS
                + " FROM "
                + SUPER_FROM
                + " WHERE s.super_group_type_name IN "
                + ALLOWED_TYPES);
    var params = new ArrayList<Object>();
    params.add(key.value());
    if (type != null && !type.isBlank()) {
      sql.append(" AND s.super_group_type_name = ?");
      params.add(type);
    }
    sql.append(" ORDER BY s.pretty_name, s.super_group_id");
    return db.query(sql.toString(), JdbcApiDirectoryQueries::superGroupView, params.toArray());
  }

  @Override
  public Optional<SuperGroupView> superGroup(ApiKeyId key, UUID id) {
    return one(
        db,
        "SELECT "
            + SUPER_VIEW_COLUMNS
            + " FROM "
            + SUPER_FROM
            + " WHERE s.super_group_id = ? AND s.super_group_type_name IN "
            + ALLOWED_TYPES,
        JdbcApiDirectoryQueries::superGroupView,
        id,
        key.value());
  }

  @Override
  public List<GroupView> groups(ApiKeyId key, UUID superGroupId, String type, Boolean active) {
    var sql =
        new StringBuilder(
            ACTIVE_CTE
                + "SELECT "
                + GROUP_VIEW_COLUMNS
                + GROUP_VIEW_FROM
                + "WHERE s.super_group_type_name IN "
                + ALLOWED_TYPES);
    var params = new ArrayList<Object>();
    params.add(key.value());
    if (superGroupId != null) {
      sql.append(" AND s.super_group_id = ?");
      params.add(superGroupId);
    }
    if (type != null && !type.isBlank()) {
      sql.append(" AND s.super_group_type_name = ?");
      params.add(type);
    }
    appendActiveFilter(sql, active);
    sql.append(" ORDER BY s.pretty_name, ").append(NEWEST_ORDER);
    return db.query(
        sql.toString(),
        (r, n) -> new GroupView(header(r), r.getBoolean("is_active")),
        params.toArray());
  }

  @Override
  public Optional<GroupView> group(ApiKeyId key, UUID id) {
    return one(
        db,
        ACTIVE_CTE
            + "SELECT "
            + GROUP_VIEW_COLUMNS
            + GROUP_VIEW_FROM
            + "WHERE g.group_id = ? AND s.super_group_type_name IN "
            + ALLOWED_TYPES,
        (r, n) -> new GroupView(header(r), r.getBoolean("is_active")),
        id,
        key.value());
  }

  @Override
  public Optional<List<RosterEntry>> groupMembers(ApiKeyId key, UUID groupId) {
    if (!exists(
        db,
        "SELECT 1 FROM g_group g JOIN g_super_group s USING (super_group_id) "
            + "WHERE g.group_id = ? AND s.super_group_type_name IN "
            + ALLOWED_TYPES,
        groupId,
        key.value())) {
      return Optional.empty();
    }
    return Optional.of(
        db.query(
            "SELECT "
                + PublicProfileRows.PERSON
                + ", m.unofficial_post_name, p.post_id, p.version AS post_version, "
                + "p.email_prefix, p.post_order, pt.sv AS post_sv, pt.en AS post_en "
                + "FROM g_membership m "
                + "JOIN g_public_profile u ON u.user_id = m.user_id AND "
                + PublicProfileRows.visible("u")
                + " JOIN g_post p ON p.post_id = m.post_id "
                + "JOIN g_text pt ON pt.text_id = p.post_name "
                + "WHERE m.group_id = ? "
                + "ORDER BY p.post_order, u.cid, u.user_id",
            (r, n) ->
                new RosterEntry(
                    PublicProfileRows.profile(r, 0),
                    post(r, r.getString("email_prefix")),
                    r.getString("unofficial_post_name")),
            SHOW_LOCKED,
            groupId));
  }

  @Override
  public Optional<List<SuperGroupMemberView>> superGroupMembers(
      ApiKeyId key, UUID superGroupId, Boolean active) {
    if (!exists(
        db,
        "SELECT 1 FROM g_super_group s WHERE s.super_group_id = ? AND s.super_group_type_name IN "
            + ALLOWED_TYPES,
        superGroupId,
        key.value())) {
      return Optional.empty();
    }
    var sql =
        new StringBuilder(
            ACTIVE_CTE
                + "SELECT "
                + GROUP_VIEW_COLUMNS
                + ", "
                + PublicProfileRows.PERSON
                + ", m.unofficial_post_name, p.post_id, p.version AS post_version, "
                + "p.email_prefix, p.post_order, pt.sv AS post_sv, pt.en AS post_en "
                + GROUP_VIEW_FROM
                + "JOIN g_membership m ON m.group_id = g.group_id "
                + "JOIN g_public_profile u ON u.user_id = m.user_id AND "
                + PublicProfileRows.visible("u")
                + " JOIN g_post p ON p.post_id = m.post_id "
                + "JOIN g_text pt ON pt.text_id = p.post_name "
                + "WHERE s.super_group_id = ?");
    var params = new ArrayList<Object>();
    params.add(SHOW_LOCKED);
    params.add(superGroupId);
    appendActiveFilter(sql, active);
    sql.append(" ORDER BY ").append(NEWEST_ORDER).append(", p.post_order, u.cid, u.user_id");
    return Optional.of(
        db.query(
            sql.toString(),
            (r, n) ->
                new SuperGroupMemberView(
                    header(r),
                    r.getBoolean("is_active"),
                    new RosterEntry(
                        PublicProfileRows.profile(r, 0),
                        post(r, r.getString("email_prefix")),
                        r.getString("unofficial_post_name"))),
            params.toArray()));
  }

  @Override
  public List<SuperGroupTreeView> superGroupTree(ApiKeyId key, String type, Boolean active) {
    var sql =
        new StringBuilder(
            ACTIVE_CTE
                + "SELECT "
                + SUPER_VIEW_COLUMNS
                + ", g.group_id, g.version, g.e_name, g.pretty_name, g.year_start, g.year_end, "
                + "g.created_at, i.avatar_uri, i.banner_uri, "
                + "(ag.group_id IS NOT NULL) AS is_active, "
                + "(i.avatar_uri IS NOT NULL) AS has_avatar, "
                + "(i.banner_uri IS NOT NULL) AS has_banner, "
                + PublicProfileRows.PERSON
                + ", m.unofficial_post_name, p.post_id, p.version AS post_version, "
                + "p.email_prefix, p.post_order, pt.sv AS post_sv, pt.en AS post_en "
                + "FROM "
                + SUPER_FROM
                + "LEFT JOIN g_group g ON g.super_group_id = s.super_group_id ");
    var params = new ArrayList<Object>();
    if (Boolean.TRUE.equals(active)) {
      sql.append("AND g.group_id IN (SELECT group_id FROM active_groups) ");
    } else if (Boolean.FALSE.equals(active)) {
      sql.append("AND g.group_id NOT IN (SELECT group_id FROM active_groups) ");
    }
    sql.append(
        "LEFT JOIN active_groups ag ON ag.group_id = g.group_id "
            + "LEFT JOIN g_group_images_uri i ON i.group_id = g.group_id "
            + "LEFT JOIN g_membership m ON m.group_id = g.group_id "
            + "LEFT JOIN g_public_profile u ON u.user_id = m.user_id AND "
            + PublicProfileRows.visible("u")
            + " LEFT JOIN g_post p ON p.post_id = m.post_id "
            + "LEFT JOIN g_text pt ON pt.text_id = p.post_name "
            + "WHERE s.super_group_type_name IN "
            + ALLOWED_TYPES);
    params.add(SHOW_LOCKED);
    params.add(key.value());
    if (type != null && !type.isBlank()) {
      sql.append(" AND s.super_group_type_name = ?");
      params.add(type);
    }
    sql.append(" ORDER BY s.super_group_type_name, s.pretty_name, s.super_group_id, ")
        .append(NEWEST_ORDER)
        .append(", p.post_order, u.cid, u.user_id");

    var parents = new LinkedHashMap<UUID, TreeParent>();
    db.query(
        sql.toString(),
        (RowCallbackHandler)
            r -> {
              UUID parentId = uuid(r, "super_group_id");
              var parent = parents.get(parentId);
              if (parent == null) {
                parent = new TreeParent(superGroupView(r, 0));
                parents.put(parentId, parent);
              }
              UUID groupId = uuid(r, "group_id");
              if (groupId == null) return;
              parent.hasAvatar |= r.getBoolean("has_avatar");
              parent.hasBanner |= r.getBoolean("has_banner");
              var group = parent.groups.get(groupId);
              if (group == null) {
                group = new TreeGroup(header(r), r.getBoolean("is_active"));
                parent.groups.put(groupId, group);
              }
              if (uuid(r, "user_id") != null) {
                group.members.add(
                    new RosterEntry(
                        PublicProfileRows.profile(r, 0),
                        post(r, r.getString("email_prefix")),
                        r.getString("unofficial_post_name")));
              }
            },
        params.toArray());

    return parents.values().stream().map(TreeParent::view).toList();
  }

  @Override
  public List<PostSummary> posts() {
    return db.query(
        "SELECT p.post_id, p.version AS post_version, pt.sv AS post_sv, pt.en AS post_en, "
            + "p.email_prefix, p.post_order "
            + "FROM g_post p JOIN g_text pt ON pt.text_id = p.post_name "
            + "ORDER BY p.post_order, p.post_id",
        (r, n) -> post(r, r.getString("email_prefix")));
  }

  private static SuperGroupView superGroupView(ResultSet r, int n) throws SQLException {
    return new SuperGroupView(DirectoryRows.superGroup(r, n), uuid(r, "alumni_of"));
  }

  private static void appendActiveFilter(StringBuilder sql, Boolean active) {
    if (Boolean.TRUE.equals(active)) {
      sql.append(" AND ag.group_id IS NOT NULL");
    } else if (Boolean.FALSE.equals(active)) {
      sql.append(" AND ag.group_id IS NULL");
    }
  }

  private static final class TreeParent {
    private final SuperGroupView superGroup;
    private final Map<UUID, TreeGroup> groups = new LinkedHashMap<>();
    private boolean hasAvatar;
    private boolean hasBanner;

    private TreeParent(SuperGroupView superGroup) {
      this.superGroup = superGroup;
    }

    private SuperGroupTreeView view() {
      return new SuperGroupTreeView(
          superGroup, hasAvatar, hasBanner, groups.values().stream().map(TreeGroup::view).toList());
    }
  }

  private static final class TreeGroup {
    private final GroupSummary group;
    private final boolean active;
    private final List<RosterEntry> members = new ArrayList<>();

    private TreeGroup(GroupSummary group, boolean active) {
      this.group = group;
      this.active = active;
    }

    private TreeGroupView view() {
      return new TreeGroupView(group, active, members);
    }
  }
}
