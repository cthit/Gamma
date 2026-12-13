package it.chalmers.gamma.adapter.secondary.jdbc.supergroup;

import org.springframework.jdbc.core.JdbcTemplate;

final class SuperGroupWrites {
  private SuperGroupWrites() {}

  static void serialize(JdbcTemplate db) {
    db.execute("SELECT pg_advisory_xact_lock(7102466)");
  }
}
