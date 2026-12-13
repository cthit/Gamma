package it.chalmers.gamma.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.net.URL;
import java.net.URLClassLoader;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.RedisOperations;
import org.springframework.data.redis.serializer.RedisSerializer;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.FactorGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextImpl;
import org.springframework.security.web.webauthn.api.Bytes;
import org.springframework.security.web.webauthn.api.ImmutablePublicKeyCredentialUserEntity;
import org.springframework.security.web.webauthn.authentication.WebAuthnAuthentication;

class SessionStorageConfigTest {

  private final RedisSerializer<Object> serializer =
      new SessionStorageConfig().springSessionDefaultRedisSerializer();

  @Test
  void aSessionRecordLeftWithoutItsStartIsNoSessionAndIsRemoved() {
    List<Object> deleted = new ArrayList<>();
    @SuppressWarnings("unchecked")
    RedisOperations<String, Object> redis =
        (RedisOperations<String, Object>)
            Proxy.newProxyInstance(
                RedisOperations.class.getClassLoader(),
                new Class<?>[] {RedisOperations.class},
                (proxy, method, args) -> {
                  if (!method.getName().equals("delete")) {
                    throw new AssertionError("Unexpected call: " + method.getName());
                  }
                  deleted.add(args[0]);
                  return true;
                });
    var mapper = SessionStorageConfig.droppingIncompleteSessions(redis, "spring:session");
    long now = Instant.parse("2026-01-01T00:00:00Z").toEpochMilli();

    assertNull(mapper.apply("left-over", Map.of("lastAccessedTime", now)));
    assertEquals(List.of("spring:session:sessions:left-over"), deleted);

    var whole =
        mapper.apply(
            "whole",
            Map.of(
                "creationTime",
                now,
                "lastAccessedTime",
                now,
                "maxInactiveInterval",
                1800,
                "sessionAttr:name",
                "value"));
    assertEquals("whole", whole.getId());
    assertEquals("value", whole.getAttribute("name"));
    assertEquals(1, deleted.size());
  }

  @Test
  void stripsNonSerializableDetailsFromWebAuthnAuthentication() {
    var principal =
        ImmutablePublicKeyCredentialUserEntity.builder()
            .id(Bytes.fromBase64("AQIDBA"))
            .name("user-id")
            .displayName("User")
            .build();
    var authority =
        FactorGrantedAuthority.withAuthority(FactorGrantedAuthority.WEBAUTHN_AUTHORITY)
            .issuedAt(Instant.parse("2026-01-01T00:00:00Z"))
            .build();
    var token = new WebAuthnAuthentication(principal, List.of(authority));
    Object nonSerializableDetails = new Object();
    token.setDetails(nonSerializableDetails);

    byte[] bytes = serializer.serialize(new SecurityContextImpl(token));
    SecurityContext deserialized =
        assertInstanceOf(SecurityContext.class, serializer.deserialize(bytes));
    WebAuthnAuthentication restored =
        assertInstanceOf(WebAuthnAuthentication.class, deserialized.getAuthentication());

    assertEquals(principal, restored.getPrincipal());
    assertEquals(List.of(authority), List.copyOf(restored.getAuthorities()));
    assertNull(restored.getDetails());
    assertNotNull(token.getDetails());
  }

  @Test
  void stripsNonSerializableDetailsFromUsernamePasswordAuthentication() {
    var authority =
        FactorGrantedAuthority.withAuthority(FactorGrantedAuthority.PASSWORD_AUTHORITY)
            .issuedAt(Instant.parse("2026-01-01T00:00:00Z"))
            .build();
    var token =
        UsernamePasswordAuthenticationToken.authenticated("user-id", null, List.of(authority));
    token.setDetails(new Object());

    byte[] bytes = serializer.serialize(new SecurityContextImpl(token));
    SecurityContext deserialized =
        assertInstanceOf(SecurityContext.class, serializer.deserialize(bytes));
    UsernamePasswordAuthenticationToken restored =
        assertInstanceOf(
            UsernamePasswordAuthenticationToken.class, deserialized.getAuthentication());

    assertEquals("user-id", restored.getPrincipal());
    assertEquals(List.of(authority), List.copyOf(restored.getAuthorities()));
    assertNull(restored.getDetails());
    assertNotNull(token.getDetails());
  }

  private static final class GammaClassesAgain extends URLClassLoader {

    GammaClassesAgain() {
      super(
          new URL[] {
            SessionStorageConfig.class.getProtectionDomain().getCodeSource().getLocation(),
            it.chalmers.gamma.app.signin.EmailSignInCodes.class
                .getProtectionDomain()
                .getCodeSource()
                .getLocation(),
            it.chalmers.gamma.app.Tokens.class.getProtectionDomain().getCodeSource().getLocation()
          },
          SessionStorageConfigTest.class.getClassLoader());
    }

    @Override
    protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
      synchronized (getClassLoadingLock(name)) {
        if (!name.startsWith("it.chalmers.gamma.")) {
          return super.loadClass(name, resolve);
        }
        Class<?> loaded = findLoadedClass(name);
        return loaded != null ? loaded : findClass(name);
      }
    }
  }

  @Test
  void readsGammasClassesBackWithTheClassLoaderThatLoadedGamma() throws Exception {
    try (GammaClassesAgain gamma = new GammaClassesAgain()) {
      Class<?> config = gamma.loadClass(SessionStorageConfig.class.getName());
      Method bean = config.getDeclaredMethod("springSessionDefaultRedisSerializer");
      bean.setAccessible(true);
      @SuppressWarnings("unchecked")
      RedisSerializer<Object> serializer =
          (RedisSerializer<Object>) bean.invoke(config.getDeclaredConstructor().newInstance());
      Class<?> pendingCode = gamma.loadClass("it.chalmers.gamma.security.signin.PendingEmailCode");
      Object pending = pendingCode.getDeclaredConstructors()[0].newInstance("user-id", null, null);

      Object restored = serializer.deserialize(serializer.serialize(pending));

      assertSame(pendingCode, restored.getClass());
    }
  }
}
