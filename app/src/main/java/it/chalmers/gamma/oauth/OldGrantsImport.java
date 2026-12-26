package it.chalmers.gamma.oauth;

import it.chalmers.gamma.platform.db.Db;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.ScanOptions;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.security.oauth2.server.authorization.OAuth2Authorization;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionOperations;

/**
 * Moves the grants of version 18 from Redis to the database, the first time Gamma starts after the
 * upgrade. It is done before Gamma answers anyone, so nobody has to sign in to a client again.
 *
 * <p>The migration left a row in {@code g_oauth_upgrade}, which is deleted when everything is
 * moved. Grants lived for an hour, so an hour after the migration the rest is only thrown away. If
 * Gamma stops halfway, the next start begins again, and skips what already is in the database.
 *
 * <p>In Redis there is a set with the ids of all grants and a hash for each of them, and the same
 * for the tokens that grants were looked up by. Ids stayed in the sets after the hash had expired.
 */
@Component
class OldGrantsImport implements SmartInitializingSingleton {
  private static final Logger LOGGER = LoggerFactory.getLogger(OldGrantsImport.class);

  private static final String GRANTS = "gamma-authorization";
  private static final String TOKENS = "rawToken";
  private static final int BATCH = 256;
  private static final Duration LONGEST_LIFETIME = Duration.ofHours(1);

  private final Db db;
  private final TransactionOperations transactions;
  private final Grants grants;
  private final StringRedisTemplate redis;

  OldGrantsImport(
      Db db, TransactionOperations transactions, Grants grants, StringRedisTemplate redis) {
    this.db = db;
    this.transactions = transactions;
    this.grants = grants;
    this.redis = redis;
  }

  @Override
  public void afterSingletonsInstantiated() {
    if (!this.db.exists("SELECT 1 FROM g_oauth_upgrade WHERE pending")) return;
    boolean importWindowOpen =
        this.db.exists("SELECT 1 FROM g_oauth_upgrade WHERE deadline > now()");
    removeLegacyEntries(GRANTS, importWindowOpen);
    removeLegacyEntries(TOKENS, false);
    this.redis.unlink(List.of(GRANTS, TOKENS));
    this.db.update("DELETE FROM g_oauth_upgrade WHERE pending");
  }

  /** Goes through a set, a batch at a time, and removes the hashes that belong to it. */
  private void removeLegacyEntries(String set, boolean moveGrants) {
    try (var ids =
        this.redis.opsForSet().scan(set, ScanOptions.scanOptions().count(BATCH).build())) {
      while (ids.hasNext()) {
        var batch = new ArrayList<String>(BATCH);
        while (batch.size() < BATCH && ids.hasNext()) batch.add(ids.next());
        if (moveGrants) importUnexpiredGrants(batch);
        var keys = new ArrayList<String>(2 * batch.size());
        for (String id : batch) {
          keys.add(set + ":" + id);
          keys.add(set + ":" + id + ":phantom");
        }
        this.redis.unlink(keys);
      }
    }
  }

  private void importUnexpiredGrants(List<String> ids) {
    var now = Instant.now();
    var lifetimes = lifetimes(ids);
    for (int i = 0; i < ids.size(); i++) {
      // Negative if the grant is gone, or never expires, which no real one did.
      if (lifetimes.get(i) instanceof Long millis && millis > 0) {
        importGrant(ids.get(i), now.plusMillis(Math.min(millis, LONGEST_LIFETIME.toMillis())));
      }
    }
  }

  private List<Object> lifetimes(List<String> ids) {
    return this.redis.executePipelined(
        (RedisCallback<Object>)
            connection -> {
              for (String id : ids) {
                connection.keyCommands().pTtl((GRANTS + ":" + id).getBytes(StandardCharsets.UTF_8));
              }
              return null;
            });
  }

  private void importGrant(String id, Instant expiry) {
    var stored = this.redis.opsForHash().get(GRANTS + ":" + id, "authorization");
    if (stored == null) return;
    OAuth2Authorization grant;
    try {
      grant = GrantFormat.deserialize(Base64.getDecoder().decode(stored.toString()));
      if (!id.equals(grant.getId())) return;
      GrantPolicy.person(grant);
      GrantPolicy.client(grant);
    } catch (IllegalStateException | IllegalArgumentException unreadable) {
      LOGGER.warn("Discarding an unreadable legacy authorization");
      return;
    }
    this.transactions.executeWithoutResult(transaction -> {
      if (!lockOpenImportWindow() || !isUsable(grant)) return;
      var remaining = Duration.between(Instant.now(), expiry);
      if (remaining.isPositive()) this.grants.insertIfAbsent(grant, remaining);
    });
  }

  /** Asked again for each grant. The lock keeps the answer true until the grant is stored. */
  private boolean lockOpenImportWindow() {
    return this.db
        .find("SELECT 1 FROM g_oauth_upgrade WHERE deadline > now() FOR SHARE", row -> true)
        .isPresent();
  }

  /** The client and the account may be gone, and the approval may have been retracted. */
  private boolean isUsable(OAuth2Authorization grant) {
    return this.db.exists(
        """
        SELECT 1 FROM g_public_profile u CROSS JOIN g_client_summary c
        WHERE u.user_id=? AND NOT u.locked AND c.client_uid=?
          AND (? OR EXISTS (SELECT 1 FROM g_user_approval a
                                WHERE a.user_id=u.user_id AND a.client_uid=c.client_uid))
        """,
        GrantPolicy.person(grant),
        GrantPolicy.client(grant),
        GrantPolicy.isAwaitingConsent(grant));
  }
}
