package it.chalmers.gamma.adapter.secondary.jdbc.oauth2;

import static org.junit.jupiter.api.Assertions.*;

import it.chalmers.gamma.app.client.domain.ClientUid;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.ObjectOutputStream;
import java.security.Principal;
import java.time.Duration;
import java.util.Base64;
import java.util.Collection;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.*;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.FactorGrantedAuthority;
import org.springframework.security.oauth2.core.oidc.OidcIdToken;
import org.springframework.security.oauth2.server.authorization.OAuth2Authorization;
import org.springframework.security.oauth2.server.authorization.OAuth2AuthorizationCode;
import org.springframework.security.oauth2.server.authorization.OAuth2TokenType;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.testcontainers.containers.GenericContainer;

class LegacyAuthorizationImportTest extends AuthorizationFixture {
  private final GenericContainer<?> container =
      new GenericContainer<>("redis:5.0").withExposedPorts(6379);
  private LettuceConnectionFactory factory;
  private StringRedisTemplate redis;

  @BeforeAll
  void startRedis() {
    container.start();
    factory = new LettuceConnectionFactory(container.getHost(), container.getMappedPort(6379));
    factory.afterPropertiesSet();
    redis = new StringRedisTemplate(factory);
  }

  @AfterAll
  void closeRedis() {
    if (factory != null) factory.destroy();
    container.stop();
  }

  @BeforeEach
  void resetImport() {
    db.execute("TRUNCATE g_oauth_upgrade");
    db.execute("INSERT INTO g_oauth_upgrade VALUES(true,now()+interval '1 hour')");
    try (var connection = factory.getConnection()) {
      connection.serverCommands().flushDb();
    }
  }

  @Test
  void upgradeKeepsLiveGrantsAtMostUntilTheirOriginalExpiryAndNeverReimportsThem()
      throws IOException {
    var migration = new LegacyAuthorizationImport(db, transactions, store, redis);
    db.update(
        "INSERT INTO g_user_approval(user_id,client_uid,created_at) VALUES (?,?,now())",
        user.value(),
        client.value());
    var active = oidc(user, client);
    var orphaned = code(user, client("Unapproved", null));
    var state = pending(user, ClientUid.valueOf(orphaned.getRegisteredClientId())).build();
    var retired = code(user, ClientUid.generate());
    legacy(redis, active);
    legacy(redis, orphaned);
    legacy(redis, state);
    legacy(redis, retired);
    redis.opsForSet().add("gamma-authorization", "already-expired", "unreadable");
    redis.opsForHash().put("gamma-authorization:unreadable", "authorization", "invalid");
    redis.expire("gamma-authorization:unreadable", Duration.ofMinutes(5));
    redis.opsForValue().set("unrelated", "preserved");
    migration.afterSingletonsInstantiated();
    String token = active.getAccessToken().getToken().getTokenValue();
    assertEquals(
        active.getId(),
        store.findByToken(token, OAuth2TokenType.ACCESS_TOKEN).orElseThrow().getId());
    assertTrue(store.findById(state.getId()).isPresent());
    assertTrue(store.findById(orphaned.getId()).isEmpty());
    assertTrue(store.findById(retired.getId()).isEmpty());
    assertTrue(
        db.queryForObject(
            "SELECT bool_and(expires_at <= now()+interval '5 minutes') FROM g_oauth_authorization",
            Boolean.class));
    assertEquals("preserved", redis.opsForValue().get("unrelated"));
    assertFalse(redis.hasKey("gamma-authorization:unreadable"));
    assertFalse(redis.hasKey("gamma-authorization:" + active.getId()));
    assertFalse(redis.hasKey("rawToken:access_token:" + token));
    assertFalse(redis.hasKey("gamma-authorization"));
    assertFalse(redis.hasKey("rawToken"));
    store.revokeApproval(user, client);
    legacy(redis, active);
    migration.afterSingletonsInstantiated();
    assertTrue(store.findById(active.getId()).isEmpty());
    assertTrue(redis.hasKey("gamma-authorization:" + active.getId()));
  }

