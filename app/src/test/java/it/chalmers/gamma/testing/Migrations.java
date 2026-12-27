package it.chalmers.gamma.testing;

import org.flywaydb.core.Flyway;
import org.springframework.jdbc.core.JdbcTemplate;

public final class Migrations {

  private Migrations() {}

  public static JdbcTemplate databaseAt(int version) {
    var db = Servers.emptyDatabase();
    migrateTo(db, version);
    return db;
  }

  public static void migrateTo(JdbcTemplate db, int version) {
    Flyway.configure()
        .dataSource(db.getDataSource())
        .target(Integer.toString(version))
        .load()
        .migrate();
  }

  public static Flyway flyway(JdbcTemplate db) {
    return Flyway.configure().dataSource(db.getDataSource()).group(true).load();
  }
}
