package it.chalmers.gamma.clients;

import static it.chalmers.gamma.clients.Requests.clients;
import static it.chalmers.gamma.clients.Requests.myClient;
import static it.chalmers.gamma.clients.Requests.page;
import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.rpc.v1.ClientDetails;
import it.chalmers.gamma.rpc.v1.ClientSummary;
import it.chalmers.gamma.rpc.v1.CreateMyClientRequest;
import it.chalmers.gamma.rpc.v1.ListMyClientsRequest;
import it.chalmers.gamma.rpc.v1.ListOfficialClientsRequest;
import it.chalmers.gamma.rpc.v1.ListUserClientsRequest;
import it.chalmers.gamma.rpc.v1.ListUserClientsResponse;
import it.chalmers.gamma.rpc.v1.UserOwnedClient;
import it.chalmers.gamma.testing.Browser;
import it.chalmers.gamma.testing.GammaTest;
import it.chalmers.gamma.testing.Given;
import it.chalmers.gamma.testing.Person;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class MyClientsTest extends GammaTest {

  private Person alice;
  private Browser browser;

  @BeforeEach
  void signInAsAlice() {
    this.alice = given.member("alice");
    this.browser = signIn(this.alice);
  }

  @Test
  void aNewClientBelongsToWhoCreatedIt() {
    var created =
        clients(this.browser)
            .createMyClient(
                myClient("Calendar")
                    .setSvDescription("Kalendern")
                    .setEnDescription("The calendar")
                    .setGenerateApiKey(true)
                    .setEmailScope(true)
                    .build());

    var page = page(this.browser, created.getId());
    assertThat(page.toBuilder().clearApiKey().build())
        .isEqualTo(
            ClientDetails.newBuilder()
                .setId(created.getId())
                .setClientId(page.getClientId())
                .setPrettyName("Calendar")
                .setSvDescription("Kalendern")
                .setEnDescription("The calendar")
                .setRedirectUrl("https://example.org/callback")
                .setOwnedByMe(true)
                .build());
    assertThat(page.getApiKey().getId())
        .isEqualTo(created.getCredentials().getApiKey().getApiKeyId());
    assertThat(db.queryForList("SELECT scope FROM g_client_scope", String.class))
        .containsExactlyInAnyOrder("PROFILE", "EMAIL");
  }

  @Test
  void deletingTheOwnerDuringCreationLeavesNoClientKeyOrDescription() {
    var request = myClient("Calendar").setGenerateApiKey(true).build();
    int descriptions = count("g_text");

    var refused =
        refused(() ->
            hold(this.alice)
                .during(
                    () -> clients(this.browser).createMyClient(request),
                    other ->
                        other.update("DELETE FROM g_user WHERE user_id=?", this.alice.uuid())));

    assertThat(refused.code()).isEqualTo("not_found");
    assertThat(refused.text()).isEqualTo("The user was not found.");
    assertThat(count("g_client")).isZero();
    assertThat(count("g_api_key")).isZero();
    assertThat(count("g_text")).isEqualTo(descriptions);
  }

  @Test
  void aNewClientOfAnAdminIsTheirOwnAndNotOfficial() {
    var admin = signIn(given.admin("admin"));

    var created = clients(admin).createMyClient(myClient("Calendar").build());

    assertThat(page(admin, created.getId()).getOwnedByMe()).isTrue();
    assertThat(mine(admin)).hasSize(1);
    assertThat(
            clients(admin)
                .listOfficialClients(ListOfficialClientsRequest.getDefaultInstance())
                .getClientsList())
        .isEmpty();
  }

  @Test
  void myClientsAreOnlyMine() {
    var own = given.clientOf(this.alice, "own");
    given.clientOf(given.member("bruno"), "other");
    given.officialClient("official");

    assertThat(mine(this.browser)).containsExactly(summary(own, "own"));
  }

  @Test
  void adminsSeeWhoOwnsAClientAndHowToReachThem() {
    var own = given.clientOf(this.alice, "own");
    given.officialClient("official");

    var listed = ofUsers(signIn(given.admin("admin")));

    assertThat(listed.getClientsList())
        .containsExactly(
            UserOwnedClient.newBuilder()
                .setClient(summary(own, "own"))
                .setOwnerId(this.alice.id())
                .setOwnerFullName("Test 'alice' Person")
                .setOwnerEmail("alice@example.org")
                .setOwnerMailto("mailto:alice@example.org")
                .build());
  }

  @Test
  void adminsStillSeeTheClientsOfSomeoneWhoWasLocked() {
    var bruno = given.lockedMember("bruno");
    var client = given.clientOf(bruno, "abandoned");
    var admin = signIn(given.admin("admin"));

    assertThat(ofUsers(admin).getClients(0).getOwnerEmail()).isEqualTo("bruno@example.org");
    assertThat(page(admin, client.id()).getOwner().getEmail()).isEqualTo("bruno@example.org");
  }

  @Test
  void listingTheClientsOfManyOwnersTakesNoMoreQueriesThanOfOne() {
    var admin = signIn(given.admin("admin"));
    given.clientOf(this.alice, "first");
    ofUsers(admin);

    withinQueries(6, () -> ofUsers(admin));
    for (char c = 'a'; c <= 't'; c++) given.clientOf(given.member("owner" + c), "client " + c);
    var many = withinQueries(6, () -> ofUsers(admin));

    assertThat(many.getClientsList())
        .hasSize(21)
        .extracting(UserOwnedClient::getOwnerEmail)
        .doesNotHaveDuplicates();
  }

  @Test
  void anEmptyFormTellsEveryFieldThatIsNeeded() {
    var refused =
        refused(
            () -> clients(this.browser).createMyClient(CreateMyClientRequest.getDefaultInstance()));

    assertThat(refused.code()).isEqualTo("invalid_argument");
    assertThat(refused.fields())
        .isEqualTo(Map.of("prettyName", "Cannot be empty", "redirectUrl", "Cannot be empty"));
    assertThat(mine(this.browser)).isEmpty();
  }

  @Test
  void aNameHasFromTwoToThirtyCharacters() {
    clients(this.browser).createMyClient(myClient("n".repeat(30)).build());

    for (String name : List.of("n", "n".repeat(31))) {
      assertRefused(myClient(name), "prettyName", "Must be between 2 and 30");
    }
    assertRefused(myClient("R&D"), "prettyName", "Cannot have illegal html characters");
    assertThat(mine(this.browser)).hasSize(1);
  }

  @Test
  void aRedirectUrlIsAUrlThatCanBeStored() {
    String longest = "https://example.org/" + "a".repeat(236);
    clients(this.browser).createMyClient(myClient("Longest").setRedirectUrl(longest).build());

    assertBadUrl(longest + "a", "Must be at most 256 characters");
    assertBadUrl("https://example.org/#start", "Cannot contain a fragment (#)");
    assertBadUrl("https://example.org/call back", "Must be a valid URL");
    assertBadUrl("https://example.org/?a=1&b=2", "Cannot have illegal html characters");
    assertThat(mine(this.browser)).hasSize(1);
  }

  @Test
  void aDescriptionIsPlainTextThatCanBeStored() {
    var refused =
        refused(() ->
            clients(this.browser)
                .createMyClient(
                    myClient("Calendar")
                        .setSvDescription("<b>Kalendern</b>")
                        .setEnDescription("a".repeat(2049))
                        .build()));

    assertThat(refused.fields())
        .isEqualTo(
            Map.of(
                "svDescription", "Cannot have illegal html characters",
                "enDescription", "Must be between 1 and 2048"));
    assertThat(mine(this.browser)).isEmpty();
  }

  private void assertBadUrl(String url, String message) {
    assertRefused(myClient("Calendar").setRedirectUrl(url), "redirectUrl", message);
  }

  private void assertRefused(CreateMyClientRequest.Builder request, String field, String message) {
    var refused = refused(() -> clients(this.browser).createMyClient(request.build()));
    assertThat(refused.fields()).isEqualTo(Map.of(field, message));
  }

  private static List<ClientSummary> mine(Browser browser) {
    return clients(browser)
        .listMyClients(ListMyClientsRequest.getDefaultInstance())
        .getClientsList();
  }

  private static ListUserClientsResponse ofUsers(Browser admin) {
    return clients(admin).listUserClients(ListUserClientsRequest.getDefaultInstance());
  }

  private static ClientSummary summary(Given.Client client, String name) {
    return ClientSummary.newBuilder()
        .setId(client.id())
        .setClientId(client.clientId())
        .setPrettyName(name)
        .build();
  }
}
