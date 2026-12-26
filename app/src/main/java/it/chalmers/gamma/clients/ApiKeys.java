package it.chalmers.gamma.clients;

import it.chalmers.gamma.access.ApiKeyId;
import it.chalmers.gamma.access.ApiKeyType;
import it.chalmers.gamma.access.Caller;
import it.chalmers.gamma.access.ClientUid;
import it.chalmers.gamma.platform.Refusal;
import it.chalmers.gamma.platform.Text;
import it.chalmers.gamma.platform.Tokens;
import it.chalmers.gamma.platform.Tokens.CharacterTypes;
import it.chalmers.gamma.platform.db.Db;
import it.chalmers.gamma.platform.db.Row;
import it.chalmers.gamma.platform.db.Texts;
import java.util.List;
import java.util.Optional;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The keys that other services call the public API with.
 *
 * <p>Administrators make most of them. The key of a client is made and deleted together with the
 * client, and its owner may see it and give it a new token.
 */
@Service
public class ApiKeys {
  /** Those that administrators make. */
  public static final List<ApiKeyType> TYPES =
      List.of(ApiKeyType.ACCOUNT_SCAFFOLD, ApiKeyType.INFO, ApiKeyType.ALLOW_LIST);

  /** What a service calls with. Only a hash of the token is stored, so it can't be shown again. */
  public record Credentials(ApiKeyId id, String token) {
    /** Without the token, which must not end up in a log. */
    @Override
    public String toString() {
      return "Credentials[" + this.id + "]";
    }
  }

  private static final String SELECT =
      "SELECT " + ApiKey.COLUMNS + " FROM g_api_key k JOIN g_text kt ON kt.text_id=k.description";

  private final Db db;
  private final Texts texts;
  private final ApiKeySettings settings;
  private final PasswordEncoder passwords;

  ApiKeys(Db db, Texts texts, ApiKeySettings settings, PasswordEncoder passwords) {
    this.db = db;
    this.texts = texts;
    this.settings = settings;
    this.passwords = passwords;
  }

  public List<ApiKey> list() {
    return this.db.list(SELECT, ApiKey::read);
  }

  ApiKey get(ApiKeyId id) {
    requireAdminOrOwner(id);
    return this.db
        .find(SELECT + " WHERE k.api_key_id=?", ApiKey::read, id)
        .orElseThrow(ApiKey::notFound);
  }

  /** Whoever may manage the client may see it. Empty if the client has none. */
  Optional<ApiKey> of(ClientUid client) {
    return this.db.find(
        SELECT + " JOIN g_client_api_key c USING(api_key_id) WHERE c.client_uid=?",
        ApiKey::read,
        client);
  }

  private void requireAdminOrOwner(ApiKeyId id) {
    if (Caller.isAdmin()) return;
    boolean isOwner =
        this.db.exists(
            """
            SELECT 1 FROM g_client_api_key k JOIN g_client c USING(client_uid)
            WHERE k.api_key_id=? AND c.created_by=? AND NOT c.official
            """,
            id,
            Caller.me());
    if (!isOwner) throw Refusal.denied();
  }

  /** {@code type} is one of {@link #TYPES}. */
  @Transactional
  public Credentials create(String prettyName, Text description, ApiKeyType type) {
    var key = new Credentials(ApiKeyId.generate(), newToken());
    add(key, prettyName, description, type);
    if (ApiKeySettings.has(type)) this.settings.addEmpty(key.id());
    return key;
  }

  @Transactional
  public Credentials createFor(ClientUid client, String clientName) {
    var key = new Credentials(ApiKeyId.generate(), newToken());
    addFor(client, clientName, key);
    return key;
  }

  @Transactional
  public void addFor(ClientUid client, String clientName, Credentials key) {
    var description =
        new Text("Api nyckel för klienten: " + clientName, "Api key for client: " + clientName);
    add(key, clientName, description, ApiKeyType.CLIENT);
    this.db.update(
        "INSERT INTO g_client_api_key(client_uid,api_key_id,created_at) VALUES(?,?,now())",
        client,
        key.id());
  }

  private void add(Credentials key, String prettyName, Text description, ApiKeyType type) {
    this.db.update(
        """
        INSERT INTO g_api_key(api_key_id,token,pretty_name,key_type,description,version,
                              created_at,updated_at)
        VALUES(?,?,?,?,?,0,now(),now())
        """,
        key.id(),
        this.passwords.encode(key.token()),
        prettyName,
        type,
        this.texts.add(description));
  }

  /** Gives it a new token. The old one stops working at once. */
  Credentials reset(ApiKeyId id) {
    requireAdminOrOwner(id);
    var key = new Credentials(id, newToken());
    int changed =
        this.db.update(
            "UPDATE g_api_key SET token=? WHERE api_key_id=?",
            this.passwords.encode(key.token()),
            id);
    if (changed == 0) throw ApiKey.notFound();
    return key;
  }

  private static String newToken() {
    return Tokens.generate(
        32, CharacterTypes.LOWERCASE, CharacterTypes.UPPERCASE, CharacterTypes.NUMBERS);
  }

  void delete(ApiKeyId id) {
    if (this.db.update("DELETE FROM g_api_key WHERE api_key_id=?", id) == 0) {
      throw ApiKey.notFound();
    }
  }

  /** The service that calls with these credentials, or empty if they are not right. */
  Optional<Caller.Service> check(Credentials key) {
    return this.db
        .find(
            """
            SELECT k.api_key_id,k.token,k.key_type,c.client_uid
            FROM g_api_key k LEFT JOIN g_client_api_key c USING(api_key_id)
            WHERE k.api_key_id=?
            """,
            Stored::read,
            key.id())
        .filter(stored -> this.passwords.matches(key.token(), stored.tokenHash()))
        .map(Stored::service)
        .filter(service -> service.keyType() != ApiKeyType.CLIENT || service.client().isPresent());
  }

  private record Stored(String tokenHash, Caller.Service service) {
    private static Stored read(Row row) {
      return new Stored(
          row.text("token"),
          new Caller.Service(
              new ApiKeyId(row.uuid("api_key_id")),
              row.one(ApiKeyType.class, "key_type"),
              Optional.ofNullable(row.uuid("client_uid")).map(ClientUid::new)));
    }
  }
}