  @Test
  void restartAfterCommitBeforeRedisCleanupKeepsTheOriginalRevisionAndExpiry() throws IOException {
    var grant = oidc(user, client);
    db.update(
        "INSERT INTO g_user_approval(user_id,client_uid,created_at) VALUES (?,?,now())",
        user.value(),
        client.value());
    legacy(redis, grant);
    var interrupted =
        new StringRedisTemplate(factory) {
          @Override
          public Long unlink(Collection<String> keys) {
            assertFalse(TransactionSynchronizationManager.isActualTransactionActive());
            throw new RedisConnectionFailureException("Interrupted after grant commit");
          }
        };
    var first = new LegacyAuthorizationImport(db, transactions, store, interrupted);
    assertThrows(RedisConnectionFailureException.class, first::afterSingletonsInstantiated);
    var before = db.queryForMap("SELECT revision, expires_at FROM g_oauth_authorization");
    assertTrue(redis.hasKey("gamma-authorization:" + grant.getId()));
    assertTrue(db.queryForObject("SELECT pending FROM g_oauth_upgrade", Boolean.class));

    var restarted = new JdbcAuthorizations(db, secret);
    new LegacyAuthorizationImport(db, transactions, restarted, redis).afterSingletonsInstantiated();
    assertEquals(before, db.queryForMap("SELECT revision,expires_at FROM g_oauth_authorization"));
    assertFalse(redis.hasKey("gamma-authorization:" + grant.getId()));
    assertEquals(0, db.queryForObject("SELECT count(*) FROM g_oauth_upgrade", Integer.class));
    var raw = grant.getToken(OidcIdToken.class).getToken().getTokenValue();
    var imported = restarted.findByToken(raw, new OAuth2TokenType("id_token")).orElseThrow();
    assertEquals(grant.getAuthorizedScopes(), imported.getAuthorizedScopes());
    assertEquals(
        grant.getToken(OidcIdToken.class).getClaims(),
        imported.getToken(OidcIdToken.class).getClaims());
    assertEquals(grant.getAccessToken().getClaims(), imported.getAccessToken().getClaims());
    assertTrue(imported.getToken(OAuth2AuthorizationCode.class).isInvalidated());
    Authentication principal = imported.getAttribute(Principal.class.getName());
    assertEquals(
        Set.of("FACTOR_EMAIL", FactorGrantedAuthority.PASSWORD_AUTHORITY),
        principal.getAuthorities().stream()
            .map(FactorGrantedAuthority.class::cast)
            .map(FactorGrantedAuthority::getAuthority)
            .collect(java.util.stream.Collectors.toSet()));
    assertFalse(redis.hasKey("rawToken:oidc:" + raw));
  }

  @Test
  void historicalIndexesAreDrainedInBoundedBatchesAndKeepTheLiveGrants() throws IOException {
    var expired =
        java.util.stream.IntStream.range(0, 1200)
            .mapToObj(i -> "expired-" + i)
            .toArray(String[]::new);
    redis.opsForSet().add("gamma-authorization", expired);
    redis.opsForSet().add("rawToken", expired);
    redis.opsForHash().put("rawToken:expired-776", "authorizationKey", "missing");
    var first = pending(user, client).build();
    var last = pending(user, client).build();
    legacy(redis, first);
    legacy(redis, last);
    var bounded =
        new StringRedisTemplate(factory) {
          @Override
          public Long unlink(Collection<String> keys) {
            assertTrue(keys.size() <= 512);
            return super.unlink(keys);
          }
        };
    new LegacyAuthorizationImport(db, transactions, store, bounded).afterSingletonsInstantiated();
    assertTrue(store.findById(first.getId()).isPresent());
    assertTrue(store.findById(last.getId()).isPresent());
    assertFalse(redis.hasKey("rawToken:expired-776"));
    assertFalse(redis.hasKey("gamma-authorization"));
    assertFalse(redis.hasKey("rawToken"));
  }

  @Test
  void hashesWithoutALifetimeAreRetiredWithTheirIndexAndNeverRestored() throws IOException {
    var grant = pending(user, client).build();
    legacy(redis, grant);
    String key = "gamma-authorization:" + grant.getId();
    redis.persist(key);
    redis.opsForHash().put(key + ":phantom", "id", grant.getId());
    var token = "rawToken:state:" + grant.getAttribute("state");
    redis.opsForHash().put(token + ":phantom", "authorizationKey", grant.getId());
    redis.opsForValue().set("other:state", "unrelated");
    new LegacyAuthorizationImport(db, transactions, store, redis).afterSingletonsInstantiated();
    assertTrue(store.findById(grant.getId()).isEmpty());
    assertFalse(redis.hasKey(key));
    assertFalse(redis.hasKey(key + ":phantom"));
    assertFalse(redis.hasKey(token));
    assertFalse(redis.hasKey(token + ":phantom"));
    assertEquals("unrelated", redis.opsForValue().get("other:state"));
  }

  @Test
  void anExpiredMigrationWindowDoesNotRestoreAnyLegacyGrant() throws IOException {
    var grant = pending(user, client).build();
    legacy(redis, grant);
    db.execute("UPDATE g_oauth_upgrade SET deadline=now()-interval '1 second'");
    new LegacyAuthorizationImport(db, transactions, store, redis).afterSingletonsInstantiated();
    assertTrue(store.findById(grant.getId()).isEmpty());
    assertFalse(redis.hasKey("gamma-authorization"));
    assertFalse(redis.hasKey("gamma-authorization:" + grant.getId()));
    assertFalse(redis.hasKey("rawToken:state:" + grant.getAttribute("state")));
  }

  private void legacy(StringRedisTemplate redis, OAuth2Authorization value) throws IOException {
    var key = "gamma-authorization:" + value.getId();
    var bytes = new ByteArrayOutputStream();
    try (var objects = new ObjectOutputStream(bytes)) {
      objects.writeObject(value);
    }
    redis
        .opsForHash()
        .putAll(
            key,
            Map.of(
                "_class", "it.chalmers.gamma.adapter.secondary.redis.oauth2.AuthorizationValue",
                "id", value.getId(),
                "authorization", Base64.getEncoder().encodeToString(bytes.toByteArray())));
    redis.expire(key, Duration.ofMinutes(5));
    redis.opsForSet().add("gamma-authorization", value.getId());
    for (var type : AuthorizationTokens.values()) {
      if (type.value(value) == null) continue;
      String tokenKey = type.key(type.value(value));
      redis.opsForSet().add("rawToken", tokenKey);
      redis.opsForHash().put("rawToken:" + tokenKey, "authorizationKey", value.getId());
    }
  }
}
