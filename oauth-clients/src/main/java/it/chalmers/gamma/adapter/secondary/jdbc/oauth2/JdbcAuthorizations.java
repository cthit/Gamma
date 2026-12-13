package it.chalmers.gamma.adapter.secondary.jdbc.oauth2;

import static it.chalmers.gamma.adapter.secondary.jdbc.JdbcRows.*;

import it.chalmers.gamma.adapter.secondary.jdbc.secret.EncryptedBytes;
import it.chalmers.gamma.adapter.secondary.jdbc.secret.MasterSecret;
import it.chalmers.gamma.app.client.domain.ClientUid;
import it.chalmers.gamma.app.oauth2.AuthorizationExpiry;
import it.chalmers.gamma.app.oauth2.AuthorizationRevocations;
import it.chalmers.gamma.app.user.domain.UserId;
import it.chalmers.gamma.security.oauth2.GammaAuthorizationRepository;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.oauth2.server.authorization.OAuth2Authorization;
import org.springframework.security.oauth2.server.authorization.OAuth2TokenType;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.support.TransactionSynchronizationManager;

@Repository
public class JdbcAuthorizations
    implements GammaAuthorizationRepository, AuthorizationRevocations, AuthorizationExpiry.Grants {
  private static final Logger LOGGER = LoggerFactory.getLogger(JdbcAuthorizations.class);
  private static final String REVISION = JdbcAuthorizations.class.getName() + ".revision";
  private static final String ACTIVE =
      """
      SELECT authorization_id,revision,user_id,client_uid,payload FROM g_oauth_authorization
       WHERE expires_at > statement_timestamp() AND
      """;
  private final JdbcTemplate db;
  private final EncryptedBytes payload;

  public JdbcAuthorizations(JdbcTemplate db, MasterSecret secret) {
    this.db = db;
    this.payload = new EncryptedBytes(secret, "Gamma OAuth authorization v1");
  }

  @Override
  public boolean save(OAuth2Authorization authorization) {
    UUID previous = authorization.getAttribute(REVISION);
    if (previous == null && authorization.getAccessToken() != null) return false;
    return persist(authorization, previous, Duration.ofHours(1));
  }

  @Override
  public boolean invalidate(OAuth2Authorization authorization) {
    UUID previous = authorization.getAttribute(REVISION);
    if (previous == null) return false;
    UUID revision = UUID.randomUUID();
    return db.update(
            """
            UPDATE g_oauth_authorization SET revision=?,payload=?
            WHERE authorization_id=? AND revision=? AND user_id=? AND client_uid=?
              AND expires_at>statement_timestamp() AND token_hashes @> ?::text[]
            """,
            revision,
            payload.encrypt(revision, AuthorizationPayload.encode(authorization)),
            authorization.getId(),
            previous,
            UUID.fromString(authorization.getPrincipalName()),
            UUID.fromString(authorization.getRegisteredClientId()),
            AuthorizationTokens.hashes(authorization))
        == 1;
  }

  boolean importLegacy(OAuth2Authorization authorization, Duration remaining) {
    return persist(authorization, null, remaining);
  }

  private boolean persist(
      OAuth2Authorization authorization, @Nullable UUID previous, Duration lifetime) {
    UUID revision = UUID.randomUUID();
    var user = UUID.fromString(authorization.getPrincipalName());
    var client = UUID.fromString(authorization.getRegisteredClientId());
    var encrypted = payload.encrypt(revision, AuthorizationPayload.encode(authorization));
    var hashes = AuthorizationTokens.hashes(authorization);
    if (previous == null) {
      return db.update(
              """
              INSERT INTO g_oauth_authorization (authorization_id,revision,user_id,client_uid,token_hashes,payload,expires_at)
              VALUES (?,?,?,?,?,?,statement_timestamp()+? * INTERVAL '1 millisecond')
              ON CONFLICT (authorization_id) DO NOTHING
              """,
              authorization.getId(),
              revision,
              user,
              client,
              hashes,
              encrypted,
              lifetime.toMillis())
          == 1;
    }
    return db.update(
            """
            UPDATE g_oauth_authorization SET revision=?,token_hashes=?,payload=?,expires_at=statement_timestamp()+INTERVAL '1 hour'
            WHERE authorization_id=? AND revision=? AND user_id=? AND client_uid=? AND expires_at>statement_timestamp()
            """,
            revision,
            hashes,
            encrypted,
            authorization.getId(),
            previous,
            user,
            client)
        == 1;
  }

  @Override
  public Optional<OAuth2Authorization> findById(String id) {
    return one(db, ACTIVE + "authorization_id=?", StoredGrant::read, id).flatMap(this::decode);
  }

  @Override
  public Optional<OAuth2Authorization> findByToken(String token, @Nullable OAuth2TokenType type) {
    String[] lookup = AuthorizationTokens.hashes(token, type);
    if (lookup.length == 0) return Optional.empty();
    var candidates =
        db.query(ACTIVE + "token_hashes && ?::text[]", StoredGrant::read, (Object) lookup);
    if (candidates.size() != 1) return Optional.empty();
    return decode(candidates.getFirst())
        .filter(grant -> AuthorizationTokens.matches(grant, token, type));
  }

  private record StoredGrant(
      String id, UUID revision, String user, String client, byte[] ciphertext) {
    static StoredGrant read(ResultSet row, int index) throws SQLException {
      return new StoredGrant(
          row.getString("authorization_id"),
          uuid(row, "revision"),
          row.getString("user_id"),
          row.getString("client_uid"),
          row.getBytes("payload"));
    }
  }

  private Optional<OAuth2Authorization> decode(StoredGrant stored) {
    try {
      var grant =
          AuthorizationPayload.decode(payload.decrypt(stored.revision(), stored.ciphertext()));
      if (stored.id().equals(grant.getId())
          && stored.user().equals(grant.getPrincipalName())
          && stored.client().equals(grant.getRegisteredClientId())) {
        return Optional.of(
            OAuth2Authorization.from(grant).attribute(REVISION, stored.revision()).build());
      }
    } catch (IllegalStateException | IllegalArgumentException | ClassCastException incompatible) {
      LOGGER.warn("Discarding an unreadable OAuth authorization");
    }
    if (!TransactionSynchronizationManager.isCurrentTransactionReadOnly()) {
      deleteRevision(stored.id(), stored.revision());
    }
    return Optional.empty();
  }

  @Override
  public void remove(OAuth2Authorization authorization) {
    UUID revision = authorization.getAttribute(REVISION);
    if (revision != null) deleteRevision(authorization.getId(), revision);
  }

  private void deleteRevision(String id, UUID revision) {
    db.update(
        "DELETE FROM g_oauth_authorization WHERE authorization_id=? AND revision=?", id, revision);
  }

  @Override
  public void revokeApproval(UserId user, ClientUid client) {
    db.update(
        "DELETE FROM g_oauth_authorization WHERE user_id=? AND client_uid=?",
        user.value(),
        client.value());
  }

  @Override
  public void revokeUser(UserId user) {
    db.update("DELETE FROM g_oauth_authorization WHERE user_id=?", user.value());
  }

  @Override
  public int removeExpired(int limit) {
    return db.update(
        """
        WITH expired AS (
          SELECT authorization_id FROM g_oauth_authorization
          WHERE expires_at <= statement_timestamp()
          ORDER BY expires_at, authorization_id
          LIMIT ? FOR UPDATE SKIP LOCKED
        )
        DELETE FROM g_oauth_authorization a USING expired e
        WHERE a.authorization_id=e.authorization_id
        """,
        limit);
  }
}
