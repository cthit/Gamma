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
    // Gamma's own classes in the session, such as PendingEmailCode, are read back with the class
    // loader that loaded Gamma. Under spring-boot-devtools that is not the default one, and a
    // class read with the default one is another class, which the session's readers don't know.
    return new JdkSerializationRedisSerializer(SessionStorageConfig.class.getClassLoader()) {
      @Override
      public byte[] serialize(Object value) {
        // UserAuthentication and SigningInAuthentication hold a fresh database snapshot for this
        // request only.
        // Persist the login identity and factor times, never the profile in its details.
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
