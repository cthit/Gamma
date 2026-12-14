package it.chalmers.gamma.adapter.secondary.jdbc;

import static org.junit.jupiter.api.Assertions.*;

import it.chalmers.gamma.adapter.secondary.jdbc.supergroup.JdbcAlumniLinks;
import it.chalmers.gamma.app.common.StaleDomainObjectException;
import it.chalmers.gamma.app.supergroup.AlumniLinks;
import it.chalmers.gamma.app.supergroup.AlumniLinks.Decision;
import it.chalmers.gamma.app.supergroup.AlumniLinks.Review;
import it.chalmers.gamma.app.supergroup.AlumniLinks.Suggestion;
import it.chalmers.gamma.app.supergroup.domain.SuperGroupId;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.postgresql.PostgreSQLContainer;

class AlumniMigrationTest {
  @Test
  void upgradeSuggestsOnlyCompleteHistoriesAndWaitsForAnExplicitDecision() {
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
      var flyway = Flyway.configure().dataSource(source).group(true).load();
      flyway.migrate();
      var reviews = new JdbcAlumniLinks(db);
      assertEquals(
          0,
          db.queryForObject(
              "SELECT count(*) FROM g_super_group WHERE alumni_of IS NOT NULL", Integer.class));
      var proposed =
          reviews.list().stream()
              .filter(entry -> entry.status() instanceof Suggestion)
              .collect(
                  Collectors.toMap(
                      entry -> entry.alumni().id().value(),
                      entry -> ((Suggestion) entry.status()).current().id().value()));
      assertEquals(
          Map.of(didit, digit, older, renamed, emeritus, board, drag, draw, sprit, prit), proposed);
      var diditEntry = entry(reviews, didit);
      var evidence = assertInstanceOf(Suggestion.class, diditEntry.status());
      assertEquals(2, evidence.terms());
      assertEquals(2023, evidence.firstYear());
      assertEquals(2024, evidence.lastYear());
      assertFalse(evidence.dismissed());
      assertEquals(1, version(db, didit));
      assertEquals(1, version(db, empty));
      assertNull(link(db, didit));
      assertInstanceOf(AlumniLinks.Separate.class, entry(reviews, ambiguous).status());
      assertThrows(
          StaleDomainObjectException.class,
          () -> reviews.review(review(ambiguous, board, Decision.CONNECT)));
      assertThrows(
          StaleDomainObjectException.class,
          () -> reviews.review(review(didit, board, Decision.CONNECT)));
      var connect = review(didit, digit, Decision.CONNECT);
      reviews.review(connect);
      assertEquals(digit, link(db, didit));
      assertEquals(2, version(db, digit));
      assertEquals(2, version(db, didit));
      assertInstanceOf(AlumniLinks.Linked.class, entry(reviews, didit).status());
      assertThrows(StaleDomainObjectException.class, () -> reviews.review(connect));
      reviews.review(review(emeritus, board, Decision.CONNECT));
      reviews.review(review(sprit, prit, Decision.CONNECT));
      reviews.review(review(drag, draw, Decision.KEEP_SEPARATE));
      assertNull(link(db, drag));
      assertEquals(1, version(db, draw));
      assertTrue(assertInstanceOf(Suggestion.class, entry(reviews, drag).status()).dismissed());
      assertThrows(
          StaleDomainObjectException.class,
          () -> reviews.review(review(drag, draw, Decision.CONNECT)));
      dated(db, older, "No longer a match");
      assertThrows(
          StaleDomainObjectException.class,
          () -> reviews.review(review(older, renamed, Decision.CONNECT)));
      assertNull(link(db, older));
      assertEquals(
          didit,
          db.queryForObject(
              "SELECT super_group_id FROM g_group WHERE group_id=?", UUID.class, term));

      assertThrows(DataIntegrityViolationException.class, () -> link(db, digit, board));
      assertThrows(DataIntegrityViolationException.class, () -> link(db, didit, didit));
      assertThrows(DataIntegrityViolationException.class, () -> link(db, didit, emeritus));
      assertThrows(DataIntegrityViolationException.class, () -> link(db, didit, UUID.randomUUID()));
      link(db, didit, null);
      assertEquals(3, version(db, digit));
      assertEquals(0, flyway.migrate().migrationsExecuted);
      assertEquals(board, link(db, emeritus));
      assertNull(link(db, drag));
      assertTrue(assertInstanceOf(Suggestion.class, entry(reviews, drag).status()).dismissed());
      reviews.review(
          new Review(new SuperGroupId(drag), 2, new SuperGroupId(draw), 1, Decision.CONNECT));
      assertEquals(draw, link(db, drag));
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

  private static AlumniLinks.Entry entry(JdbcAlumniLinks links, UUID id) {
    return links.list().stream()
        .filter(entry -> entry.alumni().id().value().equals(id))
        .findFirst()
        .orElseThrow();
  }

  private static Review review(UUID alumni, UUID current, Decision decision) {
    return new Review(new SuperGroupId(alumni), 1, new SuperGroupId(current), 1, decision);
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
