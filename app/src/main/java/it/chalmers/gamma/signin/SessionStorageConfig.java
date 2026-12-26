package it.chalmers.gamma.signin;

import java.util.Map;
import java.util.function.BiFunction;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.serializer.support.DeserializingConverter;
import org.springframework.core.serializer.support.SerializingConverter;
import org.springframework.data.redis.core.RedisOperations;
import org.springframework.data.redis.serializer.JdkSerializationRedisSerializer;
import org.springframework.data.redis.serializer.RedisSerializer;
import org.springframework.data.redis.serializer.SerializationException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextImpl;
import org.springframework.security.web.webauthn.authentication.WebAuthnAuthentication;
import org.springframework.session.MapSession;
import org.springframework.session.config.SessionRepositoryCustomizer;
import org.springframework.session.data.redis.RedisIndexedSessionRepository;
import org.springframework.session.data.redis.RedisSessionMapper;

/** How sessions are written to Redis and read back. */
@Configuration
class SessionStorageConfig {

  private static final Logger LOGGER = LoggerFactory.getLogger(SessionStorageConfig.class);

  /**
   * Redis can expire a session while a request still writes to it. What the request wrote is then
   * left, without the rest of the session, which Spring would answer with an error.
   */
  @Bean
  SessionRepositoryCustomizer<RedisIndexedSessionRepository> incompleteSessionsAreNoSession(
      @Value("${spring.session.data.redis.namespace:spring:session}") String namespace) {
    return sessions ->
        sessions.setRedisSessionMapper(
            droppingIncompleteSessions(sessions.getSessionRedisOperations(), namespace));
  }

  static BiFunction<String, Map<String, Object>, MapSession> droppingIncompleteSessions(
      RedisOperations<String, Object> redis, String namespace) {
    RedisSessionMapper mapper = new RedisSessionMapper();
    return (id, stored) -> {
      try {
        return mapper.apply(id, stored);
      } catch (IllegalStateException incomplete) {
        redis.delete(namespace + ":sessions:" + id);
        return null;
      }
    };
  }

  @Bean
  RedisSerializer<Object> springSessionDefaultRedisSerializer() {
    var classes = new StoredClasses(SessionStorageConfig.class.getClassLoader());
    return new JdkSerializationRedisSerializer(
        new SerializingConverter(classes), new DeserializingConverter(classes)) {

      /** One attribute that can't be read must not lock its owner out until the session ends. */
      @Override
      public Object deserialize(byte[] stored) {
        try {
          return super.deserialize(stored);
        } catch (SerializationException unreadable) {
          LOGGER.warn("Ignoring a session attribute that can't be read", unreadable);
          return null;
        }
      }

      /** Without the details, which are only for this request (see {@link CallerFilter}). */
      @Override
      public byte[] serialize(Object value) {
        if (value instanceof SecurityContext context) {
          Authentication auth = context.getAuthentication();
          if (auth instanceof UsernamePasswordAuthenticationToken token
              && token.isAuthenticated()) {
            value =
                new SecurityContextImpl(
                    UsernamePasswordAuthenticationToken.authenticated(
                        token.getPrincipal(), null, token.getAuthorities()));
          } else if (auth instanceof WebAuthnAuthentication token && token.isAuthenticated()) {
            value = new SecurityContextImpl(token.toBuilder().details(null).build());
          }
        }
        return super.serialize(value);
      }
    };
  }
}
