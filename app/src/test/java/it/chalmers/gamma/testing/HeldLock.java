package it.chalmers.gamma.testing;

import java.sql.Connection;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import java.util.concurrent.locks.LockSupport;
import java.util.function.Consumer;
import javax.sql.DataSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;

public final class HeldLock implements AutoCloseable {

  private final Connection connection;
  private final JdbcTemplate db;
  private final JdbcTemplate observer;
  private int queued;

  HeldLock(DataSource source, Consumer<JdbcTemplate> work) {
    try {
      this.connection = source.getConnection();
      this.connection.setAutoCommit(false);
    } catch (SQLException error) {
      throw new IllegalStateException(error);
    }
    this.db = new JdbcTemplate(new SingleConnectionDataSource(this.connection, true));
    this.observer = new JdbcTemplate(source);
    try {
      work.accept(this.db);
    } catch (RuntimeException wrong) {
      close();
      throw wrong;
    }
  }

  public <T> T during(Callable<T> call, Consumer<JdbcTemplate> change) {
    try (this) {
      var running = next(call);
      change.accept(this.db);
      commit();
      return running.answer();
    }
  }

  public void during(Runnable call, Consumer<JdbcTemplate> change) {
    during(Executors.callable(call), change);
  }

  public <T> T during(Callable<T> call) {
    return during(call, unchanged -> {});
  }

  public void during(Runnable call) {
    during(call, unchanged -> {});
  }

  @SafeVarargs
  public final <T> List<Background<T>> inOrder(Callable<? extends T>... calls) {
    try (this) {
      var running = new ArrayList<Background<T>>();
      for (Callable<? extends T> call : calls) running.add(next(call));
      commit();
      running.forEach(Background::await);
      return running;
    }
  }

  public List<Background<Object>> inOrder(Runnable... calls) {
    return inOrder(Arrays.stream(calls).map(Executors::callable).toArray(Callable[]::new));
  }

  public <T> Background<T> next(Callable<? extends T> call) {
    Background<T> running = Background.start(call);
    this.queued++;
    awaitWaiters(this.queued, running);
    return running;
  }

  public Background<Object> next(Runnable call) {
    return next(Executors.callable(call));
  }

  public JdbcTemplate db() {
    return this.db;
  }

  public HeldLock awaitWaiter() {
    return awaitWaiters(1);
  }

  public HeldLock awaitWaiters(int count) {
    return awaitWaiters(count, null);
  }

  private HeldLock awaitWaiters(int count, Background<?> last) {
    var deadline = Instant.now().plus(Duration.ofSeconds(20));
    while (waiting() < count) {
      if (last != null && last.isDone()) {
        throw new AssertionError("The call did not wait for the lock, but answered " + last);
      }
      if (Instant.now().isAfter(deadline)) {
        throw new AssertionError("Fewer than " + count + " waited for a lock");
      }
      LockSupport.parkNanos(2_000_000);
    }
    return this;
  }

  private int waiting() {
    return this.observer.queryForObject(
        "SELECT count(DISTINCT pid) FROM pg_locks WHERE NOT granted", Integer.class);
  }

  public void commit() {
    try {
      this.connection.commit();
    } catch (SQLException error) {
      throw new IllegalStateException(error);
    }
  }

  @Override
  public void close() {
    try {
      this.connection.rollback();
      this.connection.setAutoCommit(true);
      this.connection.close();
    } catch (SQLException error) {
      throw new IllegalStateException(error);
    }
  }
}
