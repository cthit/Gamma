package it.chalmers.gamma.adapter.secondary.jdbc.accountscaffold;

import static it.chalmers.gamma.adapter.secondary.jdbc.JdbcRows.uuid;

import it.chalmers.gamma.app.accountscaffold.AccountScaffoldQueries;
import it.chalmers.gamma.app.apikey.domain.ApiKeyId;
import it.chalmers.gamma.app.group.domain.GroupYears;
import java.sql.ResultSet;
import java.sql.SQLException;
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
public class JdbcAccountScaffold implements AccountScaffoldQueries {
  private static final String ALLOWED =
      """
      FROM g_api_key k
      JOIN g_api_key_settings a ON a.api_key_id=k.api_key_id
      JOIN g_api_key_to_super_group_type t ON t.settings_id=a.settings_id
      LEFT JOIN g_api_key_account_scaffold_requires_managed managed
        ON managed.settings_id=t.settings_id AND managed.super_group_type_name=t.super_group_type_name
      JOIN g_super_group s ON s.super_group_type_name=t.super_group_type_name
      JOIN g_group g ON g.super_group_id=s.super_group_id
      """;
  private static final String KEY = " WHERE k.api_key_id=? AND k.key_type='ACCOUNT_SCAFFOLD' ";
  private final JdbcTemplate db;

  public JdbcAccountScaffold(JdbcTemplate db) {
    this.db = db;
  }

  @Override
  public List<User> managedUsers(ApiKeyId key) {
    return db.query(
        """
        SELECT DISTINCT u.email,u.cid,u.first_name,u.last_name,u.nick
        """
            + ALLOWED
            + """
            JOIN g_membership m ON m.group_id=g.group_id
            JOIN g_gdpr_trained trained ON trained.user_id=m.user_id
            JOIN g_user u ON u.user_id=m.user_id
            """
            + KEY
            + "AND managed.settings_id IS NOT NULL ORDER BY u.cid",
        (r, n) -> user(r),
        key.value());
  }

  @Override
  public List<SuperGroup> superGroups(ApiKeyId key) {
    var rows = new LinkedHashMap<Parent, Map<Term, List<Assignment>>>();
    db.query(
        """
        SELECT s.super_group_id,g.group_id,s.e_name AS parent,s.pretty_name AS parent_pretty,s.super_group_type_name,
               managed.settings_id IS NOT NULL AS managed,
               g.e_name,g.pretty_name,g.year_start,g.year_end,
               p.post_id,p.email_prefix,pt.sv,pt.en,u.email,u.cid,u.first_name,u.last_name,u.nick
        """
            + ALLOWED
            + """
            LEFT JOIN g_membership m ON m.group_id=g.group_id AND
              (managed.settings_id IS NULL OR EXISTS (SELECT 1 FROM g_gdpr_trained WHERE user_id=m.user_id))
            LEFT JOIN g_post p ON p.post_id=m.post_id
            LEFT JOIN g_text pt ON pt.text_id=p.post_name
            LEFT JOIN g_user u ON u.user_id=m.user_id
            """
            + KEY
            + "ORDER BY s.e_name,g.e_name,p.post_order,u.cid",
        (RowCallbackHandler)
            r -> {
              var parent =
                  new Parent(
                      uuid(r, "super_group_id"),
                      r.getString("parent"),
                      r.getString("parent_pretty"),
                      r.getString("super_group_type_name"),
                      r.getBoolean("managed"));
              var years =
                  GroupYears.of(
                      r.getObject("year_start", Integer.class),
                      r.getObject("year_end", Integer.class));
              var term =
                  new Term(
                      uuid(r, "group_id"),
                      r.getString("e_name"),
                      GroupYears.displayName(r.getString("pretty_name"), years));
              var members =
                  rows.computeIfAbsent(parent, ignored -> new LinkedHashMap<>())
                      .computeIfAbsent(term, ignored -> new ArrayList<>());
              var postId = uuid(r, "post_id");
              if (postId != null) {
                var post =
                    new Post(
                        postId, r.getString("sv"), r.getString("en"), r.getString("email_prefix"));
                members.add(new Assignment(post, user(r)));
              }
            },
        key.value());
    return rows.entrySet().stream().map(row -> row.getKey().view(row.getValue())).toList();
  }

  private static User user(ResultSet r) throws SQLException {
    return new User(
        r.getString("email"),
        r.getString("cid"),
        r.getString("first_name"),
        r.getString("last_name"),
        r.getString("nick"));
  }

  private record Term(UUID id, String name, String prettyName) {}

  private record Parent(UUID id, String name, String prettyName, String type, boolean managed) {
    SuperGroup view(Map<Term, List<Assignment>> terms) {
      var groups =
          terms.entrySet().stream()
              .map(row -> new Group(row.getKey().name(), row.getKey().prettyName(), row.getValue()))
              .toList();
      return new SuperGroup(name, prettyName, type, groups, managed);
    }
  }
}
