package it.chalmers.gamma.adapter.secondary.jdbc.oauth2;

import static it.chalmers.gamma.adapter.secondary.jdbc.JdbcRows.exists;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.ScanOptions;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.server.authorization.OAuth2Authorization;
import org.springframework.security.oauth2.server.authorization.OAuth2AuthorizationCode;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionOperations;

@Component
final class LegacyAuthorizationImport implements SmartInitializingSingleton {
  private static final Logger LOGGER = LoggerFactory.getLogger(LegacyAuthorizationImport.class);
  private static final String AUTHORIZATIONS = "gamma-authorization";
  private static final String TOKENS = "rawToken";
  private static final int BATCH_SIZE = 256;
  private final JdbcTemplate db;
  private final TransactionOperations transactions;
  private final JdbcAuthorizations authorizations;
  private final StringRedisTemplate redis;

  LegacyAuthorizationImport(
      JdbcTemplate db,
      TransactionOperations transactions,
      JdbcAuthorizations authorizations,
      StringRedisTemplate redis) {
    this.db = db;
    this.transactions = transactions;
    this.authorizations = authorizations;
    this.redis = redis;
  }

  @Override
  public void afterSingletonsInstantiated() {
    if (!exists(db, "SELECT 1 FROM g_oauth_upgrade WHERE pending")) return;
    retireIndex(AUTHORIZATIONS);
    retireIndex(TOKENS);
    redis.unlink(List.of(AUTHORIZATIONS, TOKENS));
    db.update("DELETE FROM g_oauth_upgrade WHERE pending");
  }

  private void retireIndex(String index) {
    boolean importLive =
        index.equals(AUTHORIZATIONS)
            && exists(db, "SELECT 1 FROM g_oauth_upgrade WHERE deadline > now()");
    try (var ids =
        redis.opsForSet().scan(index, ScanOptions.scanOptions().count(BATCH_SIZE).build())) {
      while (ids.hasNext()) {
        var batch = new ArrayList<String>(BATCH_SIZE);
        while (batch.size() < BATCH_SIZE && ids.hasNext()) batch.add(ids.next());
        if (importLive) importBatch(batch);
        var retired = new ArrayList<String>(2 * batch.size());
        for (String id : batch) {
          String key = index + ":" + id;
          retired.add(key);
          retired.add(key + ":phantom");
        }
        redis.unlink(retired);
      }
    }
  }

  private void importBatch(List<String> ids) {
    var readAt = Instant.now();
    var lifetimes =
        redis.executePipelined(
            (RedisCallback<Object>)
                connection -> {
                  for (String id : ids) {
                    connection
                        .keyCommands()
                        .pTtl((AUTHORIZATIONS + ":" + id).getBytes(StandardCharsets.UTF_8));
                  }
                  return null;
                });
    for (int i = 0; i < ids.size(); i++) {
      if (lifetimes.get(i) instanceof Long ttl && ttl > 0) {
        importOne(ids.get(i), readAt.plusMillis(Math.min(ttl, Duration.ofHours(1).toMillis())));
      }
    }
  }

  private void importOne(String id, Instant expiry) {
    String key = AUTHORIZATIONS + ":" + id;
    Object encoded = redis.opsForHash().get(key, "authorization");
    if (encoded == null) return;
    OAuth2Authorization grant;
    try {
      grant = AuthorizationPayload.decodeLegacy(encoded.toString());
      if (!id.equals(grant.getId())) return;
      UUID.fromString(grant.getPrincipalName());
      UUID.fromString(grant.getRegisteredClientId());
    } catch (IllegalStateException | IllegalArgumentException invalid) {
      LOGGER.warn("Discarding an unreadable legacy authorization");
      return;
    }
    transactions.executeWithoutResult(status -> {
      if (db.queryForList(
              "SELECT pending FROM g_oauth_upgrade WHERE deadline > now() FOR SHARE", Boolean.class)
          .isEmpty()) return;
      if (!eligible(grant)) return;
      var remaining = Duration.between(Instant.now(), expiry);
      if (remaining.isPositive()) authorizations.importLegacy(grant, remaining);
    });
  }

  private boolean eligible(OAuth2Authorization grant) {
    boolean needsConsent =
        grant.getAccessToken() != null || grant.getToken(OAuth2AuthorizationCode.class) != null;
    return exists(
        db,
        """
        SELECT 1 FROM g_public_profile u CROSS JOIN g_client c
        WHERE u.user_id=? AND NOT u.locked AND c.client_uid=?
        AND (NOT ? OR EXISTS (SELECT 1 FROM g_consent_contact a
             WHERE a.user_id=u.user_id AND a.client_uid=c.client_uid AND a.approved))
        """,
        UUID.fromString(grant.getPrincipalName()),
        UUID.fromString(grant.getRegisteredClientId()),
        needsConsent);
  }
}
