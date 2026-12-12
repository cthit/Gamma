package it.chalmers.gamma.adapter.secondary.redis.signin;

import it.chalmers.gamma.app.Tokens;
import it.chalmers.gamma.app.signin.EmailSignInCodes;
import it.chalmers.gamma.app.signin.EmailSignInCodes.SentCode;
import it.chalmers.gamma.app.signin.IssuedCodes;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.stereotype.Repository;

@Repository
public class RedisIssuedCodes implements IssuedCodes {

  private static final Duration WINDOW = EmailSignInCodes.RESEND_AFTER.minusSeconds(5);

  private static final RedisScript<String> ISSUE =
      RedisScript.of(
          "local issued = redis.call('GET', KEYS[1]) "
              + "if issued then return issued end "
              + "redis.call('SET', KEYS[1], ARGV[1], 'PX', ARGV[2]) "
              + "return ARGV[1]",
          String.class);

  private final StringRedisTemplate redis;

  public RedisIssuedCodes(StringRedisTemplate redis) {
    this.redis = redis;
  }

  @Override
  public SentCode issue(String scope, SentCode candidate) {
    String issued =
        this.redis.execute(
            ISSUE,
            List.of("issued-code:" + Tokens.hash(scope)),
            candidate.code() + ":" + candidate.sentAt().toEpochMilli(),
            Long.toString(WINDOW.toMillis()));
    int separator = issued.indexOf(':');
    return new SentCode(
        issued.substring(0, separator),
        Instant.ofEpochMilli(Long.parseLong(issued.substring(separator + 1))));
  }
}
