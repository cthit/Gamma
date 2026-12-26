package it.chalmers.gamma.testing;

import org.springframework.jdbc.core.JdbcTemplate;

public final class BrokenTable implements AutoCloseable {

  private final JdbcTemplate db;

  BrokenTable(JdbcTemplate db, String statement) {
    this.db = db;
    db.execute(
        """
        CREATE FUNCTION broken() RETURNS trigger LANGUAGE plpgsql
        AS 'BEGIN RAISE EXCEPTION ''broken by a test''; END'
        """);
    db.execute("CREATE TRIGGER broken BEFORE " + statement + " EXECUTE FUNCTION broken()");
  }

  @Override
  public void close() {
    this.db.execute("DROP FUNCTION broken CASCADE");
  }
}
