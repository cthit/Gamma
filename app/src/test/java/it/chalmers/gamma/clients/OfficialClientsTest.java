package it.chalmers.gamma.clients;

import static it.chalmers.gamma.clients.Requests.clients;
import static it.chalmers.gamma.clients.Requests.officialClient;
import static it.chalmers.gamma.clients.Requests.page;
import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.rpc.v1.ApiKeyDetails;
import it.chalmers.gamma.rpc.v1.ClientDetails;
import it.chalmers.gamma.rpc.v1.ClientSummary;
import it.chalmers.gamma.rpc.v1.ClientSuperGroup;
import it.chalmers.gamma.rpc.v1.CreateOfficialClientRequest;
import it.chalmers.gamma.rpc.v1.ListOfficialClientsRequest;
import it.chalmers.gamma.testing.Browser;
import it.chalmers.gamma.testing.GammaTest;
import it.chalmers.gamma.testing.Page;
import it.chalmers.gamma.testing.Person;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class OfficialClientsTest extends GammaTest {

  private static final Map<String, String> NO_SUCH_SUPER_GROUP =
      Map.of("restrictions", "A super group to restrict the client to was not found.");

  private Browser admin;

  @BeforeEach
  void signInAsAdmin() {
    this.admin = signIn(given.admin("admin"));
  }

  @Test
  void aNewClientHasEverythingThatWasEntered() {
    var digit = given.committee("digit");

    var created =
        clients(this.admin)
            .createOfficialClient(
                officialClient("Calendar")
                    .setSvDescription("Kalendern")
                    .setEnDescription("The calendar")
                    .setRedirectUrl("https://calendar.example.org/callback?from=gamma")
                    .setGenerateApiKey(true)
                    .setEmailScope(true)
                    .addRestrictions(digit.toString())
                    .build());

    var page = page(this.admin, created.getId());
    assertThat(page.getClientId()).matches("[A-Z0-9]{30}");
    assertThat(page)
        .isEqualTo(
            ClientDetails.newBuilder()
                .setId(created.getId())
                .setClientId(page.getClientId())
                .setPrettyName("Calendar")
                .setSvDescription("Kalendern")
                .setEnDescription("The calendar")
                .setRedirectUrl("https://calendar.example.org/callback?from=gamma")
                .addRestrictions(
                    ClientSuperGroup.newBuilder().setId(digit.toString()).setPrettyName("digit"))
                .setApiKey(
                    ApiKeyDetails.newBuilder()
                        .setId(created.getCredentials().getApiKey().getApiKeyId())
                        .setPrettyName("Calendar")
                        .setKeyType("CLIENT")
                        .setSvDescription("Api nyckel för klienten: Calendar")
                        .setEnDescription("Api key for client: Calendar"))
                .build());
    assertThat(scopes()).containsExactlyInAnyOrder("PROFILE", "EMAIL");
  }

  @Test
  void aClientHasNoApiKeyRestrictionOrEmailUnlessAskedFor() {
    var created = clients(this.admin).createOfficialClient(officialClient("Calendar").build());

    var page = page(this.admin, created.getId());
    assertThat(created.getCredentials().hasApiKey()).isFalse();
    assertThat(page.hasApiKey()).isFalse();
    assertThat(page.getRestrictionsList()).isEmpty();
    assertThat(scopes()).containsExactly("PROFILE");
  }

  @Test
  void theOfficialClientsAreThoseThatNobodyOwns() {
    var official = given.officialClient("calendar");
    given.clientOf(given.member("alice"), "own");

    var listed =
        clients(this.admin).listOfficialClients(ListOfficialClientsRequest.getDefaultInstance());

    assertThat(listed.getClientsList())
        .containsExactly(
            ClientSummary.newBuilder()
                .setId(official.id())
                .setClientId(official.clientId())
                .setPrettyName("calendar")
                .build());
  }

  @Test
  void theSameSuperGroupTwiceIsOneRestriction() {
    var digit = given.committee("digit").toString();

    var created =
        clients(this.admin)
            .createOfficialClient(
                officialClient("Calendar").addRestrictions(digit).addRestrictions(digit).build());

    assertThat(page(this.admin, created.getId()).getRestrictionsList()).hasSize(1);
  }

  @Test
  void aRestrictionToAnUnknownSuperGroupStopsTheWholeClient() {
    var request =
        officialClient("Calendar")
            .setGenerateApiKey(true)
            .addRestrictions(given.committee("digit").toString())
            .addRestrictions(UUID.randomUUID().toString())
            .build();
    int texts = count("g_text");

    var refused = refused(() -> clients(this.admin).createOfficialClient(request));

    assertThat(refused.code()).isEqualTo("invalid_argument");
    assertThat(refused.fields()).isEqualTo(NO_SUCH_SUPER_GROUP);
    assertThat(count("g_client")).isZero();
    assertThat(count("g_api_key")).isZero();
    assertThat(count("g_text")).isEqualTo(texts);
  }

  @Test
  void aRestrictionThatIsNoIdIsReportedTogetherWithTheOtherFields() {
    var request =
        CreateOfficialClientRequest.newBuilder()
            .setPrettyName("Calendar")
            .addRestrictions("digit")
            .build();

    var refused = refused(() -> clients(this.admin).createOfficialClient(request));

    assertThat(refused.fields())
        .isEqualTo(
            Map.of(
                "redirectUrl", "Cannot be empty",
                "restrictions", "A super group to restrict the client to was not found."));
    assertThat(count("g_client")).isZero();
  }

  @Test
  void aClientIsNotOpenedToEveryoneBecauseItsSuperGroupIsDeletedMeanwhile() {
    var digit = given.committee("digit");
    var request = officialClient("Calendar").addRestrictions(digit.toString()).build();

    var refused =
        refused(() ->
            hold("DELETE FROM g_super_group WHERE super_group_id=? RETURNING super_group_id", digit)
                .during(() -> clients(this.admin).createOfficialClient(request)));

    assertThat(refused.fields()).isEqualTo(NO_SUCH_SUPER_GROUP);
    assertThat(count("g_client")).isZero();
  }

  @Test
  void onlyMembersOfTheChosenSuperGroupsMaySignIn() {
    var digit = given.committee("digit");
    var alice = given.member("alice");
    given.membership(alice, given.group("digit25", digit), given.post("Member"));
    String client = create(officialClient("Calendar").addRestrictions(digit.toString()));

    assertThat(signInTo(client, alice, "profile").location()).contains("/oauth2/consent?");
    assertThat(signInTo(client, given.member("bruno"), "profile").body())
        .contains("<meta name=\"gamma-error-kind\" content=\"no-access-to-client\">");
  }

  @Test
  void onlyAClientCreatedForItMayAskForTheEmail() {
    var alice = given.member("alice");
    String without = create(officialClient("Without"));
    String with = create(officialClient("With").setEmailScope(true));

    assertThat(signInTo(without, alice, "email").location())
        .startsWith("https://example.org/callback?error=invalid_scope");
    assertThat(signInTo(with, alice, "email").location()).contains("/oauth2/consent?");
  }

  private String create(CreateOfficialClientRequest.Builder request) {
    var created = clients(this.admin).createOfficialClient(request.build());
    return page(this.admin, created.getId()).getClientId();
  }

  private Page signInTo(String client, Person person, String scope) {
    return signIn(person)
        .get(
            "/oauth2/authorize?response_type=code&state=abc&client_id=%s&scope=openid%%20%s&redirect_uri=https://example.org/callback"
                .formatted(client, scope));
  }

  @Test
  void restrictionsLockSuperGroupsInTheSameOrderAsYearbookChanges() {
    var first = given.superGroup(new UUID(0, 1), "digit", "committee");
    var second = given.superGroup(new UUID(0, 2), "didit", "alumni");
    var request =
        officialClient("Calendar")
            .addRestrictions(second.toString())
            .addRestrictions(first.toString())
            .build();

    String lock = "SELECT 1 FROM g_super_group WHERE super_group_id=? FOR UPDATE";
    var created =
        hold(lock, first)
            .during(
                () -> clients(this.admin).createOfficialClient(request),
                other -> other.queryForObject(lock, Integer.class, second));

    assertThat(page(this.admin, created.getId()).getRestrictionsList()).hasSize(2);
  }

  @Test
  void restrictingToManySuperGroupsTakesNoMoreQueriesThanToOne() {
    var one = officialClient("One").addRestrictions(given.superGroup("digit", "c").toString());
    var many = officialClient("Many");
    for (int i = 0; i < 7; i++) {
      many.addRestrictions(given.superGroup("sg" + i, "c").toString());
    }
    clients(this.admin).listOfficialClients(ListOfficialClientsRequest.getDefaultInstance());

    withinQueries(9, () -> clients(this.admin).createOfficialClient(one.build()));
    var created = withinQueries(9, () -> clients(this.admin).createOfficialClient(many.build()));

    assertThat(page(this.admin, created.getId()).getRestrictionsList()).hasSize(7);
  }

  private List<String> scopes() {
    return db.queryForList("SELECT scope FROM g_client_scope", String.class);
  }
}
