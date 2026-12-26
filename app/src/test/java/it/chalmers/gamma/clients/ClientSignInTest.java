package it.chalmers.gamma.clients;

import static it.chalmers.gamma.clients.Requests.clients;
import static it.chalmers.gamma.clients.Requests.officialClient;
import static it.chalmers.gamma.clients.Requests.page;
import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.rpc.v1.CreateOfficialClientRequest;
import it.chalmers.gamma.testing.Browser;
import it.chalmers.gamma.testing.GammaTest;
import it.chalmers.gamma.testing.Page;
import it.chalmers.gamma.testing.Person;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Who may sign in to a client that was created with restrictions, and with what. */
class ClientSignInTest extends GammaTest {

  private Person alice;
  private UUID digit;
  private UUID armit;
  private Browser admin;

  @BeforeEach
  void aliceIsInDigit() {
    this.alice = given.member("alice");
    this.digit = given.superGroup("digit", "committee");
    this.armit = given.superGroup("armit", "committee");
    given.membership(
        this.alice, given.group("digit19", this.digit, 2019, null), given.post("Member"));
    this.admin = signIn(given.admin("admin"));
  }

  @Test
  void aMemberOfOneOfTheSuperGroupsIsAskedAndThenLetIn() {
    String client = create(officialClient("Calendar"), this.digit, this.armit);
    assertAskedForConsent(signInTo(client, "openid profile"));

    approve(client);

    assertLetIn(signInTo(client, "openid profile"));
  }

  @Test
  void someoneOutsideTheSuperGroupsIsNotEvenAsked() {
    String client = create(officialClient("Calendar"), this.armit);

    assertNoAccess(signInTo(client, "openid profile"));
  }

  @Test
  void someoneWhoLeftTheSuperGroupIsNoLongerLetIn() {
    String client = create(officialClient("Calendar"), this.digit);
    approve(client);
    db.update("DELETE FROM g_membership");

    assertNoAccess(signInTo(client, "openid profile"));
  }

  @Test
  void aClientWithoutRestrictionsIsForEveryone() {
    db.update("DELETE FROM g_membership");
    String client = create(officialClient("Calendar"));

    assertAskedForConsent(signInTo(client, "openid profile"));
  }

  @Test
  void onlyAClientCreatedForItMayAskForTheEmail() {
    String without = create(officialClient("Without"));
    String with = create(officialClient("With").setEmailScope(true));

    assertThat(signInTo(without, "openid email").location())
        .startsWith("https://example.org/callback?error=invalid_scope");
    assertAskedForConsent(signInTo(with, "openid email"));
  }

  @Test
  void aClientThatDoesNotExistIsRefused() {
    assertThat(signInTo("A".repeat(30), "openid profile").status()).isEqualTo(400);
  }

  private String create(CreateOfficialClientRequest.Builder request, UUID... superGroups) {
    for (UUID superGroup : superGroups) request.addRestrictions(superGroup.toString());
    var created = clients(this.admin).createOfficialClient(request.build());
    return page(this.admin, created.getId()).getClientId();
  }

  private void approve(String client) {
    db.update(
        """
        INSERT INTO g_user_approval(user_id,client_uid,created_at)
        SELECT ?,client_uid,now() FROM g_client WHERE client_id=?
        """,
        this.alice.uuid(),
        client);
  }

  private Page signInTo(String client, String scope) {
    return signIn(this.alice)
        .get(
            "/oauth2/authorize?response_type=code&state=abc&client_id=%s&scope=%s&redirect_uri=%s"
                .formatted(client, scope.replace(" ", "%20"), "https://example.org/callback"));
  }

  private static void assertAskedForConsent(Page answer) {
    assertThat(answer.status()).isEqualTo(302);
    assertThat(answer.location()).contains("/oauth2/consent?");
  }

  private static void assertLetIn(Page answer) {
    assertThat(answer.location()).startsWith("https://example.org/callback?code=");
  }

  private static void assertNoAccess(Page answer) {
    assertThat(answer.location()).isNull();
    assertThat(answer.body())
        .contains("<meta name=\"gamma-error-kind\" content=\"no-access-to-client\">");
  }
}
