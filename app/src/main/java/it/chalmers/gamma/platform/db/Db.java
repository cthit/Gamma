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

@Component
public class Db {

  private final JdbcTemplate jdbc;

  public Db(JdbcTemplate jdbc) {
    this.jdbc = jdbc;
  }

  public <T> List<T> list(String sql, Function<Row, T> read, Object... arguments) {
    return this.jdbc.query(sql, mapper(read), values(arguments));
  }

  public <T> Optional<T> find(String sql, Function<Row, T> read, Object... arguments) {
    var rows = list(sql, read, arguments);
    if (rows.size() > 1) throw new IllegalStateException("More than one row: " + sql);
    return rows.isEmpty() ? Optional.empty() : Optional.ofNullable(rows.getFirst());
  }

  public <T> T get(String sql, Function<Row, T> read, Object... arguments) {
    var rows = list(sql, read, arguments);
    if (rows.size() != 1) throw new IllegalStateException(rows.size() + " rows: " + sql);
    return rows.getFirst();
  }

  public boolean exists(String sql, Object... arguments) {
    return get("SELECT EXISTS (" + sql + ") AS found", row -> row.is("found"), arguments);
  }

  public int lockReferences(String orderedRows, Collection<? extends Id<?>> ids) {
    if (ids.isEmpty()) return 0;
    return get(
        "SELECT count(*) AS locked FROM (" + orderedRows + " FOR KEY SHARE) refs",
        row -> row.number("locked"),
        ids);
  }

  public int update(String sql, Object... arguments) {
    return this.jdbc.update(sql, values(arguments));
  }

  public void updateOne(String sql, Object... arguments) {
    if (update(sql, arguments) != 1) throw Refusal.changed();
  }

  public void lock(Lock lock) {
    lock.registerInOrder(Lock.Mode.EXCLUSIVE);
    this.jdbc.query("SELECT pg_advisory_xact_lock(?)", row -> {}, (long) lock.number());
  }

  public void lockShared(Lock lock) {
    lock.registerInOrder(Lock.Mode.SHARED);
    this.jdbc.query("SELECT pg_advisory_xact_lock_shared(?)", row -> {}, (long) lock.number());
  }

  public void lock(Lock lock, String key) {
    lock.registerInOrder(Lock.Mode.EXCLUSIVE);
    this.jdbc.query("SELECT pg_advisory_xact_lock(?, hashtext(?))", row -> {}, lock.number(), key);
  }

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

  private static SqlParameterValue postgresArrayLiteral(Collection<?> many) {
    return new SqlParameterValue(
        Types.OTHER,
        many.stream()
            .map(element -> String.valueOf(value(element)))
            .map(text -> '"' + text.replace("\\", "\\\\").replace("\"", "\\\"") + '"')
            .collect(Collectors.joining(",", "{", "}")));
  }
}
