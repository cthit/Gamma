package it.chalmers.gamma.adapter.secondary.jdbc.oauth2;

import static org.junit.jupiter.api.Assertions.*;

import it.chalmers.gamma.adapter.secondary.jdbc.secret.EncryptedBytes;
import it.chalmers.gamma.app.oauth2.AuthorizationExpiry;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.security.oauth2.server.authorization.OAuth2Authorization;
import org.springframework.security.oauth2.server.authorization.OAuth2AuthorizationCode;
import org.springframework.security.oauth2.server.authorization.OAuth2TokenType;
import org.springframework.transaction.support.TransactionTemplate;

class AuthorizationStoreTest extends AuthorizationFixture {
  @Test
  void tokenLookupIsTypedAndDoesNotPersistRawCredentials() {
    var pending = issue(user, client);
    String code = pending.getToken(OAuth2AuthorizationCode.class).getToken().getTokenValue();
    String state = pending.getAttribute("state");
    assertEquals(
        pending.getId(),
        store.findByToken(state, new OAuth2TokenType("state")).orElseThrow().getId());
    assertEquals(
        pending.getId(),
        store.findByToken(code, new OAuth2TokenType("code")).orElseThrow().getId());
    assertTrue(store.findByToken(code, OAuth2TokenType.ACCESS_TOKEN).isEmpty());
    var grant = exchanged(pending);
    assertTrue(store.save(grant));
    var token = grant.getAccessToken().getToken().getTokenValue();
    assertEquals(
        pending.getId(),
        store.findByToken(token, OAuth2TokenType.ACCESS_TOKEN).orElseThrow().getId());
    assertEquals(
        pending.getId(),
        withinQueries(1, () -> store.findByToken(token, null)).orElseThrow().getId());
    var stored =
        db.queryForObject("SELECT row_to_json(a)::text FROM g_oauth_authorization a", String.class);
    var bytes = db.queryForObject("SELECT payload FROM g_oauth_authorization", byte[].class);
    var raw = new String(bytes, StandardCharsets.ISO_8859_1);
    for (String value : List.of(token, code, state, "OAuth2Authorization")) {
      assertFalse(stored.contains(value));
      assertFalse(raw.contains(value));
    }
    assertThrows(IllegalStateException.class, () -> AuthorizationPayload.decode(bytes));
    store.remove(pending);
    var issued = store.findByToken(token, null).orElseThrow();
    store.remove(issued);
    assertTrue(store.findByToken(token, null).isEmpty());
    assertTrue(store.findByToken(code, null).isEmpty());
    assertTrue(store.findByToken(state, null).isEmpty());
  }

  @Test
  void unreadableOrMismatchedGrantsAreRejectedWithoutAffectingOtherSessions() {
    var broken = issue(user, client);
    var other = issue(user, client);
    String code = broken.getToken(OAuth2AuthorizationCode.class).getToken().getTokenValue();
    db.update(
        "UPDATE g_oauth_authorization SET payload='corrupt' WHERE authorization_id=?",
        broken.getId());
    var readOnly = new TransactionTemplate(context.getBean(JdbcTransactionManager.class));
    readOnly.setReadOnly(true);
    readOnly.executeWithoutResult(status -> assertTrue(store.findById(broken.getId()).isEmpty()));
    assertTrue(store.findByToken(code, null).isEmpty());
    assertEquals(
        0,
        db.queryForObject(
            "SELECT count(*) FROM g_oauth_authorization WHERE authorization_id=?",
            Integer.class,
            broken.getId()));
    assertFalse(store.save(exchanged(broken)));

    var encrypted = new EncryptedBytes(secret, "Gamma OAuth authorization v1");
    for (byte[] invalid : List.of(new byte[] {1, 2, 3}, AuthorizationPayload.encode(other))) {
      var grant = issue(user, client);
      var revision =
          db.queryForObject(
              "SELECT revision FROM g_oauth_authorization WHERE authorization_id=?",
              UUID.class,
              grant.getId());
      db.update(
          "UPDATE g_oauth_authorization SET payload=? WHERE authorization_id=?",
          encrypted.encrypt(revision, invalid),
          grant.getId());
      assertTrue(store.findById(grant.getId()).isEmpty());
      assertFalse(store.save(exchanged(grant)));
    }
    assertTrue(store.findById(other.getId()).isPresent());
    assertEquals(1, db.queryForObject("SELECT count(*) FROM g_oauth_authorization", Integer.class));
  }

