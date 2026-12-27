package it.chalmers.gamma.clients;

import static it.chalmers.gamma.clients.Requests.CLIENT_NOT_FOUND;
import static it.chalmers.gamma.clients.Requests.NOT_AUTHORIZED;
import static it.chalmers.gamma.clients.Requests.changeAuthority;
import static it.chalmers.gamma.clients.Requests.clients;
import static it.chalmers.gamma.clients.Requests.delete;
import static it.chalmers.gamma.clients.Requests.deleteAuthority;
import static it.chalmers.gamma.clients.Requests.newAuthority;
import static it.chalmers.gamma.clients.Requests.nobody;
import static it.chalmers.gamma.clients.Requests.page;
import static it.chalmers.gamma.clients.Requests.people;
import static it.chalmers.gamma.clients.Requests.resetSecret;
import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.rpc.v1.ApiKeysServiceRpc;
import it.chalmers.gamma.rpc.v1.GetApiKeyRequest;
import it.chalmers.gamma.rpc.v1.ResetApiKeyTokenRequest;
import it.chalmers.gamma.testing.Browser;
import it.chalmers.gamma.testing.GammaTest;
import it.chalmers.gamma.testing.Given;
import it.chalmers.gamma.testing.Person;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class ClientOwnershipTest extends GammaTest {

  private Person alice;
  private Given.Client client;
  private Given.ApiKey key;
  private StoredAuthorities authorities;

  @BeforeEach
  void aliceOwnsAClient() {
    this.alice = given.member("alice");
    this.client = given.clientOf(this.alice, "own");
    this.key = given.keyOf(this.client);
    this.authorities = new StoredAuthorities(db, this.client);
    given.authority(this.client, "staff", this.alice);
  }

  @Test
  void aStrangerCanNeitherSeeNorChangeTheClient() {
    assertHasNoAccess(signIn(given.member("mallory")), this.client);

    assertThat(this.authorities.people("staff")).containsExactly("alice");
    assertThat(this.authorities.names()).containsExactly("staff");
    assertThat(with(this.key).getJson("/api/client/v1/groups").status()).isEqualTo(200);
  }

  @Test
  void anOfficialClientIsNobodysOwn() {
    var official = given.officialClient("official");
    given.authority(official, "staff", this.alice);

    assertHasNoAccess(signIn(this.alice), official);
  }

  private void assertHasNoAccess(Browser stranger, Given.Client someClient) {
    String id = someClient.id();
    String secret =
        db.queryForObject(
            "SELECT client_secret FROM g_client WHERE client_uid=?",
            String.class,
            someClient.uuid());
    Map<String, Runnable> calls =
        Map.of(
            "open", () -> page(stranger, id),
            "reset the secret", () -> clients(stranger).resetClientSecret(resetSecret(id)),
            "delete", () -> clients(stranger).deleteClient(delete(id)),
            "add an authority",
                () -> clients(stranger).createClientAuthority(newAuthority(id, "own", nobody())),
            "change an authority",
                () ->
                    clients(stranger)
                        .setClientAuthorityMembers(
                            changeAuthority(id, "staff", people(this.alice), nobody())),
            "delete an authority",
                () -> clients(stranger).deleteClientAuthority(deleteAuthority(id, "staff")));
    calls.forEach((name, call) -> assertDenied(name, call));
    assertThat(
            db.queryForObject(
                "SELECT client_secret FROM g_client WHERE client_uid=?",
                String.class,
                someClient.uuid()))
        .isEqualTo(secret);
  }

  @Test
  void aStrangerIsNotToldWhatIsWrongWithTheirInput() {
    var stranger = clients(signIn(given.member("mallory")));
    String id = this.client.id();

    assertDenied(
        "a bad name",
        () -> stranger.createClientAuthority(newAuthority(id, "", nobody().addUserIds("x"))));
    assertDenied(
        "bad members",
        () ->
            stranger.setClientAuthorityMembers(
                changeAuthority(id, "", nobody().addUserIds("x"), nobody())));
    assertDenied(
        "no such authority", () -> stranger.deleteClientAuthority(deleteAuthority(id, "missing")));
  }

  @Test
  void aMemberCannotTellAMissingClientFromSomeoneElses() {
    assertDenied(
        "missing", () -> page(signIn(given.member("mallory")), UUID.randomUUID().toString()));
  }

  @Test
  void onlyAdminsAndTheOwnerOpenTheApiKeyOfAClient() {
    var open = GetApiKeyRequest.newBuilder().setId(this.key.id()).build();

    assertThat(keys(signIn(this.alice)).getApiKey(open).getApiKey().getId())
        .isEqualTo(this.key.id());
    assertThat(keys(signIn(given.admin("admin"))).getApiKey(open).getApiKey().getKeyType())
        .isEqualTo("CLIENT");
    assertDenied("open", () -> keys(signIn(given.member("mallory"))).getApiKey(open));
  }

  @Test
  void aStrangerCannotResetTheApiKeyOfAClient() {
    var mallory = keys(signIn(given.member("mallory")));

    assertDenied("reset", () -> mallory.resetApiKeyToken(resetToken(this.key)));

    assertThat(with(this.key).getJson("/api/client/v1/groups").status()).isEqualTo(200);
  }

  @Test
  void theOwnerOfAClientGetsNoOtherKeys() {
    var others =
        List.of(
            given.apiKey("INFO"),
            given.keyOf(given.officialClient("official")),
            new Given.ApiKey(UUID.randomUUID(), "none"));
    var owner = keys(signIn(this.alice));

    for (var other : others) {
      assertDenied("reset", () -> owner.resetApiKeyToken(resetToken(other)));
      assertDenied(
          "open", () -> owner.getApiKey(GetApiKeyRequest.newBuilder().setId(other.id()).build()));
    }
  }

  @Test
  void aClientWaitingToBeDeletedDoesNotHoldUpDeletingAnotherClient() {
    var owner = clients(signIn(this.alice));
    var bruno = given.member("bruno");
    var other = given.clientOf(bruno, "other");
    var otherOwner = clients(signIn(bruno));

    hold("SELECT 1 FROM g_client WHERE client_uid=? FOR UPDATE", this.client.uuid())
        .during(
            () -> owner.deleteClient(delete(this.client.id())),
            held -> otherOwner.deleteClient(delete(other.id())));

    assertThat(count("g_client")).isZero();
  }

  @Test
  void anAdminManagesTheClientOfAMember() {
    var admin = signIn(given.admin("admin"));
    String id = this.client.id();

    clients(admin).createClientAuthority(newAuthority(id, "board", people(this.alice)));
    clients(admin)
        .setClientAuthorityMembers(changeAuthority(id, "staff", people(this.alice), nobody()));

    assertThat(this.authorities.people("board")).containsExactly("alice");
    assertThat(this.authorities.people("staff")).isEmpty();
    clients(admin).deleteClient(delete(id));
    assertThat(refused(() -> page(admin, id)).text()).isEqualTo(CLIENT_NOT_FOUND);
  }

  @Test
  void anAdminCanChangeAndDeleteAuthoritiesOnAClientWithoutAnOwner() {
    var official = given.officialClient("official");
    given.authority(official, "staff");
    var authorities = new StoredAuthorities(db, official);
    var admin = clients(signIn(given.admin("admin")));

    admin.setClientAuthorityMembers(
        changeAuthority(official.id(), "staff", nobody(), people(this.alice)));
    assertThat(authorities.people("staff")).containsExactly("alice");

    admin.deleteClientAuthority(deleteAuthority(official.id(), "staff"));
    assertThat(authorities.names()).isEmpty();
  }

  @Test
  void aClientThatDoesNotExistIsNotFoundByAnAdmin() {
    var admin = clients(signIn(given.admin("admin")));
    String missing = UUID.randomUUID().toString();
    List<Runnable> calls =
        List.of(
            () -> admin.resetClientSecret(resetSecret(missing)),
            () -> admin.deleteClient(delete(missing)),
            () -> admin.createClientAuthority(newAuthority(missing, "staff", nobody())),
            () ->
                admin.setClientAuthorityMembers(
                    changeAuthority(missing, "staff", nobody(), nobody())),
            () -> admin.deleteClientAuthority(deleteAuthority(missing, "staff")));

    for (var call : calls) assertNotFound(call);
  }

  @Test
  void anIdHasToBeWrittenAsAUuid() {
    var owner = signIn(this.alice);

    for (String id : List.of("", "1-2-3-4-5", this.client.clientId())) {
      assertNotFound(() -> page(owner, id));
      assertNotFound(() -> clients(owner).deleteClient(delete(id)));
    }
    assertThat(page(owner, this.client.id().toUpperCase()).getId()).isEqualTo(this.client.id());
  }

  private static void assertNotFound(Runnable call) {
    var refused = refused(call);
    assertThat(refused.code()).isEqualTo("not_found");
    assertThat(refused.text()).isEqualTo(CLIENT_NOT_FOUND);
  }

  private static void assertDenied(String what, Runnable call) {
    var refused = refused(call);
    assertThat(refused.code()).as(what).isEqualTo("permission_denied");
    assertThat(refused.text()).as(what).isEqualTo(NOT_AUTHORIZED);
  }

  private static ApiKeysServiceRpc keys(Browser browser) {
    return browser.rpc(ApiKeysServiceRpc.class);
  }

  private static ResetApiKeyTokenRequest resetToken(Given.ApiKey key) {
    return ResetApiKeyTokenRequest.newBuilder().setId(key.id()).build();
  }
}
