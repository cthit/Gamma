package it.chalmers.gamma.oauth;

import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.testing.GammaTest;
import it.chalmers.gamma.testing.Given;
import it.chalmers.gamma.testing.Page;
import it.chalmers.gamma.testing.Person;

/** What the tests of the authorization server have in common. */
abstract class OAuthTest extends GammaTest {

  /** The program of a client that is registered for the scope profile. */
  final OAuthApp app(Given.Client client) {
    return new OAuthApp(client, this::browser, "openid profile");
  }

  final OAuthApp appWithEmail(Given.Client client) {
    given.scope(client, "EMAIL");
    return app(client).askingFor("openid profile email");
  }

  final boolean approved(Person person, Given.Client client) {
    return count("g_user_approval WHERE user_id=? AND client_uid=?", person.uuid(), client.uuid())
        == 1;
  }

  /**
   * The person let the client in before and took it back. The client was asked to delete what it
   * knows, and the person is reminded to write to it.
   */
  final void withdrawnEarlier(Person person, Given.Client client) {
    given.contactReminder(person, client);
    given.dataDeletionRequest(person, client);
  }

  final int storedGrants() {
    return count("g_oauth_authorization");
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
