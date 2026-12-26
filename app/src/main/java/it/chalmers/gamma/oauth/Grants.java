package it.chalmers.gamma.oauth;

import static it.chalmers.gamma.oauth.GrantPolicy.client;
import static it.chalmers.gamma.oauth.GrantPolicy.person;

import it.chalmers.gamma.access.ClientUid;
import it.chalmers.gamma.access.UserId;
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

/**
 * What clients have been given for people. A grant begins as the question on the consent page, then
 * has a code, and then the tokens that the client exchanged the code for.
 *
 * <p>Spring saves a grant at each of these steps, after it read it at the step before. Someone else
 * may have changed or removed it in between, for example by using the same code. So each version of
 * a grant has a revision, and only the version that was read can be replaced.
 */
@Service
public class Grants implements OAuth2AuthorizationService, GrantRevocation {
  private static final Logger LOGGER = LoggerFactory.getLogger(Grants.class);

  private static final Duration LIFETIME = Duration.ofHours(1);
  private static final int EXPIRED_AT_ONCE = 500;
  private static final int MAX_ROUNDS = 20;

  /** The attribute of a grant that says which revision was read. */
  private static final String REVISION = "gamma.revision";

  private static final String SELECT =
      """
      SELECT authorization_id,revision,user_id,client_uid,payload FROM g_oauth_authorization
      WHERE expires_at > statement_timestamp() AND
      """;

  private final Db db;
  private final People people;
  private final GrantPolicy policy;
  private final GrantFormat format;

  Grants(Db db, People people, GrantPolicy policy, GrantFormat format) {
    this.db = db;
    this.people = people;
    this.policy = policy;
    this.format = format;
  }

  /** The lock makes this wait for someone who ends the sessions or retracts the approval. */
  @Override
  @Transactional
  public void save(OAuth2Authorization grant) {
    this.people.lock(person(grant));
    if (isRevoked(grant)) {
      saveRevocationIfUnchanged(grant);
      return;
    }
    this.policy.requireMayStore(grant);
    if (!store(grant)) throw GrantPolicy.refused();
  }

  /** Whether the client has just given back its token, or a code it did not use. */
  private static boolean isRevoked(OAuth2Authorization grant) {
    var newest =
        grant.getAccessToken() != null
            ? grant.getAccessToken()
            : grant.getToken(OAuth2AuthorizationCode.class);
    return newest != null && newest.isInvalidated();
  }

  /**
   * Always allowed. Does nothing if the grant changed since it was read, so that one which was
   * removed meanwhile does not come back.
   */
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

  /** False if the grant changed since it was read. */
  private boolean store(OAuth2Authorization grant) {
    UUID expectedRevision = grant.getAttribute(REVISION);
    if (expectedRevision != null) return replaceIfUnchanged(grant, expectedRevision);
    if (grant.getAccessToken() != null) return false;
    return insertIfAbsent(grant, LIFETIME);
  }

  /** False if there already is one with its id. */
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

  /** Null if there is none that still counts. */
  @Override
  @Snapshot
  public @Nullable OAuth2Authorization findById(String id) {
    return this.db
        .find(SELECT + "authorization_id=?", Stored::read, id)
        .flatMap(this::open)
        .filter(this.policy::isStillAuthorized)
        .orElse(null);
  }

  /** Null if there is none that still counts. */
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

  /** Empty if the content is damaged, or belongs to another row. */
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

  /**
   * Whether this person is asked to approve this client, on the consent page with this state. The
   * grant loses its state with the answer.
   */
  boolean hasPendingConsent(UserId person, ClientUid client, String state) {
    var grant = findByToken(state, new OAuth2TokenType(OAuth2ParameterNames.STATE));
    return grant != null && person(grant).equals(person) && client(grant).equals(client);
  }

  /** Does nothing if the grant changed since it was read. */
  @Override
  public void remove(OAuth2Authorization grant) {
    this.db.update(
        "DELETE FROM g_oauth_authorization WHERE authorization_id=? AND revision=?",
        grant.getId(),
        grant.getAttribute(REVISION));
  }

  @Override
  public void revokeAll(UserId user) {
    this.db.update("DELETE FROM g_oauth_authorization WHERE user_id=?", user);
  }

  void revoke(UserId user, ClientUid client) {
    this.db.update(
        "DELETE FROM g_oauth_authorization WHERE user_id=? AND client_uid=?", user, client);
  }

  /** Each round is a short transaction of its own. What is left waits for the next time. */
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
