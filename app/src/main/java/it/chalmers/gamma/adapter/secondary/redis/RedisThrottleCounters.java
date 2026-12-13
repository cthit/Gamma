package it.chalmers.gamma.adapter.secondary.redis;

import it.chalmers.gamma.app.throttling.ThrottleCounters;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.ScanOptions;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Repository;

@Repository
public class RedisThrottleCounters implements ThrottleCounters {
  private static final String PREFIX = "throttle:";

  private static final int BATCH_SIZE = 256;
  private static final RedisScript<Long> COUNT =
      RedisScript.of(
          """
          local n = redis.call('INCR', KEYS[1])
          if redis.call('TTL', KEYS[1]) < 0 then redis.call('EXPIRE', KEYS[1], ARGV[1]) end
          return n
          """,
          Long.class);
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
    var unique = new HashSet<String>();
    try (var keys =
        redisTemplate.scan(
            ScanOptions.scanOptions().match(PREFIX + "*").count(BATCH_SIZE).build())) {
      keys.forEachRemaining(unique::add);
    }
    var keys = List.copyOf(unique);
    List<Counter> counters = new ArrayList<>(keys.size());
    for (int i = 0; i < keys.size(); i += BATCH_SIZE) {
      var batch = keys.subList(i, Math.min(i + BATCH_SIZE, keys.size()));
      var values = redisTemplate.opsForValue().multiGet(batch);
      for (int n = 0; n < batch.size(); n++) {
        var value = values.get(n);
        if (value != null)
          counters.add(new Counter(batch.get(n).substring(PREFIX.length()), value));
      }
    }
    return counters;
  }

  @Override
  public long count(String key) {
    Long counter =
        redisTemplate.execute(
            COUNT, List.of(PREFIX + key), Long.toString(Duration.ofDays(1).toSeconds()));
    if (counter == null) throw new RedisConnectionFailureException("Missing Redis counter result");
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
