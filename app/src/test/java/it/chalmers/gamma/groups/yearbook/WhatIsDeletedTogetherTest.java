package it.chalmers.gamma.groups.yearbook;

import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.rpc.v1.ApiKeysServiceRpc;
import it.chalmers.gamma.rpc.v1.ClientsServiceRpc;
import it.chalmers.gamma.rpc.v1.DeleteApiKeyRequest;
import it.chalmers.gamma.rpc.v1.DeleteClientRequest;
import it.chalmers.gamma.rpc.v1.DeletePostRequest;
import it.chalmers.gamma.rpc.v1.DeleteSuperGroupRequest;
import it.chalmers.gamma.rpc.v1.DeleteUserRequest;
import it.chalmers.gamma.rpc.v1.PeopleServiceRpc;
import it.chalmers.gamma.rpc.v1.PostServiceRpc;
import it.chalmers.gamma.rpc.v1.SuperGroupsServiceRpc;
import it.chalmers.gamma.testing.Browser;
import it.chalmers.gamma.testing.Given.Client;
import it.chalmers.gamma.testing.Person;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Which rows go away with an account, a client or a super group, and which stay. */
class WhatIsDeletedTogetherTest extends YearbookSetup {

  private Browser admin;

  @BeforeEach
  void anAdmin() {
    this.admin = signIn(given.admin("root"));
  }

  @Test
  void anAccountTakesEverythingAboutThePersonWithIt() {
    var alice = given.member("alice");
    var bella = given.member("bella");
    var chairman = given.post("Chairman");
    var group = group("digIT24", superGroup("digIT", "committee"));
    given.membership(alice, group, chairman);
    given.membership(bella, group, chairman);
    given.passkey(alice);
    gdprTrained(alice);
    avatar(alice, "alice.png");
    given.keyOf(given.clientOf(alice, "alice's own"));
    var calendar = given.officialClient("calendar");
    contacts(alice, calendar);
    contacts(bella, calendar);
    authority(calendar);
    db.update(
        "INSERT INTO g_client_authority_user(client_uid,authority_name,user_id,created_at) VALUES(?,'staff',?,now())",
        calendar.uuid(),
        alice.uuid());

    this.admin
        .rpc(PeopleServiceRpc.class)
        .deleteUser(DeleteUserRequest.newBuilder().setId(alice.id()).build());

    assertThat(count("g_user WHERE cid='alice'")).isZero();
    for (String table :
        new String[] {"g_membership", "g_user_approval", "g_withdrawn_client_contact"}) {
      assertThat(db.queryForList("SELECT user_id FROM " + table, UUID.class))
          .as(table)
          .containsExactly(bella.uuid());
    }
    assertThat(db.queryForList("SELECT user_id FROM g_oauth_authorization", UUID.class))
        .containsExactly(bella.uuid());
    assertThat(db.queryForList("SELECT pretty_name FROM g_client", String.class))
        .containsExactly("calendar");
    assertThat(count("g_api_key")).isZero();
    assertThat(count("g_client_authority_user")).isZero();
    assertThat(count("g_client_authority")).isEqualTo(1);
    assertThat(count("g_gdpr_trained")).isZero();
    assertThat(count("g_user_avatar_uri")).isZero();
    assertThat(
            count(
                "user_credentials c JOIN user_entities e ON e.id=c.user_entity_user_id WHERE e.name<>(SELECT user_id::text FROM g_user WHERE cid='root')"))
        .isZero();
  }

  @Test
  void dataDeletionThatSomeoneClearedStaysClearedWithoutTheirName() {
    var alice = given.member("alice");
    db.update(
        """
        INSERT INTO g_data_deletion_request(data_deletion_request_id,user_id,client_uid,reason,cleared_by,cleared_at,created_at)
        VALUES(gen_random_uuid(),gen_random_uuid(),gen_random_uuid(),'ACCOUNT_DELETED',?,now(),now())
        """,
        alice.uuid());

    this.admin
        .rpc(PeopleServiceRpc.class)
        .deleteUser(DeleteUserRequest.newBuilder().setId(alice.id()).build());

    assertThat(count("g_data_deletion_request WHERE cleared_by IS NULL AND cleared_at IS NOT NULL"))
        .isEqualTo(1);
  }

