package it.chalmers.gamma.platform.db;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.dao.InvalidDataAccessResourceUsageException;

/** One row of an answer, read by the names of its columns. */
public final class Row {

  private final ResultSet row;

  Row(ResultSet row) {
    this.row = row;
  }

  /** For queries that do not use {@link Db} yet. */
  public static Row of(ResultSet row) {
    return new Row(row);
  }

  public UUID uuid(String column) {
    return read(() -> this.row.getObject(column, UUID.class));
  }

  public String text(String column) {
    return read(() -> this.row.getString(column));
  }

  /** 0 if there is none. */
  public int number(String column) {
    return read(() -> this.row.getInt(column));
  }

  /** 0 if there is none. */
  public long big(String column) {
    return read(() -> this.row.getLong(column));
  }

  public @Nullable Integer numberOrNull(String column) {
    return read(() -> this.row.getObject(column, Integer.class));
  }

  /** False if there is none. */
  public boolean is(String column) {
    return read(() -> this.row.getBoolean(column));
  }

  public Instant time(String column) {
    return read(() -> {
      var time = this.row.getTimestamp(column);
      return time == null ? null : time.toInstant();
    });
  }

  public <E extends Enum<E>> E one(Class<E> of, String column) {
    String name = text(column);
    return name == null ? null : Enum.valueOf(of, name);
  }

  public byte[] bytes(String column) {
    return read(() -> this.row.getBytes(column));
  }

  /** The elements of an array of text. */
  public List<String> texts(String column) {
    return read(() -> {
      var array = this.row.getArray(column);
      return array == null ? List.of() : List.of((String[]) array.getArray());
    });
  }

  private interface Read<T> {
    T from() throws SQLException;
  }

  private static <T> T read(Read<T> read) {
    try {
      return read.from();
    } catch (SQLException wrongColumn) {
      throw new InvalidDataAccessResourceUsageException(
          "A row could not be read as expected", wrongColumn);
    }
  }
}
