package it.chalmers.gamma.testing;

import java.util.Base64;
import java.util.Locale;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

/**
 * Puts the starting point of a test straight into the database, so that a test of one feature does
 * not depend on the code of another.
 */
public final class Given {

  /** The password of every {@link Person}. */
  public static final String PASSWORD = "correct horse battery";

  private static final String PASSWORD_HASH = hash(PASSWORD);

  private final JdbcTemplate db;

  Given(JdbcTemplate db) {
    this.db = db;
  }

  /** Someone who signs in with a password and a code by email. */
  public Person member(String cid) {
    if (!cid.matches("[a-z]{4,12}")) throw new IllegalArgumentException("Not a cid: " + cid);
    var person = new Person(UUID.randomUUID(), cid, cid + "@example.org");
    this.db.update(
        """
        INSERT INTO g_user(user_id,cid,password,nick,first_name,last_name,email,language,acceptance_year,version,locked,created_at,updated_at)
        VALUES(?,?,?,?,'Test','Person',?,'EN',2020,1,false,now(),now())
        """,
        person.uuid(),
        cid,
        PASSWORD_HASH,
        cid,
        person.email());
    return person;
  }

  public Person lockedMember(String cid) {
    var person = member(cid);
    this.db.update("UPDATE g_user SET locked=true WHERE user_id=?", person.uuid());
    return person;
  }

  /** An administrator, who always signs in with a passkey. */
  public Person admin(String cid) {
    var person = member(cid);
    adminRights(person);
    passkey(person);
    return person;
  }

  public void adminRights(Person person) {
    this.db.update("INSERT INTO g_admin_user(user_id,created_at) VALUES(?,now())", person.uuid());
  }

  public void noPassword(Person person) {
    this.db.update("UPDATE g_user SET password=NULL WHERE user_id=?", person.uuid());
  }

  /** Adds a passkey that works. */
  public PasskeyDevice passkey(Person person) {
    var device = new PasskeyDevice();
    byte[] handle = person.id().substring(0, 32).getBytes();
    device.belongsTo(handle);
    String entity = Base64.getUrlEncoder().withoutPadding().encodeToString(handle);
    this.db.update(
        "INSERT INTO user_entities(id,name,display_name) VALUES(?,?,?) ON CONFLICT DO NOTHING",
        entity,
        person.id(),
        person.cid());
    this.db.update(
        """
        INSERT INTO user_credentials(credential_id,user_entity_user_id,public_key,signature_count,uv_initialized,
          backup_eligible,authenticator_transports,public_key_credential_type,backup_state,
          attestation_object,attestation_client_data_json,created,last_used,label)
        VALUES(?,?,?,0,true,false,'internal','public-key',false,?,?,now(),now(),?)
        """,
        device.credentialId(),
        entity,
        device.publicKey(),
        device.attestationObject(Browser.HOST),
        device.registeredClientData(),
        "Phone of " + person.cid());
    return device;
  }

  /** A mailed link that starts over with new ways to sign in. Returns the token in the link. */
  public String adminRecoveryLink(Person person) {
    String token = "recovery" + UUID.randomUUID().toString().replace("-", "");
    this.db.update(
        """
        INSERT INTO g_password_reset(token,user_id,created_at,admin_recovery,session_generation)
        SELECT encode(sha256(?::bytea),'hex'),user_id,now(),true,session_generation FROM g_user WHERE user_id=?
        """,
        token,
        person.uuid());
    return token;
  }

  public void superGroupType(String name) {
    this.db.update(
        "INSERT INTO g_super_group_type(super_group_type_name,created_at) VALUES(?,now()) ON CONFLICT DO NOTHING",
        name);
  }

  /** A super group. Its type is added when it does not exist. */
  public UUID superGroup(String name, String type) {
    superGroupType(type);
    var id = UUID.randomUUID();
    this.db.update(
        """
        INSERT INTO g_super_group(super_group_id,e_name,pretty_name,super_group_type_name,description,version,created_at,updated_at)
        VALUES(?,?,?,?,?,1,now(),now())
        """,
        id,
        name,
        name,
        type,
        text("Beskrivning av " + name, "Description of " + name));
    return id;
  }

  /** A group without years, such as "digit-25". */
  public UUID group(String name, UUID superGroup) {
    return group(name, superGroup, null, null);
  }

  public UUID group(String name, UUID superGroup, Integer yearStart, Integer yearEnd) {
    var id = UUID.randomUUID();
    this.db.update(
        """
        INSERT INTO g_group(group_id,e_name,pretty_name,super_group_id,year_start,year_end,version,created_at,updated_at)
        VALUES(?,?,?,?,?,?,1,clock_timestamp(),clock_timestamp())
        """,
        id,
        name,
        name,
        superGroup,
        yearStart,
        yearEnd);
    return id;
  }

