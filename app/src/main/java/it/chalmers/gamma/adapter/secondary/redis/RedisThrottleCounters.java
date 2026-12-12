package it.chalmers.gamma.adapter.secondary.redis;

import it.chalmers.gamma.app.throttling.ThrottleCounters;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Repository;

@Repository
public class RedisThrottleCounters implements ThrottleCounters {
  private static final String PREFIX = "throttle:";

  private static final RedisScript<Long> UNCOUNT =
      RedisScript.of(
          "local n = redis.call('DECR', KEYS[1]) "
              + "if n <= 0 then redis.call('DEL', KEYS[1]) end "
              + "return n",
          Long.class);

  private final StringRedisTemplate redisTemplate;

  public RedisThrottleCounters(StringRedisTemplate redisTemplate) {
    this.redisTemplate = redisTemplate;
  }

  @Override
  public List<Counter> getAll() {
    var keys = redisTemplate.keys(PREFIX + "*");
    List<Counter> counters = new ArrayList<>();
    if (keys != null) {
      for (String key : keys) {
        counters.add(
            new Counter(key.substring(PREFIX.length()), redisTemplate.opsForValue().get(key)));
      }
    }
    return counters;
  }

  @Override
  public long count(String key) {
    String redisKey = PREFIX + key;

    Long counter = redisTemplate.opsForValue().increment(redisKey, 1);

    if (counter == null) {
      throw new RedisConnectionFailureException("count not connect to redis");
    }

    if (counter == 1) {
      redisTemplate.expire(redisKey, Duration.ofHours(24));
    }

    return counter;
  }

  @Override
  public void uncount(String key) {
    redisTemplate.execute(UNCOUNT, List.of(PREFIX + key));
  }

  @Override
  public void reset(String key) {
    redisTemplate.delete(PREFIX + key);
  }
}
