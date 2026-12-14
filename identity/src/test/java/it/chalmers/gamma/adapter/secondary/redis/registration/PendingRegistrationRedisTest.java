package it.chalmers.gamma.adapter.secondary.redis.registration;

import static org.junit.jupiter.api.Assertions.*;

import it.chalmers.gamma.app.signin.EmailSignInCodes.SentCode;
import it.chalmers.gamma.app.user.registration.PendingRegistration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.testcontainers.containers.GenericContainer;

class PendingRegistrationRedisTest {
  @Test
  void confirmationAndResendCompeteForTheSameUnconfirmedCode() throws Exception {
    try (var redis = new GenericContainer<>("redis:5.0").withExposedPorts(6379)) {
      redis.start();
      var factory = new LettuceConnectionFactory(redis.getHost(), redis.getMappedPort(6379));
      factory.afterPropertiesSet();
      try (var workers = Executors.newFixedThreadPool(2)) {
        var pending = new PendingRegistrationRedisRepository(new StringRedisTemplate(factory));
        var now = Instant.now().truncatedTo(ChronoUnit.MILLIS);
        var previous = new SentCode("123456", now.minusSeconds(60));
        var next = new SentCode("123456", now);
        var original =
            new PendingRegistration(
                "token", "test@example.org", previous, false, now.plusSeconds(600));
        var id = "registration";
        pending.save(id, original);
        assertFalse(pending.confirmEmail(id, new SentCode("654321", previous.sentAt())));
        var start = new CyclicBarrier(2);
        var resend =
            workers.submit(() -> {
              start.await(5, TimeUnit.SECONDS);
              return pending.replaceCode(id, previous, next);
            });
        var confirm =
            workers.submit(() -> {
              start.await(5, TimeUnit.SECONDS);
              return pending.confirmEmail(id, previous);
            });
        boolean replaced = resend.get(10, TimeUnit.SECONDS);
        assertNotEquals(replaced, confirm.get(10, TimeUnit.SECONDS));
        assertEquals(
            replaced ? original.withCode(next) : original.withEmailConfirmed(),
            pending.get(id).orElseThrow());
        assertFalse(pending.confirmEmail(id, previous));
        assertFalse(pending.replaceCode(id, previous, SentCode.generate()));
        if (replaced) assertTrue(pending.confirmEmail(id, next));
        var verified = pending.get(id).orElseThrow();
        assertTrue(verified.emailConfirmed());
        assertFalse(pending.replaceCode(id, verified.code(), SentCode.generate()));
        pending.delete(id);
        assertFalse(pending.confirmEmail(id, next));
        assertFalse(pending.replaceCode(id, next, SentCode.generate()));
        assertTrue(pending.get(id).isEmpty());
      } finally {
        factory.destroy();
      }
    }
  }
}