  /** A post, last in the order of posts. */
  public UUID post(String name) {
    var id = UUID.randomUUID();
    this.db.update(
        """
        INSERT INTO g_post(post_id,post_name,email_prefix,post_order,version,created_at,updated_at)
        VALUES(?,?,'',(SELECT count(*) FROM g_post),1,now(),now())
        """,
        id,
        text(name + " (sv)", name));
    return id;
  }

  public void membership(Person person, UUID group, UUID post) {
    membership(person, group, post, null);
  }

  public void membership(Person person, UUID group, UUID post, String ownPostName) {
    this.db.update(
        """
        INSERT INTO g_membership(user_id,group_id,post_id,unofficial_post_name,created_at)
        VALUES(?,?,?,?,now())
        """,
        person.uuid(),
        group,
        post,
        ownPostName);
  }

  public record Client(UUID uuid, String clientId, String secret, String redirectUri) {
    public String id() {
      return this.uuid.toString();
    }
  }

  public Client officialClient(String name) {
    return client(name, null);
  }

  public Client clientOf(Person owner, String name) {
    return client(name, owner);
  }

  private Client client(String name, Person owner) {
    var id = UUID.randomUUID();
    var client =
        new Client(
            id,
            id.toString().replace("-", "").substring(0, 30).toUpperCase(Locale.ROOT),
            "secret-" + name,
            "https://example.org/callback");
    this.db.update(
        """
        INSERT INTO g_client(client_uid,client_id,client_secret,redirect_uri,pretty_name,created_at,description,official,created_by)
        VALUES(?,?,?,?,?,now(),?,?,?)
        """,
        id,
        client.clientId(),
        hash(client.secret()),
        client.redirectUri(),
        name,
        text("Klienten " + name, "The client " + name),
        owner == null,
        owner == null ? null : owner.uuid());
    this.db.update(
        "INSERT INTO g_client_scope(client_uid,scope,created_at) VALUES(?,'PROFILE',now())", id);
    return client;
  }

  /** The person has let the client see their account. */
  public void approval(Person person, Client client) {
    this.db.update(
        "INSERT INTO g_user_approval(user_id,client_uid,created_at) VALUES(?,?,now())",
        person.uuid(),
        client.uuid());
  }

  public record ApiKey(UUID uuid, String token) {
    public String id() {
      return this.uuid.toString();
    }

    String authorization() {
      return "pre-shared " + this.uuid + ":" + this.token;
    }
  }

  /** The key that a client uses for {@code /api/client/v1}. */
  public ApiKey keyOf(Client client) {
    var key = insertKey("CLIENT");
    this.db.update(
        "INSERT INTO g_client_api_key(client_uid,api_key_id,created_at) VALUES(?,?,now())",
        client.uuid(),
        key.uuid());
    return key;
  }

  /** A key of the type INFO, ACCOUNT_SCAFFOLD or ALLOW_LIST that sees these super group types. */
  public ApiKey apiKey(String type, String... superGroupTypes) {
    var key = insertKey(type);
    var settings = UUID.randomUUID();
    if (type.equals("ALLOW_LIST")) return key;
    this.db.update(
        "INSERT INTO g_api_key_settings(settings_id,api_key_id,version,created_at,updated_at) VALUES(?,?,0,now(),now())",
        settings,
        key.uuid());
    for (String superGroupType : superGroupTypes) {
      superGroupType(superGroupType);
      this.db.update(
          "INSERT INTO g_api_key_to_super_group_type(settings_id,super_group_type_name,created_at) VALUES(?,?,now())",
          settings,
          superGroupType);
    }
    return key;
  }

  private ApiKey insertKey(String type) {
    var key = new ApiKey(UUID.randomUUID(), "token" + UUID.randomUUID().toString().substring(0, 8));
    this.db.update(
        """
        INSERT INTO g_api_key(api_key_id,token,pretty_name,key_type,description,version,created_at,updated_at)
        VALUES(?,?,?,?,?,0,now(),now())
        """,
        key.uuid(),
        hash(key.token()),
        type,
        type,
        text("Nyckel", "Key"));
    return key;
  }

  public UUID text(String sv, String en) {
    var id = UUID.randomUUID();
    this.db.update("INSERT INTO g_text(text_id,sv,en) VALUES(?,?,?)", id, sv, en);
    return id;
  }

  private static String hash(String secret) {
    return "{bcrypt}" + new BCryptPasswordEncoder(4).encode(secret);
  }
}
