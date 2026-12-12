package it.chalmers.gamma.adapter.secondary.jdbc.client;

import static it.chalmers.gamma.adapter.secondary.jdbc.JdbcRows.*;

import it.chalmers.gamma.adapter.secondary.jdbc.Texts;
import it.chalmers.gamma.adapter.secondary.jdbc.apikey.ApiKeyRepositoryAdapter;
import it.chalmers.gamma.adapter.secondary.jdbc.supergroup.SuperGroupRepositoryAdapter;
import it.chalmers.gamma.app.apikey.domain.ApiKeyId;
import it.chalmers.gamma.app.apikey.domain.ApiKeyRepository;
import it.chalmers.gamma.app.apikey.domain.ApiKeyToken;
import it.chalmers.gamma.app.client.domain.Client;
import it.chalmers.gamma.app.client.domain.ClientId;
import it.chalmers.gamma.app.client.domain.ClientOwnerOfficial;
import it.chalmers.gamma.app.client.domain.ClientRedirectUrl;
import it.chalmers.gamma.app.client.domain.ClientRepository;
import it.chalmers.gamma.app.client.domain.ClientSecret;
import it.chalmers.gamma.app.client.domain.ClientUid;
import it.chalmers.gamma.app.client.domain.ClientUserOwner;
import it.chalmers.gamma.app.client.domain.Scope;
import it.chalmers.gamma.app.client.domain.restriction.ClientRestriction;
import it.chalmers.gamma.app.client.domain.restriction.ClientRestrictionId;
import it.chalmers.gamma.app.common.Email;
import it.chalmers.gamma.app.common.PrettyName;
import it.chalmers.gamma.app.common.Text;
import it.chalmers.gamma.app.oauth2.AuthorizationRevocations;
import it.chalmers.gamma.app.user.domain.UserId;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
@Transactional
public class ClientRepositoryAdapter implements ClientRepository {
  private final JdbcTemplate db;
  private final ApiKeyRepository keys;
  private final AuthorizationRevocations authorizations;

  public ClientRepositoryAdapter(
      JdbcTemplate db, ApiKeyRepository keys, AuthorizationRevocations authorizations) {
    this.db = db;
    this.keys = keys;
    this.authorizations = authorizations;
  }

  private static final String SELECT =
      """
      SELECT c.client_uid, c.client_id, c.client_secret, c.redirect_uri, c.pretty_name, c.official,
             c.created_by, t.sv, t.en, cr.restriction_id,
             ARRAY(SELECT scope FROM g_client_scope cs WHERE cs.client_uid = c.client_uid) AS scopes,
             %s
        FROM g_client c
        JOIN g_text t ON t.text_id = c.description
        LEFT JOIN g_client_api_key ck ON ck.client_uid = c.client_uid
        LEFT JOIN (%s) ON k.api_key_id = ck.api_key_id
        LEFT JOIN g_client_restriction cr ON cr.client_uid = c.client_uid
      """
          .formatted(ApiKeyRepositoryAdapter.COLUMNS, ApiKeyRepositoryAdapter.FROM);

  private Client read(ResultSet r, int n) throws SQLException {
    UUID id = uuid(r, "client_uid");
    var scopes =
        Arrays.stream((String[]) r.getArray("scopes").getArray()).map(Scope::valueOf).toList();
    var restriction = uuid(r, "restriction_id");
    return new Client(
        new ClientUid(id),
        new ClientId(r.getString("client_id")),
        new ClientSecret(r.getString("client_secret")),
        new ClientRedirectUrl(r.getString("redirect_uri")),
        new PrettyName(r.getString("pretty_name")),
        new Text(r.getString("sv"), r.getString("en")),
        scopes,
        uuid(r, "api_key_id") == null ? null : ApiKeyRepositoryAdapter.read(r, n),
        r.getBoolean("official")
            ? new ClientOwnerOfficial()
            : new ClientUserOwner(new UserId(uuid(r, "created_by"))),
        restriction == null ? null : restriction(id, restriction));
  }

  private ClientRestriction restriction(UUID client, UUID restriction) {
    var groups =
        db.query(
            "SELECT "
                + SuperGroupRepositoryAdapter.COLUMNS
                + " FROM "
                + SuperGroupRepositoryAdapter.FROM
                + " JOIN g_client_restriction_super_group rg ON rg.super_group_id=s.super_group_id WHERE rg.restriction_id=?",
            SuperGroupRepositoryAdapter::read,
            client);
    return new ClientRestriction(new ClientRestrictionId(restriction), groups);
  }

  @Override
  public void create(Client client) {
    var id = client.clientUid().value();
    try {
      db.update(
          """
          INSERT INTO g_client(client_uid,client_id,client_secret,redirect_uri,pretty_name,created_at,description,official,created_by)
          VALUES(?,?,?,?,?,now(),?,?,?)
          """,
          id,
          client.clientId().value(),
          client.clientSecret().value(),
          client.clientRedirectUrl().value(),
          client.prettyName().value(),
          Texts.insert(db, client.description()),
          client.owner() instanceof ClientOwnerOfficial,
          client.owner() instanceof ClientUserOwner owner ? owner.userId().value() : null);
      for (var scope : client.scopes())
        db.update(
            "INSERT INTO g_client_scope(client_uid,scope,created_at) VALUES(?,?,now())",
            id,
            scope.name());
      client
          .clientApiKey()
          .ifPresent(key -> {
            keys.create(key);
            db.update(
                "INSERT INTO g_client_api_key(client_uid,api_key_id,created_at) VALUES(?,?,now())",
                id,
                key.id().value());
          });
      client
          .restrictions()
          .ifPresent(restriction -> {
            db.update(
                "INSERT INTO g_client_restriction(client_uid,restriction_id,created_at) VALUES(?,?,now())",
                id,
                restriction.id().value());
            for (var group : restriction.superGroups())
              db.update(
                  "INSERT INTO g_client_restriction_super_group(restriction_id,super_group_id,created_at) VALUES(?,?,now())",
                  id,
                  group.id().value());
          });
    } catch (DataIntegrityViolationException e) {
      if (violates(e, "g_client_created_by_fkey")) throw new UserNotFoundRuntimeException();
      if (violates(e, "g_client_client_id_key")) throw new ClientIdAlreadyExistsRuntimeException();
      throw e;
    }
  }