  @Test
  void invalidationKeepsTheStoredTokensAndNeverAddsOne() {
    var pending = issue(user, client);
    assertFalse(store.invalidate(code(user, client)));
    assertFalse(store.invalidate(exchanged(pending)));
    assertTrue(store.save(exchanged(pending)));
    var issued = store.findById(pending.getId()).orElseThrow();
    var token = issued.getAccessToken().getToken();
    assertFalse(store.invalidate(exchanged(issued)));
    var revoked = OAuth2Authorization.from(issued).invalidate(token).build();
    assertTrue(store.invalidate(revoked));
    assertFalse(store.invalidate(revoked));
    assertFalse(store.save(exchanged(issued)));
    var stored =
        store.findByToken(token.getTokenValue(), OAuth2TokenType.ACCESS_TOKEN).orElseThrow();
    assertTrue(stored.getAccessToken().isInvalidated());
    db.update("UPDATE g_oauth_authorization SET expires_at=statement_timestamp()");
    assertFalse(store.invalidate(stored));
  }

  @Test
  void aCorruptLookupIndexCannotReturnAnotherToken() {
    var first = issue(user, client);
    var second = issue(user, client);
    db.update(
        "UPDATE g_oauth_authorization SET token_hashes=(SELECT token_hashes FROM g_oauth_authorization WHERE authorization_id=?) WHERE authorization_id=?",
        first.getId(),
        second.getId());
    String code = first.getToken(OAuth2AuthorizationCode.class).getToken().getTokenValue();
    assertTrue(store.findByToken(code, null).isEmpty());
    store.remove(first);
    assertTrue(store.findByToken(code, null).isEmpty());
    assertTrue(store.findById(second.getId()).isPresent());
  }

  @Test
  void withdrawalRejectsInFlightExchangesEvenAfterReapproval() {
    var other = client("Other", null);
    var pending = issue(user, client);
    var second = issue(user, client);
    assertTrue(store.save(exchanged(second)));
    var anotherClient = issue(user, other);
    var otherUser = issue(hidden, client);
    store.revokeApproval(user, client);
    store.revokeApproval(user, client);
    var fresh = issue(user, client);
    assertFalse(store.save(exchanged(pending)));
    assertFalse(store.save(pending));
    assertTrue(store.findById(second.getId()).isEmpty());
    for (var kept : List.of(anotherClient, otherUser, fresh))
      assertTrue(store.findById(kept.getId()).isPresent());
  }

  @Test
  void concurrentExchangesCannotBothConsumeTheSameRevision() throws Exception {
    var pending = issue(user, client);
    var start = new CyclicBarrier(2);
    Callable<Boolean> exchange =
        () -> {
          var changed = exchanged(pending);
          start.await(5, TimeUnit.SECONDS);
          return store.save(changed);
        };
    try (var pool = Executors.newFixedThreadPool(2)) {
      var first = pool.submit(exchange);
      var second = pool.submit(exchange);
      assertNotEquals(first.get(10, TimeUnit.SECONDS), second.get(10, TimeUnit.SECONDS));
    }
  }

