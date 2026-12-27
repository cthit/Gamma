package it.chalmers.gamma.oauth;

import static it.chalmers.gamma.oauth.GrantPolicy.client;
import static it.chalmers.gamma.oauth.GrantPolicy.person;

import it.chalmers.gamma.access.ClientUid;
import it.chalmers.gamma.access.UserId;
import it.chalmers.gamma.clients.Clients;
import it.chalmers.gamma.people.People;
import it.chalmers.gamma.platform.db.Db;
import it.chalmers.gamma.platform.db.Row;
import it.chalmers.gamma.platform.db.Snapshot;
import it.chalmers.gamma.signin.GrantRevocation;
import java.time.Duration;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.oauth2.core.endpoint.OAuth2ParameterNames;
import org.springframework.security.oauth2.server.authorization.OAuth2Authorization;
import org.springframework.security.oauth2.server.authorization.OAuth2AuthorizationCode;
import org.springframework.security.oauth2.server.authorization.OAuth2AuthorizationService;
import org.springframework.security.oauth2.server.authorization.OAuth2TokenType;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class Grants implements OAuth2AuthorizationService, GrantRevocation {
  private static final Logger LOGGER = LoggerFactory.getLogger(Grants.class);

  private static final Duration LIFETIME = Duration.ofHours(1);
  private static final int EXPIRED_AT_ONCE = 500;
  private static final int MAX_ROUNDS = 20;

  private static final String REVISION = "gamma.revision";

  private static final String SELECT =
      """
      SELECT authorization_id,revision,user_id,client_uid,payload FROM g_oauth_authorization
      WHERE expires_at > statement_timestamp() AND
      """;

  private final Db db;
  private final People people;
  private final Clients clients;
  private final GrantPolicy policy;
  private final GrantFormat format;

  Grants(Db db, People people, Clients clients, GrantPolicy policy, GrantFormat format) {
    this.db = db;
    this.people = people;
    this.clients = clients;
    this.policy = policy;
    this.format = format;
  }

  @Override
  @Transactional
  public void save(OAuth2Authorization grant) {
    this.people.lock(person(grant));
    if (isRevoked(grant)) {
      saveRevocationIfUnchanged(grant);
      return;
    }
    this.policy.requireMayStore(grant);
    if (!store(grant)) throw GrantPolicy.refused(grant);
  }

  private static boolean isRevoked(OAuth2Authorization grant) {
    var newest =
        grant.getAccessToken() != null
            ? grant.getAccessToken()
            : grant.getToken(OAuth2AuthorizationCode.class);
    return newest != null && newest.isInvalidated();
  }

  private void saveRevocationIfUnchanged(OAuth2Authorization grant) {
    var revision = UUID.randomUUID();
    this.db.update(
        """
        UPDATE g_oauth_authorization SET revision=?,payload=?
        WHERE authorization_id=? AND revision=? AND user_id=? AND client_uid=?
          AND expires_at > statement_timestamp() AND token_hashes @> ?::text[]
        """,
        revision,
        this.format.write(revision, grant),
        grant.getId(),
        grant.getAttribute(REVISION),
        person(grant),
        client(grant),
        GrantFormat.hashes(grant));
  }

  private boolean store(OAuth2Authorization grant) {
    UUID expectedRevision = grant.getAttribute(REVISION);
    if (expectedRevision != null) return replaceIfUnchanged(grant, expectedRevision);
    if (grant.getAccessToken() != null) return false;
    return insertIfAbsent(grant, LIFETIME);
  }

  boolean insertIfAbsent(OAuth2Authorization grant, Duration lifetime) {
    var revision = UUID.randomUUID();
    return this.db.update(
            """
            INSERT INTO g_oauth_authorization(authorization_id,revision,user_id,client_uid,
                                              token_hashes,payload,expires_at)
            VALUES(?,?,?,?,?,?,statement_timestamp() + ? * INTERVAL '1 millisecond')
            ON CONFLICT (authorization_id) DO NOTHING
            """,
            grant.getId(),
            revision,
            person(grant),
            client(grant),
            GrantFormat.hashes(grant),
            this.format.write(revision, grant),
            lifetime.toMillis())
        == 1;
  }

  private boolean replaceIfUnchanged(OAuth2Authorization grant, UUID expectedRevision) {
    var revision = UUID.randomUUID();
    return this.db.update(
            """
            UPDATE g_oauth_authorization SET revision=?,token_hashes=?,payload=?,
                   expires_at=statement_timestamp() + ? * INTERVAL '1 millisecond'
            WHERE authorization_id=? AND revision=? AND user_id=? AND client_uid=?
              AND expires_at > statement_timestamp()
            """,
            revision,
            GrantFormat.hashes(grant),
            this.format.write(revision, grant),
            LIFETIME.toMillis(),
            grant.getId(),
            expectedRevision,
            person(grant),
            client(grant))
        == 1;
  }

  @Override
  @Snapshot
  public @Nullable OAuth2Authorization findById(String id) {
    return this.db
        .find(SELECT + "authorization_id=?", Stored::read, id)
        .flatMap(this::open)
        .filter(this.policy::isStillAuthorized)
        .orElse(null);
  }

  @Override
  @Snapshot
  public @Nullable OAuth2Authorization findByToken(String token, @Nullable OAuth2TokenType type) {
    var found =
        this.db.list(
            SELECT + "token_hashes && ?::text[]", Stored::read, GrantFormat.hashes(token, type));
    if (found.size() != 1) return null;
    return open(found.getFirst())
        .filter(grant -> GrantFormat.has(grant, token, type))
        .filter(this.policy::isStillAuthorized)
        .orElse(null);
  }

  private record Stored(String id, UUID revision, UserId person, ClientUid client, byte[] content) {
    private static Stored read(Row row) {
      return new Stored(
          row.text("authorization_id"),
          row.uuid("revision"),
          new UserId(row.uuid("user_id")),
          new ClientUid(row.uuid("client_uid")),
          row.bytes("payload"));
    }
  }

  private Optional<OAuth2Authorization> open(Stored stored) {
    try {
      var grant = this.format.read(stored.revision(), stored.content());
      if (stored.id().equals(grant.getId())
          && stored.person().equals(person(grant))
          && stored.client().equals(client(grant))) {
        return Optional.of(
            OAuth2Authorization.from(grant).attribute(REVISION, stored.revision()).build());
      }
    } catch (IllegalStateException | IllegalArgumentException | ClassCastException unreadable) {
      LOGGER.warn("Ignoring an unreadable OAuth authorization");
    }
    return Optional.empty();
  }

  boolean hasPendingConsent(UserId person, ClientUid client, String state) {
    var grant = findByToken(state, new OAuth2TokenType(OAuth2ParameterNames.STATE));
    return grant != null && person(grant).equals(person) && client(grant).equals(client);
  }

  @Override
  public void remove(OAuth2Authorization grant) {
    this.db.update(
        "DELETE FROM g_oauth_authorization WHERE authorization_id=? AND revision=?",
        grant.getId(),
        grant.getAttribute(REVISION));
  }

  @Override
  @Transactional(propagation = Propagation.MANDATORY)
  public void revokeAll(UserId user) {
    var affected =
        this.db.list(
            "SELECT DISTINCT client_uid FROM g_oauth_authorization WHERE user_id=?",
            row -> new ClientUid(row.uuid("client_uid")),
            user);
    if (affected.isEmpty()) return;
    this.clients.lockForGrantRevocation(affected);
    this.db.update("DELETE FROM g_oauth_authorization WHERE user_id=?", user);
  }

  void revoke(UserId user, ClientUid client) {
    this.db.update(
        "DELETE FROM g_oauth_authorization WHERE user_id=? AND client_uid=?", user, client);
  }

  @Scheduled(timeUnit = TimeUnit.MINUTES, fixedDelay = 1)
  @Transactional(propagation = Propagation.NEVER)
  public void removeExpired() {
    for (int round = 0; round < MAX_ROUNDS; round++) {
      int removed =
          this.db.update(
              """
              WITH expired AS (
                SELECT authorization_id FROM g_oauth_authorization
                WHERE expires_at <= statement_timestamp()
                ORDER BY expires_at,authorization_id
                LIMIT ? FOR UPDATE SKIP LOCKED
              )
              DELETE FROM g_oauth_authorization a USING expired e
              WHERE a.authorization_id=e.authorization_id
              """,
              EXPIRED_AT_ONCE);
      if (removed < EXPIRED_AT_ONCE) return;
    }
  }
}
