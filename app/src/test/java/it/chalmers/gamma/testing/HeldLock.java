package it.chalmers.gamma.testing;

import java.sql.Connection;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import javax.sql.DataSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;

/**
 * A second, open transaction that holds a lock Gamma will wait for. Get one with {@link
 * GammaTest#hold}, start the call in the background, wait until it is stuck, change what it is
 * about to find, and commit.
 */
public final class HeldLock implements AutoCloseable {

  private final Connection connection;
  private final JdbcTemplate db;
  private final JdbcTemplate observer;

  HeldLock(DataSource source, String sql, Object... parameters) {
    try {
      this.connection = source.getConnection();
      this.connection.setAutoCommit(false);
    } catch (SQLException error) {
      throw new IllegalStateException(error);
    }
    this.db = new JdbcTemplate(new SingleConnectionDataSource(this.connection, true));
    this.observer = new JdbcTemplate(source);
    this.db.queryForList(sql, parameters);
  }

  /** The connection that holds the lock. */
  public JdbcTemplate db() {
    return this.db;
  }

  /** Returns when someone is waiting for a lock. */
  public HeldLock awaitWaiter() throws InterruptedException {
    return awaitWaiters(1);
  }

  public HeldLock awaitWaiters(int count) throws InterruptedException {
    var deadline = Instant.now().plus(Duration.ofSeconds(20));
    while (this.observer.queryForObject(
            "SELECT count(DISTINCT pid) FROM pg_locks WHERE NOT granted", Integer.class)
        < count) {
      if (Instant.now().isAfter(deadline)) {
        throw new AssertionError("Nobody waited for the lock");
      }
      Thread.sleep(5);
    }
    return this;
  }

  public void commit() throws SQLException {
    this.connection.commit();
  }

  @Override
  public void close() throws SQLException {
    this.connection.rollback();
    this.connection.setAutoCommit(true);
    this.connection.close();
  }
}
