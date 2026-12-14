package it.chalmers.gamma.adapter.secondary.mail;

import static org.junit.jupiter.api.Assertions.*;

import com.sun.net.httpserver.HttpServer;
import it.chalmers.gamma.adapter.secondary.jdbc.outbox.NotificationOutbox;
import it.chalmers.gamma.adapter.secondary.jdbc.secret.MasterSecret;
import it.chalmers.gamma.app.common.Email;
import it.chalmers.gamma.app.mail.domain.MailPurpose.Challenge;
import it.chalmers.gamma.app.mail.domain.MailPurpose.Flow;
import java.net.InetSocketAddress;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.testcontainers.postgresql.PostgreSQLContainer;
import tools.jackson.databind.json.JsonMapper;

class NotificationDeliveryTest {
  private static final Duration TEN_MINUTES = Duration.ofMinutes(10);

  @Test
  void independentChallengesForOneAddressKeepTheirOwnLatestMessage() {
    try (var postgres = new PostgreSQLContainer("postgres:16")) {
      postgres.start();
      var source =
          new DriverManagerDataSource(
              postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
      Flyway.configure().dataSource(source).group(true).load().migrate();
      var db = new JdbcTemplate(source);
      var secret = new MasterSecret(new byte[MasterSecret.BYTES]);
      var outbox = new NotificationOutbox(db, secret);
      var json = JsonMapper.builder().build();
      var queue =
          new NotificationDelivery(
              outbox, new GotifyMailClient("test-key", "http://localhost:1"), json, secret, "UTC");
      var email = "owner@example.org";
      var first = new Challenge(Flow.SIGN_IN, "session-a");
      assertFalse(first.toString().contains("session-a"));
      new TransactionTemplate(new JdbcTransactionManager(source))
          .executeWithoutResult(status -> {
            queue.sendChallenge(first, email, "login", "obsolete", TEN_MINUTES);
            queue.sendChallenge(
                new Challenge(Flow.SIGN_IN, "session-b"), email, "login", "other", TEN_MINUTES);
            queue.sendChallenge(
                new Challenge(Flow.REGISTRATION, "session-a"),
                email,
                "register",
                "registration",
                TEN_MINUTES);
            queue.sendChallenge(first, email, "login", "latest", TEN_MINUTES);
          });
      var bodies = new java.util.HashSet<String>();
      for (int i = 0; i < 3; i++) {
        var claim = outbox.next().orElseThrow();
        bodies.add(json.readTree(outbox.payload(claim)).get("body").asString());
      }
      assertEquals(Set.of("latest", "other", "registration"), bodies);
      assertTrue(outbox.next().isEmpty());
      var transaction = new TransactionTemplate(new JdbcTransactionManager(source));
      var issued = new Challenge(Flow.SIGN_IN, "session-c", "first");
      assertFalse(issued.toString().contains("first"));
      transaction.executeWithoutResult(
          status -> queue.sendChallenge(issued, email, "login", "code", TEN_MINUTES));
      outbox.acknowledge(outbox.next().orElseThrow());
      transaction.executeWithoutResult(
          status -> queue.sendChallenge(issued, email, "login", "code", TEN_MINUTES));
      assertTrue(outbox.next().isEmpty());
      transaction.executeWithoutResult(status ->
          queue.sendChallenge(
              new Challenge(Flow.SIGN_IN, "session-c", "second"),
              email,
              "login",
              "next",
              TEN_MINUTES));
      assertEquals(
          "next",
          json.readTree(outbox.payload(outbox.next().orElseThrow())).get("body").asString());
      var ending = new Challenge(Flow.REGISTRATION, "session-d");
      String remaining =
          "SELECT extract(epoch FROM max(expires_at)-clock_timestamp()) FROM g_notification_outbox"
              + " WHERE payload IS NOT NULL AND attempts=0";
      transaction.executeWithoutResult(
          status -> queue.sendChallenge(ending, email, "register", "soon", Duration.ofMinutes(3)));
      double brief = db.queryForObject(remaining, Double.class);
      assertTrue(brief > 170 && brief <= 180, () -> "" + brief);
      transaction.executeWithoutResult(
          status -> queue.sendChallenge(ending, email, "register", "long", Duration.ofHours(1)));
      double capped = db.queryForObject(remaining, Double.class);
      assertTrue(capped > 590 && capped <= 600, () -> "" + capped);
      transaction.executeWithoutResult(
          status -> queue.sendChallenge(ending, email, "register", "late", Duration.ofMillis(900)));
      assertTrue(outbox.next().isEmpty());
    }
  }

  @Test
  void aFailedDigestIsRetriedWithTheSameKeyAndAcknowledgedOnlyOnce() throws Exception {
    var keys = new CopyOnWriteArrayList<String>();
    var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    server.createContext(
        "/mail",
        exchange -> {
          try (exchange) {
            exchange.getRequestBody().readAllBytes();
            keys.add(exchange.getRequestHeaders().getFirst("Idempotency-Key"));
            exchange.sendResponseHeaders(keys.size() == 1 ? 503 : 204, -1);
          }
        });
    server.start();
    try (var postgres = new PostgreSQLContainer("postgres:16")) {
      postgres.start();
      var source =
          new DriverManagerDataSource(
              postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
      Flyway.configure().dataSource(source).group(true).load().migrate();
      var db = new JdbcTemplate(source);
      var secret = new MasterSecret(new byte[MasterSecret.BYTES]);
      var client =
          new GotifyMailClient("test-key", "http://127.0.0.1:" + server.getAddress().getPort());
      var queue =
          new NotificationDelivery(
              new NotificationOutbox(db, secret),
              client,
              JsonMapper.builder().build(),
              secret,
              "UTC");
      var tx = new TransactionTemplate(new JdbcTransactionManager(source));
      tx.executeWithoutResult(status -> {
        assertTrue(queue.enqueueDigest(new Email("owner@example.org"), "digest", "private"));
        assertTrue(keys.isEmpty());
        status.setRollbackOnly();
      });
      queue.drain();
      assertTrue(keys.isEmpty());
      tx.executeWithoutResult(status -> {
        assertTrue(queue.enqueueDigest(new Email("owner@example.org"), "digest", "private"));
        assertTrue(keys.isEmpty());
      });
      String id =
          db.queryForObject("SELECT delivery_id::text FROM g_notification_outbox", String.class);
      queue.drain();
      assertEquals(List.of(id), keys);
      assertEquals(
          1,
          db.update(
              "UPDATE g_notification_outbox SET retry_after=now() WHERE payload IS NOT NULL AND retry_after>now()"));
      queue.drain();
      assertFalse(queue.enqueueDigest(new Email("owner@example.org"), "digest", "private"));
      queue.drain();
      assertEquals(List.of(id, id), keys);
      assertNull(db.queryForObject("SELECT payload FROM g_notification_outbox", String.class));
    } finally {
      server.stop(0);
    }
  }
}
