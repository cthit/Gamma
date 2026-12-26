package it.chalmers.gamma.accounts;

import org.springframework.jdbc.core.JdbcTemplate;

/** Until it is closed, one kind of statement on one table fails, as it does when a disk is full. */
final class Broken implements AutoCloseable {

  private final JdbcTemplate db;
  private final String table;

  Broken(JdbcTemplate db, String statement, String table) {
    this.db = db;
    this.table = table;
    db.execute(
        """
        CREATE OR REPLACE FUNCTION broken() RETURNS trigger LANGUAGE plpgsql
        AS 'BEGIN RAISE EXCEPTION ''broken by a test''; END'
        """);
    db.execute(
        "CREATE TRIGGER broken BEFORE %s ON %s FOR EACH STATEMENT EXECUTE FUNCTION broken()"
            .formatted(statement, table));
  }

  @Override
  public void close() {
    this.db.execute("DROP TRIGGER broken ON " + this.table);
    this.db.execute("DROP FUNCTION broken()");
  }
}
