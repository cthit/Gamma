package it.chalmers.gamma.groups;

import static it.chalmers.gamma.platform.db.JdbcRows.requireUpdated;
import static it.chalmers.gamma.platform.db.JdbcRows.uuid;

import it.chalmers.gamma.groups.AlumniLinks.Decision;
import it.chalmers.gamma.groups.AlumniLinks.Entry;
import it.chalmers.gamma.groups.AlumniLinks.Group;
import it.chalmers.gamma.groups.AlumniLinks.Linked;
import it.chalmers.gamma.groups.AlumniLinks.Review;
import it.chalmers.gamma.groups.AlumniLinks.Separate;
import it.chalmers.gamma.groups.AlumniLinks.Status;
import it.chalmers.gamma.groups.AlumniLinks.Suggestion;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
public class JdbcAlumniLinks implements AlumniLinks.Store {
  private final JdbcTemplate db;

  public JdbcAlumniLinks(JdbcTemplate db) {
    this.db = db;
  }

  @Override
  public List<Entry> list() {
    return db.query(
        """
        SELECT a.super_group_id AS alumni_id, a.pretty_name AS alumni_name, a.version,
               c.super_group_id AS current_id, c.pretty_name AS current_name, c.version AS current_version,
               s.terms, s.first_year, s.last_year, s.names, a.dismissed_alumni_of = s.current_id AS dismissed
        FROM g_super_group a
        LEFT JOIN g_alumni_suggestion s ON s.alumni_id = a.super_group_id
        LEFT JOIN g_super_group c ON c.super_group_id = coalesce(a.alumni_of, s.current_id)
        WHERE lower(a.super_group_type_name) = 'alumni'
        ORDER BY lower(a.pretty_name),a.super_group_id
        """,
        (row, n) ->
            new Entry(
                new Group(
                    new SuperGroupId(uuid(row, "alumni_id")),
                    row.getString("alumni_name"),
                    row.getInt("version")),
                status(row)));
  }

  private static Status status(ResultSet row) throws SQLException {
    var id = uuid(row, "current_id");
    if (id == null) return new Separate();
    var current =
        new Group(
            new SuperGroupId(id), row.getString("current_name"), row.getInt("current_version"));
    int terms = row.getInt("terms");
    if (terms == 0) return new Linked(current);
    return new Suggestion(
        current,
        terms,
        row.getInt("first_year"),
        row.getInt("last_year"),
        List.of((String[]) row.getArray("names").getArray()),
        row.getBoolean("dismissed"));
  }

  @Override
  @Transactional
  public void review(Review review) {
    boolean connect = review.decision() == Decision.CONNECT;
    SuperGroupWrites.serialize(db);
    requireUpdated(
        db.update(
            """
            UPDATE g_super_group a
            SET alumni_of = CASE WHEN ? THEN s.current_id END,
                dismissed_alumni_of = CASE WHEN ? THEN s.current_id END,
                version = coalesce(a.version, 0) + 1, updated_at = clock_timestamp()
            FROM g_alumni_suggestion s
            JOIN g_super_group c ON c.active_super_group_id = s.current_id
            WHERE a.super_group_id = s.alumni_id AND a.alumni_of IS NULL
              AND s.alumni_id = ? AND coalesce(a.version, 0) = ?
              AND s.current_id = ? AND coalesce(c.version, 0) = ?
            """,
            connect,
            !connect,
            review.alumni().value(),
            review.version(),
            review.current().value(),
            review.currentVersion()));
  }
}