  @Test
  void aClientTakesItsKeyGrantsApprovalsAndTextsWithIt() {
    var alice = given.member("alice");
    int texts = count("g_text");
    var gone = given.officialClient("gone");
    given.keyOf(gone);
    authority(gone);
    restrict(gone, superGroup("digIT", "committee"));
    contacts(alice, gone);
    var kept = given.officialClient("kept");
    contacts(alice, kept);

    this.admin
        .rpc(ClientsServiceRpc.class)
        .deleteClient(DeleteClientRequest.newBuilder().setId(gone.id()).build());

    for (String table :
        new String[] {
          "g_client",
          "g_client_scope",
          "g_user_approval",
          "g_withdrawn_client_contact",
          "g_oauth_authorization"
        }) {
      assertThat(db.queryForList("SELECT client_uid FROM " + table, UUID.class))
          .as(table)
          .containsExactly(kept.uuid());
    }
    assertThat(count("g_client_authority")).isZero();
    assertThat(count("g_client_restriction")).isZero();
    assertThat(count("g_client_restriction_super_group")).isZero();
    assertThat(count("g_api_key")).isZero();
    assertThat(count("g_text"))
        .as("of the super group and the client that is left")
        .isEqualTo(texts + 2);
  }

  @Test
  void aSuperGroupIsTakenOutOfRestrictionsAndPostAuthorities() {
    var digit = superGroup("digIT", "committee");
    var styrit = superGroup("styrIT", "board");
    var calendar = given.officialClient("calendar");
    restrict(calendar, digit);
    db.update(
        "INSERT INTO g_client_restriction_super_group(restriction_id,super_group_id,created_at) VALUES(?,?,now())",
        calendar.uuid(),
        styrit);
    authority(calendar);
    db.update(
        """
        INSERT INTO g_client_authority_super_group_post(client_uid,authority_name,super_group_id,post_id,created_at)
        VALUES(?,'staff',?,?,now())
        """,
        calendar.uuid(),
        digit,
        given.post("Chairman"));

    deleteSuperGroup(digit);

    assertThat(count("g_super_group")).isEqualTo(1);
    assertThat(
            db.queryForList(
                "SELECT super_group_id FROM g_client_restriction_super_group", UUID.class))
        .containsExactly(styrit);
    assertThat(count("g_client_authority_super_group_post")).isZero();
    assertThat(count("g_client_authority")).isEqualTo(1);
  }

  @Test
  void aSuperGroupThatHasAnAuthorityIsNotDeleted() {
    var digit = superGroup("digIT", "committee");
    var calendar = given.officialClient("calendar");
    authority(calendar);
    db.update(
        "INSERT INTO g_client_authority_super_group(client_uid,authority_name,super_group_id,created_at) VALUES(?,'staff',?,now())",
        calendar.uuid(),
        digit);

    var refused = refused(() -> deleteSuperGroup(digit));

    assertThat(refused.code()).isEqualTo("failed_precondition");
    assertThat(refused.text())
        .isEqualTo(
            "Client authorities still use this super group. Remove it from them before deleting the super group.");
    assertThat(count("g_client_authority_super_group")).isEqualTo(1);
  }

  @Test
  void textsAreDeletedWithWhatTheyDescribe() {
    var post = given.post("Chairman");
    var key = given.apiKey("ALLOW_LIST");
    var digit = superGroup("digIT", "committee");
    assertThat(count("g_text")).isEqualTo(3);

    this.admin
        .rpc(PostServiceRpc.class)
        .deletePost(DeletePostRequest.newBuilder().setId(post.toString()).build());
    this.admin
        .rpc(ApiKeysServiceRpc.class)
        .deleteApiKey(DeleteApiKeyRequest.newBuilder().setId(key.id()).build());
    deleteSuperGroup(digit);

    assertThat(count("g_text")).isZero();
  }

  private void deleteSuperGroup(UUID id) {
    this.admin
        .rpc(SuperGroupsServiceRpc.class)
        .deleteSuperGroup(DeleteSuperGroupRequest.newBuilder().setId(id.toString()).build());
  }

  private void contacts(Person person, Client client) {
    given.approval(person, client);
    db.update(
        "INSERT INTO g_withdrawn_client_contact(user_id,client_uid) VALUES(?,?)",
        person.uuid(),
        client.uuid());
    db.update(
        """
        INSERT INTO g_oauth_authorization(authorization_id,revision,user_id,client_uid,token_hashes,payload,expires_at)
        VALUES(gen_random_uuid()::text,gen_random_uuid(),?,?,'{}','',now()+interval '1 hour')
        """,
        person.uuid(),
        client.uuid());
  }

  private void authority(Client client) {
    db.update(
        "INSERT INTO g_client_authority(client_uid,authority_name,created_at) VALUES(?,'staff',now())",
        client.uuid());
  }

  private void restrict(Client client, UUID superGroup) {
    db.update(
        "INSERT INTO g_client_restriction(client_uid,restriction_id,created_at) VALUES(?,?,now())",
        client.uuid(),
        client.uuid());
    db.update(
        "INSERT INTO g_client_restriction_super_group(restriction_id,super_group_id,created_at) VALUES(?,?,now())",
        client.uuid(),
        superGroup);
  }

  private int count(String rows) {
    return db.queryForObject("SELECT count(*) FROM " + rows, Integer.class);
  }
}
