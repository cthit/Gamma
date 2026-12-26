package it.chalmers.gamma.groups;

import static it.chalmers.gamma.groups.DirectoryRows.*;
import static it.chalmers.gamma.platform.db.JdbcRows.*;

import java.util.List;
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
