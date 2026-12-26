package it.chalmers.gamma.signin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

import it.chalmers.gamma.access.SignInSetupAuthentication;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.io.Serializable;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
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
            SessionStorageConfig.class.getProtectionDomain().getCodeSource().getLocation()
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
      var create = config.getDeclaredConstructor();
      create.setAccessible(true);
      Method bean = config.getDeclaredMethod("springSessionDefaultRedisSerializer");
      bean.setAccessible(true);
      @SuppressWarnings("unchecked")
      RedisSerializer<Object> serializer =
          (RedisSerializer<Object>) bean.invoke(create.newInstance());
      Class<?> pendingCode = gamma.loadClass(PendingEmailCode.class.getName());
      var constructor =
          Arrays.stream(pendingCode.getDeclaredConstructors())
              .filter(candidate -> candidate.getParameterTypes()[0] == String.class)
              .findFirst()
              .orElseThrow();
      constructor.setAccessible(true);
      Object pending = constructor.newInstance("user-id", null, null);

      Object restored = serializer.deserialize(serializer.serialize(pending));

      assertSame(pendingCode, restored.getClass());
    }
  }

  @Test
  void sessionsWrittenBeforeTheClassesMovedAreStillRead() throws Exception {
    var at = Instant.parse("2026-01-02T03:04:05Z");
    var alice = "11111111-1111-1111-1111-111111111111";
    for (var reason : SignInSetupAuthentication.Reason.values()) {
      var context = (SecurityContext) stored("SPRING_SECURITY_CONTEXT/" + reason);
      assertEquals(alice, context.getAuthentication().getName());
      assertEquals(
          new SignInSetupAuthentication(UUID.fromString(alice), reason, at, 7),
          context.getAuthentication().getPrincipal());
    }
    assertEquals(
        new PendingEmailCode(alice, new SentCode("123456", at), "alice@example.com"),
        stored("it.chalmers.gamma.security.signin.PendingEmailCode"));
    assertEquals(
        "{abc=Continuation[page=/groups, expiresAt=" + at + "]}",
        stored("it.chalmers.gamma.security.signin.PageRedirects.CONTINUATIONS").toString());
    var security = "it.chalmers.gamma.adapter.primary.rpc.security.";
    assertEquals(
        "SessionOwned[owner="
            + alice
            + ", value=PendingTotp[secret=<value redacted>, usedTimeStep=42]]",
        stored(security + "PendingTotp").toString());
    for (var purpose :
        List.of("REPLACE", "DISABLE_EMAIL_RECOVERY", "ENABLE_TOTP", "SIGN_IN_SETUP")) {
      assertEquals(
          "SessionOwned[owner="
              + alice
              + ", value=PendingRecoveryKey[key=<value redacted>, purpose="
              + purpose
              + "]]",
          stored(security + "PendingRecoveryKey/" + purpose).toString());
    }
    for (var step : List.of("totp", "email", "recovery")) {
      assertNull(stored("SPRING_SECURITY_LAST_EXCEPTION/" + step));
    }
  }

  /** If Gamma has to go back to that version, it answers 500 to sessions that it can't read. */
  @Test
  void rollbackCanReadNewSessionsUnderTheOriginalClassNames() throws Exception {
    for (var session : storedSessions().entrySet()) {
      if (session.getKey().startsWith("SPRING_SECURITY_LAST_EXCEPTION/")) continue;
      byte[] written = serializer.serialize(serializer.deserialize(session.getValue()));
      assertEquals(classesOfGamma(session.getValue()), classesOfGamma(written), session.getKey());
    }
  }

  private static Set<String> classesOfGamma(byte[] serialized) {
    return Pattern.compile("it\\.chalmers\\.gamma\\.[\\w.$]+")
        .matcher(new String(serialized, StandardCharsets.ISO_8859_1))
        .results()
        .map(MatchResult::group)
        .collect(Collectors.toSet());
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "it.chalmers.gamma.security.signin.PendingEmailCode",
        "it.chalmers.gamma.signin.PendingEmailCode"
      })
  void classNamesAreTranslatedOnlyInDescriptorsAndNeverInApplicationData(String className)
      throws Exception {
    var text = new SessionText();
    text.value = className;
    var stored = serializer.serialize(text);
    try (var plainJava = new ObjectInputStream(new ByteArrayInputStream(stored))) {
      assertEquals(className, ((SessionText) plainJava.readObject()).value);
    }
    var copy = (SessionText) serializer.deserialize(stored);
    assertEquals(className, copy.value);
  }

  private static final class SessionText implements Serializable {
    private transient String value;

    private void writeObject(ObjectOutputStream stream) throws IOException {
      stream.writeUTF(value);
    }

    private void readObject(ObjectInputStream stream) throws IOException {
      value = stream.readUTF();
    }
  }

  private Object stored(String attribute) throws Exception {
    return serializer.deserialize(storedSessions().get(attribute));
  }

  private Map<String, byte[]> storedSessions() throws Exception {
    try (var file = getClass().getResourceAsStream("/sessions-before-the-restructure.txt")) {
      return new String(file.readAllBytes(), StandardCharsets.UTF_8)
          .lines()
          .map(line -> line.split(" "))
          .collect(Collectors.toMap(line -> line[0], line -> Base64.getDecoder().decode(line[1])));
    }
  }

  @Test
  void anAttributeThatCannotBeReadIsAsIfItWasNeverStored() {
    assertNull(serializer.deserialize(new byte[] {1, 2, 3}));
  }
}