  @Test
  void rollbackPreservesTheOldGrantAndDropsUncommittedIssuance() {
    var old = issue(user, client);
    var fresh = code(user, client);
    transactions.executeWithoutResult(status -> {
      store.revokeApproval(user, client);
      assertTrue(store.findById(old.getId()).isEmpty());
      assertTrue(store.save(fresh));
      status.setRollbackOnly();
    });
    assertTrue(store.findById(old.getId()).isPresent());
    assertTrue(store.findById(fresh.getId()).isEmpty());
  }

  @Test
  void accountAndOwnedClientDeletionCascadeInTheSameTransaction() {
    var owned = client("Student", user);
    var ownersGrant = issue(user, client);
    var studentGrant = issue(hidden, owned);
    var unrelated = issue(hidden, client);
    db.update("DELETE FROM g_user WHERE user_id=?", user.value());
    assertTrue(store.findById(ownersGrant.getId()).isEmpty());
    assertTrue(store.findById(studentGrant.getId()).isEmpty());
    assertTrue(store.findById(unrelated.getId()).isPresent());
    db.update("DELETE FROM g_client WHERE client_uid=?", client.value());
    assertTrue(store.findById(unrelated.getId()).isEmpty());
  }

  @Test
  void expiryUsesBoundedStatementsAndLeavesTheRemainingBacklogForTheNextRun() {
    db.update(
        """
        INSERT INTO g_oauth_authorization(authorization_id,revision,user_id,client_uid,token_hashes,payload,expires_at)
        SELECT n::text,gen_random_uuid(),?,?,ARRAY[]::text[],''::bytea,now()-n*interval '1 second'
        FROM generate_series(1,10001) n
        """,
        user.value(),
        client.value());
    var expiry = new AuthorizationExpiry(store);
    withinQueries(
        20,
        () -> {
          expiry.expire();
          return true;
        });
    assertEquals(
        List.of("1"),
        db.queryForList("SELECT authorization_id FROM g_oauth_authorization", String.class));
    assertEquals(1, withinQueries(1, () -> store.removeExpired(500)));
  }

  @Test
  void expiryMakesProgressWhileARevocationHoldsAnExpiredGrant() {
    var held = issue(user, client);
    var available = issue(user, client);
    db.update("UPDATE g_oauth_authorization SET expires_at=now()-INTERVAL '1 minute'");
    var live = issue(user, client);
    try (var tasks = Executors.newVirtualThreadPerTaskExecutor()) {
      transactions.executeWithoutResult(status -> {
        db.queryForObject(
            "SELECT revision FROM g_oauth_authorization WHERE authorization_id=? FOR UPDATE",
            UUID.class,
            held.getId());
        var cleanup = tasks.submit(new AuthorizationExpiry(store)::expire);
        assertDoesNotThrow(() -> cleanup.get(5, TimeUnit.SECONDS));
        assertEquals(
            0,
            db.queryForObject(
                "SELECT count(*) FROM g_oauth_authorization WHERE authorization_id=?",
                Integer.class,
                available.getId()));
        assertEquals(
            2, db.queryForObject("SELECT count(*) FROM g_oauth_authorization", Integer.class));
      });
    }
    new AuthorizationExpiry(store).expire();
    assertEquals(
        List.of(live.getId()),
        db.queryForList("SELECT authorization_id FROM g_oauth_authorization", String.class));
  }

  @Test
  void accountRevocationAndExpiryRejectAlreadyLoadedGrants() {
    var revoked = issue(user, client);
    var other = issue(hidden, client);
    store.revokeUser(user);
    assertTrue(store.findById(revoked.getId()).isEmpty());
    assertFalse(store.save(exchanged(revoked)));
    assertTrue(store.findById(other.getId()).isPresent());
    var expired = issue(user, client);
    db.update("UPDATE g_oauth_authorization SET expires_at=now()");
    assertTrue(store.findById(expired.getId()).isEmpty());
    assertFalse(store.save(exchanged(expired)));
    new AuthorizationExpiry(store).expire();
    assertEquals(0, db.queryForObject("SELECT count(*) FROM g_oauth_authorization", Integer.class));
  }
}
