package it.chalmers.gamma.adapter.secondary.jdbc;

import static org.junit.jupiter.api.Assertions.*;

import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.postgresql.PostgreSQLContainer;

class AlumniMigrationTest {
  @Test
  void upgradeLinksOnlyUnambiguousHistoriesOnceAndPreservesOriginalTerms() {
    try (var postgres = new PostgreSQLContainer("postgres:16")) {
      postgres.start();
      var source =
          new DriverManagerDataSource(
              postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
      Flyway.configure().dataSource(source).target("17").load().migrate();
      var db = new JdbcTemplate(source);
      db.update(
          """
          INSERT INTO g_super_group_type(super_group_type_name,created_at)
          VALUES ('committee',now()),('board',now()),('society',now()),('alumni',now())
          """);
      var digit = parent(db, "digit", "digIT", "committee");
      var board = parent(db, "styrit", "styrIT", "board");
      var draw = parent(db, "drawit", "DrawIT", "society");
      var prit = parent(db, "prit", "P.R.I.T.", "committee");
      var didit = parent(db, "didit", "didIT", "alumni");
      var emeritus = parent(db, "emeritus", "EmerITus", "alumni");
      var drag = parent(db, "dragit", "DragIT", "alumni");
      var sprit = parent(db, "sprit", "S.P.R.I.T.", "alumni");

      var term = term(db, didit, "digIT 2024");
      term(db, didit, "DIGIT 23");
      term(db, emeritus, "styrIT 23/24");
      term(db, drag, "DrawIT 23");
      term(db, sprit, "P.R.I.T. 23");
      term(db, digit, "digIT 2025");

      var ambiguous = parent(db, "ambiguous", "Ambiguous", "alumni");
      parent(db, "one", "Common", "committee");
      parent(db, "two", "Common", "society");
      term(db, ambiguous, "Common 2024");
      var mixed = parent(db, "mixed", "Mixed", "alumni");
      term(db, mixed, "styrIT 2023");
      term(db, mixed, "digIT 2024");
      var unknown = parent(db, "unknown", "Unknown", "alumni");
      term(db, unknown, "No match 2022");
      term(db, unknown, "digIT 2023");
      var undated = parent(db, "undated", "Undated", "alumni");
      term(db, undated, "digIT");
      var empty = parent(db, "empty", "Empty", "alumni");

      Flyway.configure().dataSource(source).target("18").load().migrate();
      var renamed = parent(db, "renamed", "New name", "committee");
      var older = parent(db, "earlier", "Earlier", "alumni");
      var noName = parent(db, "missing", "Blank history", "alumni");
      var onlyBlank = parent(db, "blank", "Unnamed history", "alumni");
      parent(db, "unnamed", "  ", "society");
      dated(db, onlyBlank, "\t ");
      dated(db, renamed, "Former name");
      dated(db, renamed, "FORMER NAME");
      dated(db, older, "\tformer name ");
      dated(db, older, "New name");
      dated(db, noName, "   ");
      dated(db, noName, "   digIT");
      var punctuation = parent(db, "punctuation", "Different punctuation", "alumni");
      dated(db, punctuation, "PRIT");
      var flyway = Flyway.configure().dataSource(source).load();
      flyway.migrate();
      assertEquals(digit, link(db, didit));
      assertEquals(renamed, link(db, older));
      assertNull(link(db, noName));
      assertNull(link(db, onlyBlank));
      assertNull(link(db, punctuation));
      assertEquals(2, version(db, didit));
      assertEquals(1, version(db, empty));
      assertEquals(board, link(db, emeritus));
      assertEquals(draw, link(db, drag));
      assertEquals(prit, link(db, sprit));
      assertNull(link(db, ambiguous));
      assertNull(link(db, mixed));
      assertNull(link(db, unknown));
      assertNull(link(db, undated));
      assertNull(link(db, empty));
      assertNull(link(db, digit));
      assertEquals(
          didit,
          db.queryForObject(
              "SELECT super_group_id FROM g_group WHERE group_id=?", UUID.class, term));

      assertThrows(DataIntegrityViolationException.class, () -> link(db, digit, board));
      assertThrows(DataIntegrityViolationException.class, () -> link(db, didit, didit));
      assertThrows(DataIntegrityViolationException.class, () -> link(db, didit, emeritus));
      assertThrows(DataIntegrityViolationException.class, () -> link(db, didit, UUID.randomUUID()));
      link(db, didit, null);
      assertEquals(0, flyway.migrate().migrationsExecuted);
      assertNull(link(db, didit));
      db.update("DELETE FROM g_super_group WHERE super_group_id=?", board);
      assertNull(link(db, emeritus));
      assertEquals(3, version(db, emeritus));
      db.update(
          "UPDATE g_super_group SET super_group_type_name='alumni' WHERE super_group_id=?", prit);
      assertNull(link(db, sprit));
      assertEquals(3, version(db, sprit));
    }
  }

  private static int version(JdbcTemplate db, UUID id) {
    return db.queryForObject(
        "SELECT version FROM g_super_group WHERE super_group_id=?", Integer.class, id);
  }

  private static void dated(JdbcTemplate db, UUID parent, String pretty) {
    var id = term(db, parent, pretty);
    db.update("UPDATE g_group SET year_start=2000 WHERE group_id=?", id);
  }

  private static UUID parent(JdbcTemplate db, String name, String pretty, String type) {
    var id = UUID.randomUUID();
    db.update(
        """
        INSERT INTO g_super_group(super_group_id,e_name,pretty_name,super_group_type_name,created_at,updated_at,version)
        VALUES(?,?,?,?,now(),now(),1)
        """,
        id,
        name,
        pretty,
        type);
    return id;
  }

  private static UUID term(JdbcTemplate db, UUID parent, String pretty) {
    var id = UUID.randomUUID();
    db.update(
        """
        INSERT INTO g_group(group_id,e_name,pretty_name,super_group_id,created_at,updated_at,version)
        VALUES(?,?,?,?,now(),now(),1)
        """,
        id,
        id.toString(),
        pretty,
        parent);
    return id;
  }

  private static UUID link(JdbcTemplate db, UUID id) {
    return db.queryForObject(
        "SELECT alumni_of FROM g_super_group WHERE super_group_id=?", UUID.class, id);
  }

  private static void link(JdbcTemplate db, UUID id, UUID target) {
    db.update("UPDATE g_super_group SET alumni_of=? WHERE super_group_id=?", target, id);
  }
}
