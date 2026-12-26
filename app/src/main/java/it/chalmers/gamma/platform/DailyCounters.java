package it.chalmers.gamma.platform;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.ScanOptions;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;

/**
 * Limits how often something can be done in a day, such as mailing a link to one person.
 *
 * <p>The day starts at the first count. Counters are in Redis, so a transaction that is rolled back
 * does not undo a count. Admins can see and reset them.
 */
@Component
public class DailyCounters {

  private static final String PREFIX = "throttle:";
  private static final int BATCH = 256;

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
          """
          local n = redis.call('DECR', KEYS[1])
          if n <= 0 then redis.call('DEL', KEYS[1]) end
          return n
          """,
          Long.class);

  private final StringRedisTemplate redis;

  DailyCounters(StringRedisTemplate redis) {
    this.redis = redis;
  }

  /** Counts this time too. False if that is more than {@code maxPerDay}. */
  public boolean countUpTo(int maxPerDay, String key) {
    return count(key) <= maxPerDay;
  }

  /** The number of times today, with this one. */
  public long count(String key) {
    Long times =
        this.redis.execute(
            COUNT, List.of(PREFIX + key), Long.toString(Duration.ofDays(1).toSeconds()));
    if (times == null) throw new RedisConnectionFailureException("Missing Redis counter result");
    return times;
  }

  /** Takes one time back, when it turned out not to matter. */
  public void uncount(String key) {
    this.redis.execute(UNCOUNT, List.of(PREFIX + key));
  }

  public void reset(String key) {
    this.redis.delete(PREFIX + key);
  }

  public record Counter(String key, String value) {}

  public List<Counter> list() {
    var keys = distinctCounterKeys();
    var counters = new ArrayList<Counter>(keys.size());
    for (int i = 0; i < keys.size(); i += BATCH) {
      var batch = keys.subList(i, Math.min(i + BATCH, keys.size()));
      var values = this.redis.opsForValue().multiGet(batch);
      for (int n = 0; n < batch.size(); n++) {
        var value = values.get(n);
        if (value != null)
          counters.add(new Counter(batch.get(n).substring(PREFIX.length()), value));
      }
    }
    return counters;
  }

  /** Redis may find a key more than once. */
  private List<String> distinctCounterKeys() {
    var unique = new HashSet<String>();
    try (var found =
        this.redis.scan(ScanOptions.scanOptions().match(PREFIX + "*").count(BATCH).build())) {
      found.forEachRemaining(unique::add);
    }
    return List.copyOf(unique);
  }
}
