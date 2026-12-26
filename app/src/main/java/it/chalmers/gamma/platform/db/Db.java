package it.chalmers.gamma.platform.db;

import it.chalmers.gamma.platform.Id;
import it.chalmers.gamma.platform.Refusal;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.jspecify.annotations.Nullable;
import org.postgresql.util.PSQLException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.SqlParameterValue;
import org.springframework.stereotype.Component;

/**
 * SQL in, rows out.
 *
 * <p>Every {@code ?} is one argument, in order. An argument can be a plain value, an {@link Id}
 * such as a UserId, an enum, an Instant, or a collection of these for {@code = ANY (?)}.
 */
@Component
public class Db {

  private final JdbcTemplate jdbc;

  public Db(JdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  public <T> List<T> list(String sql, Function<Row, T> read, Object... arguments) {
    return this.jdbc.query(sql, mapper(read), values(arguments));
  }

  /** The only row, or empty. More than one row is a mistake in the query. */
  public <T> Optional<T> find(String sql, Function<Row, T> read, Object... arguments) {
    var rows = list(sql, read, arguments);
    if (rows.size() > 1) throw new IllegalStateException("More than one row: " + sql);
    return rows.isEmpty() ? Optional.empty() : Optional.ofNullable(rows.getFirst());
  }

  /** The row that is always there, such as a count. */
  public <T> T get(String sql, Function<Row, T> read, Object... arguments) {
    var rows = list(sql, read, arguments);
    if (rows.size() != 1) throw new IllegalStateException(rows.size() + " rows: " + sql);
    return rows.getFirst();
  }

  public boolean exists(String sql, Object... arguments) {
    return get("SELECT EXISTS (" + sql + ") AS found", row -> row.is("found"), arguments);
  }

  /** The number of rows it changed. */
  public int update(String sql, Object... arguments) {
    return this.jdbc.update(sql, values(arguments));
  }

  /** For a change that names the version the caller saw. No row means that someone was faster. */
  public void updateOne(String sql, Object... arguments) {
    if (update(sql, arguments) != 1) throw Refusal.changed();
  }

  /** Waits for others who hold the lock, and holds it until the transaction ends. */
  public void lock(Lock lock) {
    this.jdbc.query("SELECT pg_advisory_xact_lock(?)", row -> {}, (long) lock.number());
  }

  /** Like {@link #lock(Lock)}, but only waits for others with the same key. */
  public void lock(Lock lock, String key) {
    this.jdbc.query("SELECT pg_advisory_xact_lock(?, hashtext(?))", row -> {}, lock.number(), key);
  }

  /** Whether a statement failed on the constraint with this name in the database. */
  public static boolean violates(DataIntegrityViolationException error, String constraint) {
    return error.getMostSpecificCause() instanceof PSQLException failure
        && failure.getServerErrorMessage() != null
        && constraint.equals(failure.getServerErrorMessage().getConstraint());
  }

  private static <T> RowMapper<T> mapper(Function<Row, T> read) {
    return (row, number) -> read.apply(new Row(row));
  }

  private static @Nullable Object[] values(Object... arguments) {
    var values = new Object[arguments.length];
    for (int i = 0; i < arguments.length; i++) values[i] = value(arguments[i]);
    return values;
  }

  private static @Nullable Object value(@Nullable Object argument) {
    return switch (argument) {
      case null -> null;
      case Id<?> id -> id.value();
      case Enum<?> constant -> constant.name();
      case Instant time -> Timestamp.from(time);
      case Optional<?> optional -> value(optional.orElse(null));
      case Collection<?> many -> postgresArrayLiteral(many);
      default -> argument;
    };
  }

  /** PostgreSQL finds the type of the elements from where the array is used. */
  private static SqlParameterValue postgresArrayLiteral(Collection<?> many) {
    return new SqlParameterValue(
        Types.OTHER,
        many.stream()
            .map(element -> String.valueOf(value(element)))
            .map(text -> '"' + text.replace("\\", "\\\\").replace("\"", "\\\"") + '"')
            .collect(Collectors.joining(",", "{", "}")));
  }
}
