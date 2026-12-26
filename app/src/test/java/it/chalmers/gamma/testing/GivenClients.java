package it.chalmers.gamma.testing;

import it.chalmers.gamma.testing.Given.ApiKey;
import it.chalmers.gamma.testing.Given.Client;
import java.util.Locale;
import java.util.UUID;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

/** Clients, what people let them see, and API keys. All methods are called on {@link Given}. */
interface GivenClients extends GivenGroups {

  String CLIENT_SECRET = "secret-of-every-client";

  /** As strong as Gamma makes it. Gamma does not accept a client whose secret is weaker. */
  String CLIENT_SECRET_HASH = "{bcrypt}" + new BCryptPasswordEncoder().encode(CLIENT_SECRET);

  /** A client that belongs to nobody. It may ask for the scope profile. */
  default Client officialClient(String name) {
    return client(name, null);
  }

  default Client clientOf(Person owner, String name) {
    return client(name, owner);
  }

  private Client client(String name, Person owner) {
    var id = UUID.randomUUID();
    String clientId = id.toString().replace("-", "").substring(0, 30).toUpperCase(Locale.ROOT);
    var client = new Client(id, name, clientId, CLIENT_SECRET, "https://example.org/callback");
    db().update(
            """
            INSERT INTO g_client(client_uid,client_id,client_secret,redirect_uri,pretty_name,created_at,description,official,created_by)
            VALUES(?,?,?,?,?,now(),?,?,?)
            """,
            id,
            clientId,
            CLIENT_SECRET_HASH,
            client.redirectUri(),
            name,
            text("Klienten " + name, "The client " + name),
            owner == null,
            owner == null ? null : owner.uuid());
    scope(client, "PROFILE");
    return client;
  }

  /** The client may also ask for this. There are PROFILE and EMAIL. */
  default void scope(Client client, String scope) {
    db().update(
            "INSERT INTO g_client_scope(client_uid,scope,created_at) VALUES(?,?,now())",
            client.uuid(),
            scope);
  }

  /** Only members of these super groups may use the client. */
  default void restriction(Client client, UUID... superGroups) {
    db().update(
            "INSERT INTO g_client_restriction(client_uid,restriction_id,created_at) VALUES(?,?,now())",
            client.uuid(),
            client.uuid());
    for (UUID superGroup : superGroups) {
      db().update(
              "INSERT INTO g_client_restriction_super_group(restriction_id,super_group_id,created_at) VALUES(?,?,now())",
              client.uuid(),
              superGroup);
    }
  }

  /** An authority of the client. Call it again to give the same authority to more people. */
  default void authority(Client client, String name, Person... people) {
    db().update(
            "INSERT INTO g_client_authority(client_uid,authority_name,created_at) VALUES(?,?,now()) ON CONFLICT DO NOTHING",
            client.uuid(),
            name);
    for (Person person : people) {
      db().update(
              "INSERT INTO g_client_authority_user(client_uid,authority_name,user_id,created_at) VALUES(?,?,?,now())",
              client.uuid(),
              name,
              person.uuid());
    }
  }

  /** Every member of the super group has the authority. */
  default void authorityOfSuperGroup(Client client, String name, UUID superGroup) {
    authority(client, name);
    db().update(
            "INSERT INTO g_client_authority_super_group(client_uid,authority_name,super_group_id,created_at) VALUES(?,?,?,now())",
            client.uuid(),
            name,
            superGroup);
  }

  /** Everyone with the post in the super group has the authority. */
  default void authorityOfPost(Client client, String name, UUID superGroup, UUID post) {
    authority(client, name);
    db().update(
            "INSERT INTO g_client_authority_super_group_post(client_uid,authority_name,super_group_id,post_id,created_at) VALUES(?,?,?,?,now())",
            client.uuid(),
            name,
            superGroup,
            post);
  }

  /** The person has let the client see their account. */
  default void approval(Person person, Client client) {
    db().update(
            "INSERT INTO g_user_approval(user_id,client_uid,created_at) VALUES(?,?,now())",
            person.uuid(),
            client.uuid());
  }

  /** The client can still fetch what it may know about the person. Its token is not known. */
  default void grant(Person person, Client client) {
    db().update(
            """
            INSERT INTO g_oauth_authorization(authorization_id,revision,user_id,client_uid,token_hashes,payload,expires_at)
            VALUES(?,gen_random_uuid(),?,?,'{}','',now()+INTERVAL '1 hour')
            """,
            UUID.randomUUID().toString(),
            person.uuid(),
            client.uuid());
  }

  /** The client was asked to delete what it knows about the person, and has not answered. */
  default UUID dataDeletionRequest(Person person, Client client) {
    var id = UUID.randomUUID();
    db().update(
            """
            INSERT INTO g_data_deletion_request(data_deletion_request_id,user_id,client_uid,cid,client_name,reason,created_at)
            VALUES(?,?,?,?,?,'APPROVAL_REVOKED',now())
            """,
            id,
            person.uuid(),
            client.uuid(),
            person.cid(),
            client.name());
    return id;
  }

  /** The person took the approval back and is reminded to write to the client. */
  default void contactReminder(Person person, Client client) {
    db().update(
            "INSERT INTO g_withdrawn_client_contact(user_id,client_uid) VALUES(?,?)",
            person.uuid(),
            client.uuid());
  }

  /** The key that a client uses for {@code /api/client/v1}. */
  default ApiKey keyOf(Client client) {
    var key = insertKey("CLIENT");
    db().update(
            "INSERT INTO g_client_api_key(client_uid,api_key_id,created_at) VALUES(?,?,now())",
            client.uuid(),
            key.uuid());
    return key;
  }

  /** A key of the type INFO, ACCOUNT_SCAFFOLD or ALLOW_LIST that sees these super group types. */
  default ApiKey apiKey(String type, String... superGroupTypes) {
    var key = insertKey(type);
    if (type.equals("ALLOW_LIST")) return key;
    var settings = UUID.randomUUID();
    db().update(
            "INSERT INTO g_api_key_settings(settings_id,api_key_id,version,created_at,updated_at) VALUES(?,?,0,now(),now())",
            settings,
            key.uuid());
    for (String superGroupType : superGroupTypes) {
      superGroupType(superGroupType);
      db().update(
              "INSERT INTO g_api_key_to_super_group_type(settings_id,super_group_type_name,created_at) VALUES(?,?,now())",
              settings,
              superGroupType);
    }
    return key;
  }

  /** The accounts of the type are managed, so an ACCOUNT_SCAFFOLD key asks for GDPR training. */
  default void managedAccounts(ApiKey key, String superGroupType) {
    db().update(
            """
            INSERT INTO g_api_key_account_scaffold_requires_managed(settings_id,super_group_type_name,created_at)
            SELECT settings_id,?,now() FROM g_api_key_settings WHERE api_key_id=?
            """,
            superGroupType,
            key.uuid());
  }

  private ApiKey insertKey(String type) {
    var key = new ApiKey(UUID.randomUUID(), "token" + UUID.randomUUID().toString().substring(0, 8));
    db().update(
            """
            INSERT INTO g_api_key(api_key_id,token,pretty_name,key_type,description,version,created_at,updated_at)
            VALUES(?,?,?,?,?,0,now(),now())
            """,
            key.uuid(),
            Given.quickHash(key.token()),
            type,
            type,
            text("Nyckel", "Key"));
    return key;
  }
}
