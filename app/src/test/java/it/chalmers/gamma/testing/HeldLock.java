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
  private int queued;

  HeldLock(DataSource source, Consumer<JdbcTemplate> work) {
    try {
      this.connection = source.getConnection();
      this.connection.setAutoCommit(false);
    } catch (SQLException error) {
      throw new IllegalStateException(error);
    }
    this.db = new JdbcTemplate(new SingleConnectionDataSource(this.connection, true));
    try {
      work.accept(this.db);
    } catch (RuntimeException | Error failure) {
      close();
      throw failure;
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
    return runInOrder(List.of(calls));
  }

  public List<Background<Object>> inOrder(Runnable... calls) {
    return runInOrder(Arrays.stream(calls).map(Executors::callable).toList());
  }

  private <T> List<Background<T>> runInOrder(List<? extends Callable<? extends T>> calls) {
    try (this) {
      var running = new ArrayList<Background<T>>();
      for (Callable<? extends T> call : calls) running.add(next(call));
      commit();
      running.forEach(Background::await);
      return running;
    }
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

  public void awaitWaiter(Background<?> call) {
    awaitWaiters(1, call);
  }

  private void awaitWaiters(int count, Background<?> last) {
    var deadline = Instant.now().plus(Duration.ofSeconds(20));
    while (waitingForThisTransaction() < count) {
      if (last.isDone()) {
        throw new AssertionError("The call did not wait for the lock, but answered " + last);
      }
      if (Instant.now().isAfter(deadline)) {
        throw new AssertionError("Fewer than " + count + " waited for a lock");
      }
      LockSupport.parkNanos(2_000_000);
    }
  }

  private int waitingForThisTransaction() {
    return this.db.queryForObject(
        """
        WITH RECURSIVE blocked(pid) AS (
          SELECT pg_backend_pid()
          UNION
          SELECT waiter.pid FROM pg_locks waiter
          JOIN blocked ON blocked.pid = ANY(pg_blocking_pids(waiter.pid))
          WHERE NOT waiter.granted
        )
        SELECT count(*) FROM blocked WHERE pid <> pg_backend_pid()
        """,
        Integer.class);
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
    try (var held = this.connection) {
      held.rollback();
      held.setAutoCommit(true);
    } catch (SQLException error) {
      throw new IllegalStateException(error);
    }
  }
}
