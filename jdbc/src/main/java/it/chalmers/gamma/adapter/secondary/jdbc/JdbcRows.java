package it.chalmers.gamma.adapter.secondary.jdbc;

import it.chalmers.gamma.app.common.StaleDomainObjectException;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.postgresql.util.PSQLException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.support.DataAccessUtils;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

public final class JdbcRows {
  private JdbcRows() {}

  public static <T> Optional<T> one(
      JdbcTemplate db, String sql, RowMapper<T> mapper, Object... params) {
    return DataAccessUtils.optionalResult(db.query(sql, mapper, params));
  }

  public static boolean exists(JdbcTemplate db, String sql, Object... params) {
    return Boolean.TRUE.equals(
        db.queryForObject("SELECT EXISTS (" + sql + ")", Boolean.class, params));
  }

  public static UUID uuid(ResultSet row, String name) throws SQLException {
    return row.getObject(name, UUID.class);
  }

  public static Instant instant(ResultSet row, String name) throws SQLException {
    var value = row.getTimestamp(name);
    return value == null ? null : value.toInstant();
  }

  public static Timestamp timestamp(Instant time) {
    return Timestamp.from(time);
  }

  public static boolean violates(DataIntegrityViolationException error, String constraint) {
    return error.getMostSpecificCause() instanceof PSQLException pg
        && pg.getServerErrorMessage() != null
        && constraint.equals(pg.getServerErrorMessage().getConstraint());
  }

  public static void requireUpdated(int affected) {
    if (affected != 1) throw new StaleDomainObjectException();
  }

  public static boolean isNew(Optional<Integer> stored, int expected) {
    if (stored.orElse(0) != expected) throw new StaleDomainObjectException();
    return stored.isEmpty();
  }
}
