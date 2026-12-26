package it.chalmers.gamma.clients;

import static it.chalmers.gamma.clients.Requests.NOT_AUTHORIZED;
import static it.chalmers.gamma.clients.Requests.clients;
import static it.chalmers.gamma.clients.Requests.delete;
import static it.chalmers.gamma.clients.Requests.json;
import static it.chalmers.gamma.clients.Requests.myClient;
import static it.chalmers.gamma.clients.Requests.newAuthority;
import static it.chalmers.gamma.clients.Requests.officialClient;
import static it.chalmers.gamma.clients.Requests.page;
import static it.chalmers.gamma.clients.Requests.people;
import static it.chalmers.gamma.clients.Requests.resetSecret;
import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.testing.Browser;
import it.chalmers.gamma.testing.GammaTest;
import it.chalmers.gamma.testing.Page;
import it.chalmers.gamma.testing.Person;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.crypto.password.PasswordEncoder;

class ClientCredentialsTest extends GammaTest {

  private Person alice;
  private Browser owner;

  @BeforeEach
  void signInAsAlice() {
    this.alice = given.member("alice");
    this.owner = signIn(this.alice);
  }

  @Test
  void theSecretAndTheKeyOfANewClientWork() {
    var created =
        clients(this.owner).createMyClient(myClient("Calendar").setGenerateApiKey(true).build());

    var credentials = created.getCredentials();
    assertThat(credentials.getClientSecret()).matches("[A-Za-z0-9]{32}");
    assertThat(credentials.getApiKey().getToken()).matches("[A-Za-z0-9]{32}");
    assertAccepted(tokenRequest(created.getId(), credentials.getClientSecret()));
    assertThat(
            callApi(credentials.getApiKey().getApiKeyId(), credentials.getApiKey().getToken())
                .status())
        .isEqualTo(200);
  }

  @Test
  void bothCredentialsUseTheCurrentEncoding(@Autowired PasswordEncoder passwords) {
    var credentials =
        clients(this.owner)
            .createMyClient(myClient("Calendar").setGenerateApiKey(true).build())
            .getCredentials();

    String secret = db.queryForObject("SELECT client_secret FROM g_client", String.class);
    String token = db.queryForObject("SELECT token FROM g_api_key", String.class);
    assertThat(passwords.matches(credentials.getClientSecret(), secret)).isTrue();
    assertThat(passwords.matches(credentials.getApiKey().getToken(), token)).isTrue();
    assertThat(passwords.upgradeEncoding(secret)).isFalse();
    assertThat(passwords.upgradeEncoding(token)).isFalse();
  }

  @Test
  void aNewSecretReplacesTheOldOne() {
    var created = clients(this.owner).createMyClient(myClient("Calendar").build());
    var another = clients(this.owner).createMyClient(myClient("Another").build());
    String old = created.getCredentials().getClientSecret();

    String secret =
        clients(this.owner).resetClientSecret(resetSecret(created.getId())).getClientSecret();

    assertThat(secret).matches("[A-Za-z0-9]{32}").isNotEqualTo(old);
    assertRefused(tokenRequest(created.getId(), old));
    assertAccepted(tokenRequest(created.getId(), secret));
    assertAccepted(tokenRequest(another.getId(), another.getCredentials().getClientSecret()));
  }

  @Test
  void aClientThatIsDeletedMeanwhileGetsNoNewSecret() {
    var client = given.clientOf(this.alice, "Calendar");

    var refused =
        refused(() ->
            hold("DELETE FROM g_client WHERE client_uid=? RETURNING client_uid", client.uuid())
                .during(() -> clients(this.owner).resetClientSecret(resetSecret(client.id()))));

    assertThat(refused.code()).isEqualTo("not_found");
    assertThat(refused.text()).isEqualTo("This client was not found.");
  }

  @Test
  void aClientWhoseApiKeyCannotBeStoredIsNotMade() {
    int texts = count("g_text");
    var request = myClient("Calendar").setGenerateApiKey(true).build();

    try (var _ = failing("INSERT ON g_api_key")) {
      assertThat(refused(() -> clients(this.owner).createMyClient(request)).code())
          .isEqualTo("internal");
    }

    assertThat(count("g_client")).isZero();
    assertThat(count("g_text")).isEqualTo(texts);
  }

  @Test
  void anAdminGivesAnOfficialClientANewSecret() {
    var admin = signIn(given.admin("admin"));
    var created = clients(admin).createOfficialClient(officialClient("Calendar").build());

    String secret =
        clients(admin).resetClientSecret(resetSecret(created.getId())).getClientSecret();

    assertRefused(tokenRequest(created.getId(), created.getCredentials().getClientSecret()));
    assertAccepted(tokenRequest(created.getId(), secret));
  }

