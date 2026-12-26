package it.chalmers.gamma.registration;

import it.chalmers.gamma.platform.Email;
import it.chalmers.gamma.platform.Tokens;
import it.chalmers.gamma.signin.SentCode;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Component;

/**
 * The registrations that wait for their next step. They are in Redis, which forgets them when their
 * link expires, so that an address is not kept if no account comes of it.
 *
 * <p>The names of the key and its fields must stay, as registrations go on while Gamma is updated.
 */
@Component
class PendingRegistrations {

  private static final RedisScript<Long> SAVE =
      RedisScript.of(
          """
          redis.call('DEL', KEYS[1])
          redis.call('HSET', KEYS[1], unpack(ARGV, 2))
          redis.call('PEXPIREAT', KEYS[1], ARGV[1])
          return 1
          """,
          Long.class);

  /** Changes a registration if its address still waits for the same code. */
  private static final RedisScript<Long> UPDATE_IF_CODE_STILL_PENDING =
      RedisScript.of(
          """
          local current = redis.call('HMGET', KEYS[1], 'emailConfirmed', 'code', 'sentAt')
          if current[1] ~= 'false' or current[2] ~= ARGV[1] or current[3] ~= ARGV[2] then
            return 0
          end
          redis.call('HSET', KEYS[1], unpack(ARGV, 3))
          return 1
          """,
          Long.class);

  private final StringRedisTemplate redis;

  PendingRegistrations(StringRedisTemplate redis) {
    this.redis = redis;
  }

  void save(PendingRegistration registration) {
    String expiresAt = millis(registration.expiresAt());
    this.redis.execute(
        SAVE,
        List.of(key(registration.id())),
        arguments(
            List.of(expiresAt),
            Map.of(
                "token", registration.token(),
                "email", registration.email().value(),
                "code", registration.code().code(),
                "sentAt", millis(registration.code().sentAt()),
                "emailConfirmed", Boolean.toString(registration.emailConfirmed()),
                "expiresAt", expiresAt)));
  }

  /** One that can't be read is forgotten, so that its owner can start over. */
  Optional<PendingRegistration> find(String id) {
    Map<String, String> fields = this.redis.<String, String>opsForHash().entries(key(id));
    if (fields.isEmpty()) return Optional.empty();
    var registration = readIfValid(id, fields);
    if (registration.isEmpty()) delete(id);
    return registration;
  }

  private static Optional<PendingRegistration> readIfValid(String id, Map<String, String> fields) {
    try {
      var registration = read(id, fields);
      return Instant.now().isBefore(registration.expiresAt())
          ? Optional.of(registration)
          : Optional.empty();
    } catch (RuntimeException unreadable) {
      return Optional.empty();
    }
  }

  private static PendingRegistration read(String id, Map<String, String> fields) {
    return new PendingRegistration(
        id,
        field(fields, "token"),
        new Email(field(fields, "email")),
        new SentCode(field(fields, "code"), time(fields, "sentAt")),
        Boolean.parseBoolean(field(fields, "emailConfirmed")),
        time(fields, "expiresAt"));
  }

  private static String field(Map<String, String> fields, String name) {
    String value = fields.get(name);
    if (value == null) throw new IllegalStateException("Missing field " + name);
    return value;
  }

  private static Instant time(Map<String, String> fields, String name) {
    return Instant.ofEpochMilli(Long.parseLong(field(fields, name)));
  }

  /** False if it was meanwhile confirmed, given another code or forgotten. */
  boolean replaceCodeIfCurrent(PendingRegistration registration, SentCode replacement) {
    return updateIfCodeStillPending(
        registration, Map.of("code", replacement.code(), "sentAt", millis(replacement.sentAt())));
  }

  /** False if it was meanwhile confirmed, given another code or forgotten. */
  boolean confirmEmailIfCodeMatches(PendingRegistration registration) {
    return updateIfCodeStillPending(registration, Map.of("emailConfirmed", "true"));
  }

  private boolean updateIfCodeStillPending(
      PendingRegistration registration, Map<String, String> fields) {
    var code = registration.code();
    var expected = List.of(code.code(), millis(code.sentAt()));
    Long changed =
        this.redis.execute(
            UPDATE_IF_CODE_STILL_PENDING,
            List.of(key(registration.id())),
            arguments(expected, fields));
    return Long.valueOf(1).equals(changed);
  }

  void delete(String id) {
    this.redis.delete(key(id));
  }

  private static Object[] arguments(List<String> first, Map<String, String> fields) {
    var arguments = new ArrayList<Object>(first);
    fields.forEach((name, value) -> {
      arguments.add(name);
      arguments.add(value);
    });
    return arguments.toArray();
  }

  private static String millis(Instant time) {
    return Long.toString(time.toEpochMilli());
  }

  private static String key(String id) {
    return "pending-registration:" + Tokens.hash(id);
  }
}
