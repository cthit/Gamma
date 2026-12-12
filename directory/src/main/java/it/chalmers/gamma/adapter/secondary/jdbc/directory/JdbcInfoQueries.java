package it.chalmers.gamma.adapter.secondary.jdbc.directory;

import static it.chalmers.gamma.adapter.secondary.jdbc.JdbcRows.uuid;
import static it.chalmers.gamma.adapter.secondary.jdbc.directory.DirectoryRows.*;

import it.chalmers.gamma.adapter.secondary.jdbc.user.PublicProfileRows;
import it.chalmers.gamma.app.apikey.domain.ApiKeyId;
import it.chalmers.gamma.app.directory.InfoQueries;
import it.chalmers.gamma.app.directory.RosterEntry;
import it.chalmers.gamma.app.directory.SuperGroupSummary;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
@Transactional(readOnly = true)
public class JdbcInfoQueries implements InfoQueries {
  private static final String ROSTERS =
      """
      SELECT t.super_group_type_name AS kind, %s, %s,
             i.banner_uri IS NOT NULL AS banner, i.avatar_uri IS NOT NULL AS avatar,
             m.unofficial_post_name,p.post_id,p.version AS post_version,p.email_prefix,p.post_order,
             pt.sv AS post_sv,pt.en AS post_en
      FROM g_super_group_type t
      LEFT JOIN (%s) ON s.super_group_type_name=t.super_group_type_name
      LEFT JOIN g_group g ON g.super_group_id=s.super_group_id
      LEFT JOIN g_group_images_uri i ON i.group_id=g.group_id
      LEFT JOIN g_membership m ON m.group_id=g.group_id
      LEFT JOIN g_user u ON u.user_id=m.user_id AND (NOT u.locked OR ?)
      LEFT JOIN g_user_avatar_uri a ON a.user_id=u.user_id
      LEFT JOIN g_post p ON p.post_id=m.post_id
      LEFT JOIN g_text pt ON pt.text_id=p.post_name
      """
          .formatted(SUPER_GROUP, PublicProfileRows.PERSON, SUPER_FROM);
  private static final String ALLOWED_TYPES =
      """
      WHERE EXISTS (
        SELECT 1 FROM g_api_key k
        JOIN g_api_key_settings a ON a.api_key_id=k.api_key_id
        JOIN g_api_key_to_super_group_type permitted ON permitted.settings_id=a.settings_id
        WHERE k.key_type='INFO' AND k.api_key_id=? AND permitted.super_group_type_name=t.super_group_type_name
      )
      """;
  private static final String ORDER = " ORDER BY kind,s.e_name,p.post_order,u.cid,g.group_id";
  private final JdbcTemplate db;

  public JdbcInfoQueries(JdbcTemplate db) {
    this.db = db;
  }

  @Override
  public List<GroupType> forAdmin() {
    return groups(ROSTERS + ORDER, true);
  }

  @Override
  public List<GroupType> forInfoKey(ApiKeyId key) {
    return groups(ROSTERS + ALLOWED_TYPES + ORDER, false, key.value());
  }

  private List<GroupType> groups(String sql, Object... parameters) {
    var types = new LinkedHashMap<String, Map<UUID, Roster>>();
    db.query(
        sql,
        (RowCallbackHandler)
            r -> {
              var groups =
                  types.computeIfAbsent(r.getString("kind"), ignored -> new LinkedHashMap<>());
              var parent = uuid(r, "super_group_id");
              if (parent == null) return;
              var roster = groups.get(parent);
              if (roster == null) {
                roster = new Roster(superGroup(r, 0));
                groups.put(parent, roster);
              }
              roster.hasAvatar |= r.getBoolean("avatar");
              roster.hasBanner |= r.getBoolean("banner");
              if (uuid(r, "user_id") != null) {
                roster.members.add(
                    new RosterEntry(
                        PublicProfileRows.profile(r, 0),
                        post(r, r.getString("email_prefix")),
                        r.getString("unofficial_post_name")));
              }
            },
        parameters);
    return types.entrySet().stream()
        .map(t ->
            new GroupType(t.getKey(), t.getValue().values().stream().map(Roster::view).toList()))
        .toList();
  }

  private static final class Roster {
    private final SuperGroupSummary parent;
    private final List<RosterEntry> members = new ArrayList<>();
    private boolean hasAvatar;
    private boolean hasBanner;

    private Roster(SuperGroupSummary parent) {
      this.parent = parent;
    }

    private Membership view() {
      return new Membership(parent, hasBanner, hasAvatar, members);
    }
  }
}
