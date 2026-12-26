package it.chalmers.gamma.testing;

import it.chalmers.gamma.testing.Given.ApiKey;
import it.chalmers.gamma.testing.Given.Client;
import java.util.Locale;
import java.util.UUID;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

interface GivenClients extends GivenGroups {

  String CLIENT_SECRET = "secret-of-every-client";

  String CLIENT_SECRET_HASH = "{bcrypt}" + new BCryptPasswordEncoder().encode(CLIENT_SECRET);

  default Client officialClient(String name) {
    return client(UUID.randomUUID(), name, null);
  }

  default Client clientOf(Person owner, String name) {
    return client(UUID.randomUUID(), name, owner);
  }

  default Client client(UUID id, String name, Person owner) {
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

  default void scope(Client client, String scope) {
    db().update(
            "INSERT INTO g_client_scope(client_uid,scope,created_at) VALUES(?,?,now())",
            client.uuid(),
            scope);
  }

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

  default void authorityOfSuperGroup(Client client, String name, UUID superGroup) {
    authority(client, name);
    db().update(
            "INSERT INTO g_client_authority_super_group(client_uid,authority_name,super_group_id,created_at) VALUES(?,?,?,now())",
            client.uuid(),
            name,
            superGroup);
  }

  default void authorityOfPost(Client client, String name, UUID superGroup, UUID post) {
    authority(client, name);
    db().update(
            "INSERT INTO g_client_authority_super_group_post(client_uid,authority_name,super_group_id,post_id,created_at) VALUES(?,?,?,?,now())",
            client.uuid(),
            name,
            superGroup,
            post);
  }

  default void approval(Person person, Client client) {
    db().update(
            "INSERT INTO g_user_approval(user_id,client_uid,created_at) VALUES(?,?,now())",
            person.uuid(),
            client.uuid());
  }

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

  default void contactReminder(Person person, Client client) {
    db().update(
            "INSERT INTO g_withdrawn_client_contact(user_id,client_uid) VALUES(?,?)",
            person.uuid(),
            client.uuid());
  }

  default ApiKey keyOf(Client client) {
    var key = insertKey("CLIENT");
    db().update(
            "INSERT INTO g_client_api_key(client_uid,api_key_id,created_at) VALUES(?,?,now())",
            client.uuid(),
            key.uuid());
    return key;
  }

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