  @Test
  void theSecretOfAnotherClientIsNotAccepted() {
    var one = clients(this.owner).createMyClient(myClient("One").build());
    var other = clients(this.owner).createMyClient(myClient("Other").build());

    assertRefused(tokenRequest(one.getId(), other.getCredentials().getClientSecret()));
  }

  @Test
  void aDeletedClientLeavesNothingBehind() {
    var created =
        clients(this.owner).createMyClient(myClient("Calendar").setGenerateApiKey(true).build());
    var request = tokenRequest(created.getId(), created.getCredentials().getClientSecret());
    db.update(
        "INSERT INTO g_user_approval(user_id,client_uid,created_at) SELECT created_by,client_uid,now() FROM g_client");
    clients(this.owner)
        .createClientAuthority(newAuthority(created.getId(), "staff", people(this.alice)));

    clients(this.owner).deleteClient(delete(created.getId()));

    assertRefused(request);
    var key = created.getCredentials().getApiKey();
    assertThat(callApi(key.getApiKeyId(), key.getToken()).status()).isEqualTo(401);
    for (String table :
        new String[] {
          "g_client",
          "g_client_scope",
          "g_api_key",
          "g_client_authority",
          "g_client_authority_user",
          "g_user_approval",
          "g_text"
        }) {
      assertThat(count(table)).as(table).isZero();
    }
  }

  @Test
  void aDeletedClientTakesEverythingAboutItWithItAndNothingAboutOthers() {
    int texts = count("g_text");
    var gone = given.officialClient("gone");
    given.keyOf(gone);
    given.authority(gone, "staff");
    given.restriction(gone, given.committee("digit"));
    var kept = given.officialClient("kept");
    for (var client : List.of(gone, kept)) {
      given.approval(this.alice, client);
      given.contactReminder(this.alice, client);
      given.grant(this.alice, client);
    }

    clients(signIn(given.admin("admin"))).deleteClient(delete(gone.id()));

    assertThat(tablesWith(gone.id())).isEmpty();
    assertThat(tablesWith(kept.id()))
        .containsExactlyInAnyOrder(
            "g_client",
            "g_client_scope",
            "g_user_approval",
            "g_withdrawn_client_contact",
            "g_oauth_authorization");
    assertThat(count("g_client_restriction_super_group")).isZero();
    assertThat(count("g_api_key")).isZero();
    assertThat(count("g_text"))
        .as("of the super group and the client that is left")
        .isEqualTo(texts + 2);
  }

  @Test
  void deletingAClientLeavesTheOthersOfTheSameOwner() {
    var kept = given.clientOf(this.alice, "kept");
    var keptKey = given.keyOf(kept);
    var deleted = given.clientOf(this.alice, "deleted");
    given.keyOf(deleted);

    clients(this.owner).deleteClient(delete(deleted.id()));

    assertThat(page(this.owner, kept.id()).getEnDescription()).isEqualTo("The client kept");
    assertThat(with(keptKey).getJson("/api/client/v1/groups").status()).isEqualTo(200);
  }

  @Test
  void aDeletedClientIsNoLongerItsOwners() {
    var client = given.clientOf(this.alice, "own");
    clients(this.owner).deleteClient(delete(client.id()));

    var again = refused(() -> clients(this.owner).deleteClient(delete(client.id())));

    assertThat(again.code()).isEqualTo("permission_denied");
    assertThat(again.text()).isEqualTo(NOT_AUTHORIZED);
  }

  private record TokenRequest(String clientId, String secret) {}

  private TokenRequest tokenRequest(String client, String secret) {
    return new TokenRequest(
        db.queryForObject(
            "SELECT client_id FROM g_client WHERE client_uid=?::uuid", String.class, client),
        secret);
  }

  private Page send(TokenRequest request) {
    return browser()
        .post(
            "/oauth2/token",
            "grant_type",
            "authorization_code",
            "client_id",
            request.clientId(),
            "client_secret",
            request.secret(),
            "redirect_uri",
            "https://example.org/callback",
            "code",
            "unknown");
  }

  private void assertAccepted(TokenRequest request) {
    var page = send(request);
    assertThat(page.status()).isEqualTo(400);
    assertThat(page.body()).isEqualTo(json("{\"error\":\"invalid_grant\"}"));
  }

  private void assertRefused(TokenRequest request) {
    var page = send(request);
    assertThat(page.status()).isEqualTo(401);
    assertThat(page.body()).isEqualTo(json("{\"error\":\"invalid_client\"}"));
  }

  private Page callApi(String key, String token) {
    return browser()
        .with("Authorization", "pre-shared " + key + ":" + token)
        .getJson("/api/client/v1/groups");
  }
}
