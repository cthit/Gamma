package it.chalmers.gamma.adapter.secondary.jdbc.directory;

import static it.chalmers.gamma.adapter.secondary.jdbc.JdbcRows.*;

import it.chalmers.gamma.app.directory.GroupSummary;
import it.chalmers.gamma.app.directory.PostSummary;
import it.chalmers.gamma.app.directory.SuperGroupSummary;
import it.chalmers.gamma.app.group.domain.GroupYears;
import it.chalmers.gamma.app.image.domain.ImageUri;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Optional;

final class DirectoryRows {
  private DirectoryRows() {}

  static final String ALLOWED_TYPES =
      """
      (SELECT super_group_type_name FROM g_key_directory_super_group_type WHERE api_key_id=?)
      """;

  static final String NEWEST_ORDER =
      """
      COALESCE(g.year_start,EXTRACT(YEAR FROM g.created_at AT TIME ZONE 'UTC')) DESC,
      g.created_at DESC, g.group_id
      """;

  static final String ACTIVE_GROUP_IDS =
      """
      SELECT DISTINCT ON (ag.super_group_id) ag.group_id
      FROM g_group ag
      JOIN g_super_group asg ON asg.super_group_id=ag.super_group_id
      WHERE lower(asg.super_group_type_name) <> 'alumni'
      ORDER BY ag.super_group_id,
        COALESCE(ag.year_start,EXTRACT(YEAR FROM ag.created_at AT TIME ZONE 'UTC')) DESC,
        ag.created_at DESC, ag.group_id
      """;

  static final String SUPER_GROUP =
      """
      s.super_group_id,s.version AS super_version,s.e_name AS super_name,s.pretty_name AS super_pretty,
      s.super_group_type_name,st.sv AS super_sv,st.en AS super_en
      """;
  static final String SUPER_FROM = " g_super_group s JOIN g_text st ON st.text_id=s.description ";
  static final String HEADER =
      """
      g.group_id,g.version,g.e_name,g.pretty_name,g.year_start,g.year_end,g.created_at,
      i.avatar_uri,i.banner_uri,
      """
          + SUPER_GROUP;
  static final String GROUPS =
      """
      FROM g_group g
      JOIN (%s) ON s.super_group_id=g.super_group_id
      LEFT JOIN g_group_images_uri i ON i.group_id=g.group_id
      """
          .formatted(SUPER_FROM);

  static PostSummary post(ResultSet r, String emailPrefix) throws SQLException {
    return new PostSummary(
        uuid(r, "post_id"),
        r.getInt("post_version"),
        r.getString("post_sv"),
        r.getString("post_en"),
        emailPrefix,
        r.getInt("post_order"));
  }

  static SuperGroupSummary superGroup(ResultSet r, int row) throws SQLException {
    return new SuperGroupSummary(
        uuid(r, "super_group_id"),
        r.getInt("super_version"),
        r.getString("super_name"),
        r.getString("super_pretty"),
        r.getString("super_group_type_name"),
        r.getString("super_sv"),
        r.getString("super_en"));
  }

  static GroupSummary header(ResultSet r) throws SQLException {
    var start = r.getObject("year_start", Integer.class);
    var end = r.getObject("year_end", Integer.class);
    var years = GroupYears.of(start, end);
    String base = r.getString("pretty_name");
    return new GroupSummary(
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
