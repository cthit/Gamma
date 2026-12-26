package it.chalmers.gamma.oauth;

import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.testing.GammaTest;
import it.chalmers.gamma.testing.Given;
import it.chalmers.gamma.testing.Page;
import it.chalmers.gamma.testing.Person;
import java.util.UUID;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

/** What the tests of the authorization server have in common. */
abstract class OAuthTest extends GammaTest {

  static final String SECRET = "secret-of-the-app";

  /** As strong as Gamma stores it. Gamma does not accept a client whose secret is weaker. */
  private static final String SECRET_HASH = "{bcrypt}" + new BCryptPasswordEncoder().encode(SECRET);

  /** The program of a client that is registered for the scope profile. */
  final OAuthApp app(Given.Client client) {
    return app(client, "openid profile");
  }

  private OAuthApp app(Given.Client client, String scopes) {
    db.update("UPDATE g_client SET client_secret=? WHERE client_uid=?", SECRET_HASH, client.uuid());
    return new OAuthApp(
        new Given.Client(client.uuid(), client.clientId(), SECRET, client.redirectUri()),
        this::browser,
        scopes);
  }

  final OAuthApp appWithEmail(Given.Client client) {
    db.update(
        "INSERT INTO g_client_scope(client_uid,scope,created_at) VALUES(?,'EMAIL',now())",
        client.uuid());
    return app(client, "openid profile email");
  }

  final void restrict(Given.Client client, UUID... superGroups) {
    db.update(
        "INSERT INTO g_client_restriction(client_uid,restriction_id,created_at) VALUES(?,?,now())",
        client.uuid(),
        client.uuid());
    for (UUID superGroup : superGroups) {
      db.update(
          "INSERT INTO g_client_restriction_super_group(restriction_id,super_group_id,created_at) VALUES(?,?,now())",
          client.uuid(),
          superGroup);
    }
  }

  /** Where the clients reach Gamma. */
  final String address() {
    return browser().request("").build().uri().toString();
  }

  final boolean approved(Person person, Given.Client client) {
    return db.queryForObject(
        "SELECT EXISTS(SELECT 1 FROM g_user_approval WHERE user_id=? AND client_uid=?)",
        Boolean.class,
        person.uuid(),
        client.uuid());
  }

  /**
   * The person let the client in before and took it back. The client was asked to delete what it
   * knows, and the person is reminded to write to it.
   */
  final void withdrawnEarlier(Person person, Given.Client client) {
    contactReminder(person, client);
    db.update(
        """
        INSERT INTO g_data_deletion_request(data_deletion_request_id,user_id,client_uid,cid,client_name,reason,created_at)
        VALUES(gen_random_uuid(),?,?,?,'Wiki','APPROVAL_REVOKED',now())
        """,
        person.uuid(),
        client.uuid(),
        person.cid());
  }

  final void contactReminder(Person person, Given.Client client) {
    db.update(
        "INSERT INTO g_withdrawn_client_contact(user_id,client_uid) VALUES(?,?)",
        person.uuid(),
        client.uuid());
  }

  final int storedGrants() {
    return db.queryForObject("SELECT count(*) FROM g_oauth_authorization", Integer.class);
  }

  static void assertRefusedGrant(Page exchanged) {
    assertThat(exchanged.status()).isEqualTo(400);
    assertThat(OAuthApp.json(exchanged))
        .containsOnlyKeys("error")
        .containsEntry("error", "invalid_grant");
  }

  static void assertRefusedWithoutRedirect(Page answer) {
    assertThat(answer.status()).isEqualTo(400);
    assertThat(answer.location()).isNull();
  }
}
