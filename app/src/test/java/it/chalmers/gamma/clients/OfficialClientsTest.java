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
import java.sql.SQLException;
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
    var digit = given.superGroup("digit", "committee");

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
    var digit = given.superGroup("digit", "committee").toString();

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
            .addRestrictions(given.superGroup("digit", "committee").toString())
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
  void aClientIsNotOpenedToEveryoneBecauseItsSuperGroupIsDeletedMeanwhile() throws Exception {
    var digit = given.superGroup("digit", "committee");
    var request = officialClient("Calendar").addRestrictions(digit.toString()).build();

    try (var deletion =
        hold("DELETE FROM g_super_group WHERE super_group_id=? RETURNING super_group_id", digit)) {
      var creation = inBackground(() -> clients(this.admin).createOfficialClient(request));
      deletion.awaitWaiter().commit();

      assertThat(refused(creation::answer).fields()).isEqualTo(NO_SUCH_SUPER_GROUP);
    }
    assertThat(count("g_client")).isZero();
  }

  @Test
  void restrictingToManySuperGroupsTakesNoMoreQueriesThanToOne() throws SQLException {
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

  private int count(String table) {
    return db.queryForObject("SELECT count(*) FROM " + table, Integer.class);
  }
}
