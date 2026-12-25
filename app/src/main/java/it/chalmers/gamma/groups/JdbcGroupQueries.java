package it.chalmers.gamma.groups;

import static it.chalmers.gamma.groups.DirectoryRows.*;
import static it.chalmers.gamma.platform.db.JdbcRows.*;

import it.chalmers.gamma.people.Name;
import it.chalmers.gamma.platform.db.JdbcRows;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Repository
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
public class JdbcGroupQueries implements GroupQueries {
  private final JdbcTemplate db;

  public JdbcGroupQueries(JdbcTemplate db) {
    this.db = db;
  }

  @Override
  public boolean exists(GroupId id) {
    return JdbcRows.exists(db, "SELECT 1 FROM g_group WHERE group_id=?", id.value());
  }

  @Override
  public Optional<GroupId> named(Name name) {
    return one(
        db,
        "SELECT group_id FROM g_group WHERE e_name=?",
        (r, n) -> new GroupId(uuid(r, "group_id")),
        name.value());
  }

  @Override
  public List<GroupSummary> groups() {
    return db.query("SELECT " + HEADER + GROUPS, (r, n) -> header(r));
  }

  @Override
  public List<Term> terms(SuperGroupId parent) {
    return db.query(
        """
        SELECT e_name,pretty_name,year_start,year_end,created_at
        FROM g_group WHERE super_group_id=?
        """,
        (r, n) ->
            new Term(
                r.getString("e_name"),
                r.getString("pretty_name"),
                GroupYears.of(
                    r.getObject("year_start", Integer.class),
                    r.getObject("year_end", Integer.class)),
                instant(r, "created_at")),
        parent.value());
  }
}
