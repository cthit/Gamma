package it.chalmers.gamma.security;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.serializer.JdkSerializationRedisSerializer;
import org.springframework.data.redis.serializer.RedisSerializer;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextImpl;
import org.springframework.security.web.webauthn.authentication.WebAuthnAuthentication;

@Configuration
public class SessionStorageConfig {

  @Bean
  RedisSerializer<Object> springSessionDefaultRedisSerializer() {
    return new JdkSerializationRedisSerializer(SessionStorageConfig.class.getClassLoader()) {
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
