package it.chalmers.gamma.adapter.secondary.redis;

import static org.junit.jupiter.api.Assertions.*;

import it.chalmers.gamma.app.throttling.ThrottleCounters.Counter;
import java.time.Duration;
import java.util.HashMap;
import java.util.HashSet;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.testcontainers.containers.GenericContainer;

class RedisThrottleCountersTest {
  @Test
  void countersHaveFixedWindowsAndTheAdminListReadsOnlyLiveCountersAcrossBatches() {
    try (var redis = new GenericContainer<>("redis:5.0").withExposedPorts(6379)) {
      redis.start();
      var factory = new LettuceConnectionFactory(redis.getHost(), redis.getMappedPort(6379));
      factory.afterPropertiesSet();
      try {
        var data = new StringRedisTemplate(factory);
        var counters = new RedisThrottleCounters(data);
        var key = "throttle:first";
        assertTrue(counters.getAll().isEmpty());
        assertEquals(1, counters.count("first"));
        assertTrue(data.getExpire(key) > 86300);
        data.expire(key, Duration.ofMinutes(5));
        assertEquals(2, counters.count("first"));
        assertTrue(data.getExpire(key) <= 300);
        counters.uncount("first");
        assertEquals("1", data.opsForValue().get(key));
        counters.uncount("first");
        assertFalse(data.hasKey(key));
        data.opsForValue().set(key, "5");
        assertEquals(6, counters.count("first"));
        assertTrue(data.getExpire(key) > 86300);
        counters.reset("first");
        data.opsForValue().set("unrelated", "ignored");
        var entries = new HashMap<String, String>();
        var expected = new HashSet<Counter>();
        for (int i = 1; i <= 600; i++) {
          entries.put("throttle:key-" + i, Integer.toString(i));
          expected.add(new Counter("key-" + i, Integer.toString(i)));
        }
        data.opsForValue().multiSet(entries);
        var result = counters.getAll();
        assertEquals(expected.size(), result.size());
        assertEquals(expected, new HashSet<>(result));
      } finally {
        factory.destroy();
      }
    }
  }
}
