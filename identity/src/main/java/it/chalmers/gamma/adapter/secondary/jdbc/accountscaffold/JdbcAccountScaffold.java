package it.chalmers.gamma.adapter.secondary.jdbc.accountscaffold;

import static it.chalmers.gamma.adapter.secondary.jdbc.JdbcRows.uuid;

import it.chalmers.gamma.app.accountscaffold.AccountScaffoldQueries;
import it.chalmers.gamma.app.apikey.domain.ApiKeyId;
import it.chalmers.gamma.app.directory.GroupSummary;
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
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Repository
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
public class JdbcAccountScaffold implements AccountScaffoldQueries {
  private static final String ALLOWED =
      """
      FROM g_key_provision_super_group_type k JOIN g_directory_term g USING (super_group_type_name)
      """;
  private static final String KEY = " WHERE k.api_key_id=? ";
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
            JOIN g_directory_assignment m ON m.group_id=g.group_id
            JOIN g_gdpr_trained trained ON trained.user_id=m.user_id
            JOIN g_user u ON u.user_id=m.user_id
            """
            + KEY
            + "AND k.managed ORDER BY u.cid",
        (r, n) -> user(r),
        key.value());
  }

  @Override
  public List<ProvisionUser> provisionUsers(ApiKeyId key) {
    return db.query(
        """
        SELECT DISTINCT u.user_id,u.cid,u.email,u.first_name,u.last_name,u.nick,u.locked
        """
            + ALLOWED
            + """
            JOIN g_directory_assignment m ON m.group_id=g.group_id
            JOIN g_gdpr_trained trained ON trained.user_id=m.user_id
            JOIN g_user u ON u.user_id=m.user_id
            """
            + KEY
            + "AND k.managed ORDER BY u.cid",
        (r, n) ->
            new ProvisionUser(
                uuid(r, "user_id"),
                r.getString("cid"),
                r.getString("email"),
                r.getString("first_name"),
                r.getString("last_name"),
                r.getString("nick"),
                r.getBoolean("locked")),
        key.value());
  }

  @Override
  public List<SuperGroup> superGroups(ApiKeyId key) {
    var rows = new LinkedHashMap<Parent, Map<Term, List<Assignment>>>();
    db.query(
        """
        SELECT g.super_group_id,g.group_id,g.parent,g.parent_pretty,g.super_group_type_name,k.managed,
               g.e_name,g.pretty_name,g.year_start,g.year_end,
               m.post_id,m.email_prefix,m.sv,m.en,u.email,u.cid,u.first_name,u.last_name,u.nick
        """
            + ALLOWED
            + """
            LEFT JOIN g_directory_assignment m ON m.group_id=g.group_id AND
              (NOT k.managed OR EXISTS (SELECT 1 FROM g_gdpr_trained WHERE user_id=m.user_id))
            LEFT JOIN g_user u ON u.user_id=m.user_id
            """
            + KEY
            + "ORDER BY g.parent,g.e_name,m.post_order,u.cid",
        (RowCallbackHandler)
            r -> {
              var parent =
                  new Parent(
                      uuid(r, "super_group_id"),
                      r.getString("parent"),
                      r.getString("parent_pretty"),
                      r.getString("super_group_type_name"),
                      r.getBoolean("managed"));
              var term =
                  new Term(
                      uuid(r, "group_id"),
                      r.getString("e_name"),
                      GroupSummary.displayName(
                          r.getString("pretty_name"),
                          r.getObject("year_start", Integer.class),
                          r.getObject("year_end", Integer.class)));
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