  @Override
  public void rotateSecret(ClientUid id, ClientSecret secret) {
    requireUpdated(
        db.update(
            "UPDATE g_client SET client_secret=? WHERE client_uid=?", secret.value(), id.value()));
  }

  @Override
  public void delete(ClientUid id) throws ClientNotFoundException {
    var key =
        one(
            db,
            "SELECT api_key_id FROM g_client_api_key WHERE client_uid=?",
            (r, n) -> uuid(r, "api_key_id"),
            id.value());
    var text =
        one(
                db,
                "DELETE FROM g_client WHERE client_uid=? RETURNING description",
                (r, n) -> uuid(r, "description"),
                id.value())
            .orElseThrow(ClientNotFoundException::new);
    db.update("DELETE FROM g_text WHERE text_id=?", text);
    if (key.isPresent()) {
      try {
        keys.delete(new ApiKeyId(key.get()));
      } catch (ApiKeyRepository.ApiKeyNotFoundException ignored) {
      }
    }
    authorizations.revokeForClient(id.value().toString());
  }

  @Override
  public List<Client> getAll() {
    return db.query(SELECT, this::read);
  }

  @Override
  public List<Client> getAllUserClients(UserId id) {
    return db.query(SELECT + " WHERE c.created_by=?", this::read, id.value());
  }

  @Override
  public Optional<Client> get(ClientUid id) {
    return one(db, SELECT + " WHERE c.client_uid=?", this::read, id.value());
  }

  @Override
  public Optional<Client> get(ClientId id) {
    return one(db, SELECT + " WHERE c.client_id=?", this::read, id.value());
  }

  @Override
  public Optional<Client> getByApiKey(ApiKeyId id) {
    return one(db, SELECT + " WHERE k.api_key_id=?", this::read, id.value());
  }

  @Override
  public Optional<Client> getByApiKey(ApiKeyToken token) {
    return one(db, SELECT + " WHERE k.token=?", this::read, token.value());
  }

  @Override
  public void addClientApproval(UserId user, ClientUid client) {
    db.update(
        "INSERT INTO g_user_approval(user_id,client_uid,created_at) VALUES(?,?,now()) ON CONFLICT DO NOTHING",
        user.value(),
        client.value());
  }

  @Override
  public boolean isApprovedByUser(UserId user, ClientUid client) {
    return exists(
        db,
        "SELECT 1 FROM g_user_approval WHERE user_id=? AND client_uid=?",
        user.value(),
        client.value());
  }

  @Override
  public List<Client> getClientsByUserApproved(UserId id) {
    return db.query(
        SELECT + " JOIN g_user_approval ua ON ua.client_uid=c.client_uid WHERE ua.user_id=?",
        this::read,
        id.value());
  }

  @Override
  public void deleteUserApproval(ClientUid client, UserId user) {
    db.update(
        "DELETE FROM g_user_approval WHERE user_id=? AND client_uid=?",
        user.value(),
        client.value());
  }

  @Override
  public void rememberWithdrawnContact(UserId user, ClientUid client) {
    db.update(
        "INSERT INTO g_withdrawn_client_contact(user_id,client_uid) VALUES(?,?) ON CONFLICT DO NOTHING",
        user.value(),
        client.value());
  }

  @Override
  public void dismissWithdrawnContact(UserId user, ClientUid client) {
    db.update(
        "DELETE FROM g_withdrawn_client_contact WHERE user_id=? AND client_uid=?",
        user.value(),
        client.value());
  }

  @Override
  public List<Client> getWithdrawnContacts(UserId id) {
    return db.query(
        SELECT
            + " JOIN g_withdrawn_client_contact wc ON wc.client_uid=c.client_uid WHERE wc.user_id=?",
        this::read,
        id.value());
  }

  @Override
  public Optional<Email> getUserOwnerEmail(ClientUid id) {
    return one(
        db,
        "SELECT email FROM g_user JOIN g_client ON created_by=user_id WHERE client_uid=?",
        (r, n) -> new Email(r.getString(1)),
        id.value());
  }

  @Override
  public boolean isUserOwnerLocked(ClientUid id) {
    return exists(
        db,
        "SELECT 1 FROM g_user JOIN g_client ON created_by=user_id WHERE client_uid=? AND locked",
        id.value());
  }

  @Override
  public boolean lockForAuthorization(ClientUid id) {
    return one(
            db,
            "SELECT client_uid FROM g_client WHERE client_uid=? FOR SHARE",
            (r, n) -> uuid(r, "client_uid"),
            id.value())
        .isPresent();
  }
}
