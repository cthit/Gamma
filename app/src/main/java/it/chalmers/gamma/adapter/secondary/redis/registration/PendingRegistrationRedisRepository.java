package it.chalmers.gamma.adapter.secondary.redis.registration;

import it.chalmers.gamma.app.Tokens;
import it.chalmers.gamma.app.signin.EmailSignInCodes.SentCode;
import it.chalmers.gamma.app.user.domain.PasswordHash;
import it.chalmers.gamma.app.user.registration.PendingRegistration;
import it.chalmers.gamma.app.user.registration.PendingRegistration.RegistrationDetails;
import it.chalmers.gamma.app.user.registration.PendingRegistrationRepository;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Repository;

/**
 * Keeps each pending registration as a Redis hash of plain strings that Redis deletes at the
 * registration's expiry, so that an abandoned registration doesn't outlive it anywhere. The key is
 * a hash of the id, which only the session of the browser that registered holds.
 */
@Repository
public class PendingRegistrationRedisRepository implements PendingRegistrationRepository {

  // Writes the fields and the expiry together, so that a key never exists without an expiry.
  private static final RedisScript<Long> SAVE =
      RedisScript.of(
          "redis.call('DEL', KEYS[1]) "
              + "redis.call('HSET', KEYS[1], unpack(ARGV, 2)) "
              + "redis.call('PEXPIREAT', KEYS[1], ARGV[1]) "
              + "return 1",
          Long.class);

  // HSET keeps the key's expiry, and a registration that is gone stays gone.
  private static final RedisScript<Long> REPLACE_CODE =
      RedisScript.of(
          "if redis.call('EXISTS', KEYS[1]) == 0 then return 0 end "
              + "redis.call('HSET', KEYS[1], unpack(ARGV)) "
              + "return 1",
          Long.class);

  private final StringRedisTemplate redis;

  public PendingRegistrationRedisRepository(StringRedisTemplate redis) {
    this.redis = redis;
  }

  @Override
  public void save(String id, PendingRegistration pending) {
    Map<String, String> fields = new LinkedHashMap<>();
    fields.put("token", pending.token());
    fields.put("nick", pending.details().nick());
    fields.put("firstName", pending.details().firstName());
    fields.put("lastName", pending.details().lastName());
    fields.put("email", pending.details().email());
    fields.put("acceptanceYear", Integer.toString(pending.details().acceptanceYear()));
    fields.put("language", pending.details().language());
    fields.put(
        "passwordHash", pending.passwordHash() == null ? "" : pending.passwordHash().value());
    fields.putAll(codeFields(pending.code()));
    fields.put("expiresAt", Long.toString(pending.expiresAt().toEpochMilli()));

    List<String> args = new ArrayList<>();
    args.add(Long.toString(pending.expiresAt().toEpochMilli()));
    fields.forEach((name, value) -> {
      args.add(name);
      args.add(value);
    });
    this.redis.execute(SAVE, List.of(key(id)), args.toArray());
  }

  @Override
  public Optional<PendingRegistration> get(String id) {
    Map<Object, Object> fields = this.redis.opsForHash().entries(key(id));
    if (fields.isEmpty()) {
      return Optional.empty();
    }
    try {
      Instant expiresAt = Instant.ofEpochMilli(Long.parseLong(field(fields, "expiresAt")));
      // Redis deletes it at that time, but don't depend on its clock.
      if (!Instant.now().isBefore(expiresAt)) {
        delete(id);
        return Optional.empty();
      }
      String passwordHash = field(fields, "passwordHash");
      return Optional.of(
          new PendingRegistration(
              field(fields, "token"),
              new RegistrationDetails(
                  field(fields, "nick"),
                  field(fields, "firstName"),
                  field(fields, "lastName"),
                  field(fields, "email"),
                  Integer.parseInt(field(fields, "acceptanceYear")),
                  field(fields, "language")),
              passwordHash.isEmpty() ? null : new PasswordHash(passwordHash),
              new SentCode(
                  field(fields, "code"),
                  Instant.ofEpochMilli(Long.parseLong(field(fields, "sentAt")))),
              expiresAt));
    } catch (RuntimeException e) {
      delete(id);
      return Optional.empty();
    }
  }

  @Override
  public void replaceCode(String id, SentCode code) {
    List<String> args = new ArrayList<>();
    codeFields(code)
        .forEach((name, value) -> {
          args.add(name);
          args.add(value);
        });
    this.redis.execute(REPLACE_CODE, List.of(key(id)), args.toArray());
  }

  @Override
  public void delete(String id) {
    this.redis.delete(key(id));
  }

  private static Map<String, String> codeFields(SentCode code) {
    Map<String, String> fields = new LinkedHashMap<>();
    fields.put("code", code.code());
    fields.put("sentAt", Long.toString(code.sentAt().toEpochMilli()));
    return fields;
  }

  private static String field(Map<Object, Object> fields, String name) {
    Object value = fields.get(name);
    if (value == null) {
      throw new IllegalStateException("Missing field " + name);
    }
    return value.toString();
  }

  private static String key(String id) {
    return "pending-registration:" + Tokens.hash(id);
  }
}
