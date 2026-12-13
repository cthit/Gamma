package it.chalmers.gamma.adapter.secondary.redis.registration;

import it.chalmers.gamma.app.Tokens;
import it.chalmers.gamma.app.signin.EmailSignInCodes.SentCode;
import it.chalmers.gamma.app.user.registration.PendingRegistration;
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

@Repository
public class PendingRegistrationRedisRepository implements PendingRegistrationRepository {

  private static final RedisScript<Long> SAVE =
      RedisScript.of(
          "redis.call('DEL', KEYS[1]) "
              + "redis.call('HSET', KEYS[1], unpack(ARGV, 2)) "
              + "redis.call('PEXPIREAT', KEYS[1], ARGV[1]) "
              + "return 1",
          Long.class);

  private static final RedisScript<Long> UPDATE =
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

  public PendingRegistrationRedisRepository(StringRedisTemplate redis) {
    this.redis = redis;
  }

  @Override
  public void save(String id, PendingRegistration pending) {
    Map<String, String> fields = new LinkedHashMap<>();
    fields.put("token", pending.token());
    fields.put("email", pending.email());
    fields.putAll(codeFields(pending.code()));
    fields.put("emailConfirmed", Boolean.toString(pending.emailConfirmed()));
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
      if (!Instant.now().isBefore(expiresAt)) {
        delete(id);
        return Optional.empty();
      }
      return Optional.of(
          new PendingRegistration(
              field(fields, "token"),
              field(fields, "email"),
              new SentCode(
                  field(fields, "code"),
                  Instant.ofEpochMilli(Long.parseLong(field(fields, "sentAt")))),
              Boolean.parseBoolean(field(fields, "emailConfirmed")),
              expiresAt));
    } catch (RuntimeException e) {
      delete(id);
      return Optional.empty();
    }
  }

  @Override
  public boolean replaceCode(String id, SentCode expected, SentCode replacement) {
    return update(id, expected, codeFields(replacement));
  }

  @Override
  public boolean confirmEmail(String id, SentCode expected) {
    return update(id, expected, Map.of("emailConfirmed", Boolean.toString(true)));
  }

  private boolean update(String id, SentCode expected, Map<String, String> fields) {
    List<String> args = new ArrayList<>();
    args.add(expected.code());
    args.add(Long.toString(expected.sentAt().toEpochMilli()));
    fields.forEach((name, value) -> {
      args.add(name);
      args.add(value);
    });
    return Long.valueOf(1).equals(this.redis.execute(UPDATE, List.of(key(id)), args.toArray()));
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
