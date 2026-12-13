package it.chalmers.gamma.adapter.secondary.jdbc;

import static org.junit.jupiter.api.Assertions.*;

import it.chalmers.gamma.adapter.secondary.jdbc.outbox.NotificationOutbox;
import it.chalmers.gamma.adapter.secondary.jdbc.secret.MasterSecret;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

class NotificationOutboxTest extends PostgresTest {

  @Override
  protected void configure() {
    context.registerBean(MasterSecret.class, () -> new MasterSecret(new byte[MasterSecret.BYTES]));
    context.register(NotificationOutbox.class);
  }

  @Test
  void replacingAChallengeCancelsItsOldClaimOnlyWhenTheReplacementCommits() {
    var outbox = context.getBean(NotificationOutbox.class);
    var tx = new TransactionTemplate(context.getBean(JdbcTransactionManager.class));
    var key = UUID.randomUUID();
    var original = UUID.randomUUID();
    var replacement = UUID.randomUUID();
    var lifetime = Duration.ofMinutes(10);
    outbox.replace(key, original, "first", lifetime);
    var old = outbox.claim(original).orElseThrow();
    tx.executeWithoutResult(status -> {
      outbox.replace(key, replacement, "second", lifetime);
      assertFalse(outbox.isCurrent(old));
      status.setRollbackOnly();
    });
    assertTrue(outbox.isCurrent(old));
    assertTrue(outbox.claim(replacement).isEmpty());
    outbox.replace(key, replacement, "second", lifetime);
    assertFalse(outbox.isCurrent(old));
    outbox.retry(old);
    outbox.acknowledge(old);
    var current = outbox.next().orElseThrow();
    assertEquals(replacement, current.id());
    assertEquals(1, current.attempt());
    assertEquals("second", outbox.payload(current));
    assertTrue(outbox.isCurrent(current));
    outbox.acknowledge(current);
    assertFalse(outbox.isCurrent(current));
    assertTrue(outbox.next().isEmpty());
  }

  @Test
  void queuingTheSameDeliveryAgainNeitherRestartsNorRepeatsIt() {
    var outbox = context.getBean(NotificationOutbox.class);
    var key = UUID.randomUUID();
    var id = UUID.randomUUID();
    var lifetime = Duration.ofMinutes(10);
    outbox.replace(key, id, "code", lifetime);
    var claimed = outbox.claim(id).orElseThrow();

    outbox.replace(key, id, "code", lifetime);

    assertTrue(outbox.isCurrent(claimed));
    assertTrue(outbox.next().isEmpty());
    outbox.acknowledge(claimed);
    outbox.replace(key, id, "code", lifetime);
    assertTrue(outbox.next().isEmpty());
    var later = UUID.randomUUID();
    outbox.replace(key, later, "next", lifetime);
    assertEquals("next", outbox.payload(outbox.claim(later).orElseThrow()));
  }

  @Test
  void theSameDeliveryQueuedFromSeveralRequestsAtOnceIsQueuedOnce() throws Exception {
    var outbox = context.getBean(NotificationOutbox.class);
    var lifetime = Duration.ofMinutes(10);
    try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
      for (int round = 0; round < 40; round++) {
        var key = UUID.randomUUID();
        var id = UUID.randomUUID();
        var start = new CountDownLatch(1);
        Callable<Void> queue =
            () -> {
              start.await();
              outbox.replace(key, id, "code", lifetime);
              return null;
            };
        var requests = List.of(pool.submit(queue), pool.submit(queue), pool.submit(queue));
        start.countDown();
        for (var request : requests) request.get(5, TimeUnit.SECONDS);
        assertEquals("code", outbox.payload(outbox.claim(id).orElseThrow()));
      }
    }
    assertEquals(
        40, db.queryForObject("SELECT count(*) FROM g_notification_outbox", Integer.class));
  }

  @Test
  void aCancelledChallengeIsNeitherDeliveredNorRetriedAndCanBeIssuedAgain() {
    var outbox = context.getBean(NotificationOutbox.class);
    var key = UUID.randomUUID();
    var other = UUID.randomUUID();
    var revoked = UUID.randomUUID();
    var lifetime = Duration.ofMinutes(10);
    outbox.replace(key, revoked, "revoked", lifetime);
    outbox.replace(other, UUID.randomUUID(), "unrelated", lifetime);
    var claimed = outbox.claim(revoked).orElseThrow();

    outbox.cancel(key);

    assertFalse(outbox.isCurrent(claimed));
    outbox.retry(claimed);
    assertEquals("unrelated", outbox.payload(outbox.next().orElseThrow()));
    assertTrue(outbox.next().isEmpty());
    var reissued = UUID.randomUUID();
    outbox.replace(key, reissued, "current", lifetime);
    assertEquals("current", outbox.payload(outbox.claim(reissued).orElseThrow()));
  }

  @Test
  void onlyOneWorkerCanClaimAndAStaleWorkerCannotAcknowledgeARetry() throws Exception {
    var outbox = context.getBean(NotificationOutbox.class);
    var id = UUID.randomUUID();
    outbox.enqueue(id, "retry", Duration.ofMinutes(5));
    try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
      var start = new CountDownLatch(1);
      Callable<Optional<NotificationOutbox.Claim>> take =
          () -> {
            start.await();
            return outbox.next();
          };
      var a = pool.submit(take);
      var b = pool.submit(take);
      start.countDown();
      var attempts = List.of(a.get(5, TimeUnit.SECONDS), b.get(5, TimeUnit.SECONDS));
      assertEquals(1, attempts.stream().filter(Optional::isPresent).count());
      var first = attempts.stream().flatMap(Optional::stream).findFirst().orElseThrow();
      outbox.retry(first);
      assertTrue(outbox.next().isEmpty());
      db.update("UPDATE g_notification_outbox SET retry_after=now()");
      var second = outbox.claim(id).orElseThrow();
      assertEquals(2, second.attempt());
      outbox.acknowledge(first);
      db.update("UPDATE g_notification_outbox SET retry_after=now()");
      assertEquals(3, outbox.next().orElseThrow().attempt());
      db.update("UPDATE g_notification_outbox SET retry_after=now(),expires_at=now()");
      assertTrue(outbox.next().isEmpty());
      assertEquals(1, outbox.expire());
    }
  }
}
