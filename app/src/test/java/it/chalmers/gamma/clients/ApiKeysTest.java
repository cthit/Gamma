package it.chalmers.gamma.clients;

import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.rpc.v1.ApiKeyCredentials;
import it.chalmers.gamma.rpc.v1.ApiKeyDetails;
import it.chalmers.gamma.rpc.v1.ApiKeyInfoSettings;
import it.chalmers.gamma.rpc.v1.ApiKeysServiceRpc;
import it.chalmers.gamma.rpc.v1.CreateApiKeyRequest;
import it.chalmers.gamma.rpc.v1.DeleteApiKeyRequest;
import it.chalmers.gamma.rpc.v1.GetApiKeyRequest;
import it.chalmers.gamma.rpc.v1.GetApiKeyResponse;
import it.chalmers.gamma.rpc.v1.ListApiKeyTypesRequest;
import it.chalmers.gamma.rpc.v1.ListApiKeysRequest;
import it.chalmers.gamma.rpc.v1.ResetApiKeyTokenRequest;
import it.chalmers.gamma.testing.Browser;
import it.chalmers.gamma.testing.GammaTest;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class ApiKeysTest extends GammaTest {

  private Browser admin;
  private ApiKeysServiceRpc keys;

  @BeforeEach
  void signInAsAdmin() {
    this.admin = signIn(given.admin("admin"));
    this.keys = this.admin.rpc(ApiKeysServiceRpc.class);
  }

  @Test
  void aNewKeyIsListedAndStartsWithoutSuperGroupTypes() {
    given.superGroupType("society");
    given.superGroupType("board");

    var created = create(newKey("INFO")).getApiKeyId();

    var details =
        ApiKeyDetails.newBuilder()
            .setId(created)
            .setPrettyName("Sync")
            .setKeyType("INFO")
            .setSvDescription("Synken")
            .setEnDescription("The sync")
            .build();
    assertThat(list()).containsExactly(details);
    assertThat(open(created))
        .isEqualTo(
            GetApiKeyResponse.newBuilder()
                .setApiKey(details)
                .setInfoSettings(ApiKeyInfoSettings.getDefaultInstance())
                .addSuperGroupTypes("board")
                .addSuperGroupTypes("society")
                .build());
  }

  @Test
  void onlyKeysThatReadGroupsHaveSettings() {
    given.superGroupType("committee");

    var scaffold = open(create(newKey("ACCOUNT_SCAFFOLD")).getApiKeyId());
    assertThat(scaffold.hasAccountScaffoldSettings()).isTrue();
    assertThat(scaffold.hasInfoSettings()).isFalse();
    assertThat(scaffold.getSuperGroupTypesList()).containsExactly("committee");

    var allowList = open(create(newKey("ALLOW_LIST")).getApiKeyId());
    assertThat(allowList.hasAccountScaffoldSettings()).isFalse();
    assertThat(allowList.hasInfoSettings()).isFalse();
    assertThat(allowList.getSuperGroupTypesList()).isEmpty();
  }

  @Test
  void aKeyWhoseSettingsCannotBeStoredIsNotMade() {
    try (var _ = failing("INSERT ON g_api_key_settings")) {
      assertThat(refused(() -> create(newKey("INFO"))).code()).isEqualTo("internal");
    }

    assertThat(list()).isEmpty();
    assertThat(count("g_text")).isZero();
  }

  @Test
  void theTokenOfANewKeyWorksAtOnce() {
    var credentials = create(newKey("INFO"));

    assertThat(credentials.getToken()).matches("[A-Za-z0-9]{32}");
    assertThat(blobStatus(credentials)).isEqualTo(200);
  }

  @Test
  void aKeyForAClientIsOnlyMadeWithTheClient() {
    assertThat(
            this.keys
                .listApiKeyTypes(ListApiKeyTypesRequest.getDefaultInstance())
                .getKeyTypesList())
        .containsExactly("ACCOUNT_SCAFFOLD", "INFO", "ALLOW_LIST");

    for (String type : List.of("CLIENT", "OTHER", "")) {
      var refused = refused(() -> this.keys.createApiKey(newKey(type).build()));
      assertThat(refused.code()).isEqualTo("invalid_argument");
      assertThat(refused.fields()).isEqualTo(Map.of("keyType", "Choose a key type"));
    }
    assertThat(list()).isEmpty();
  }

  @Test
  void theNameIsWhatAFormNeeds() {
    assertThat(refusedFields(newKey("INFO").clearPrettyName()))
        .isEqualTo(Map.of("prettyName", "Cannot be empty"));
    assertThat(refusedFields(newKey("INFO").setPrettyName("n".repeat(31))))
        .isEqualTo(Map.of("prettyName", "Must be between 2 and 30"));
    assertThat(refusedFields(CreateApiKeyRequest.newBuilder().setSvDescription("<b>")))
        .isEqualTo(
            Map.of(
                "prettyName", "Cannot be empty",
                "svDescription", "Cannot have illegal html characters",
                "keyType", "Choose a key type"));
    assertThat(list()).isEmpty();
  }

  @Test
  void aNewTokenReplacesTheOldOne() {
    var old = create(newKey("INFO"));
    var another = create(newKey("INFO"));

    var reset =
        this.keys
            .resetApiKeyToken(ResetApiKeyTokenRequest.newBuilder().setId(old.getApiKeyId()).build())
            .getCredentials();

    assertThat(reset.getApiKeyId()).isEqualTo(old.getApiKeyId());
    assertThat(reset.getToken()).matches("[A-Za-z0-9]{32}");
    assertThat(blobStatus(old)).isEqualTo(401);
    assertThat(blobStatus(reset)).isEqualTo(200);
    assertThat(blobStatus(another)).isEqualTo(200);
  }

  @Test
  void theOwnerGivesTheKeyOfTheirClientANewToken() {
    var alice = given.member("alice");
    var client = given.clientOf(alice, "own");
    var old = given.keyOf(client);

    var reset =
        signIn(alice)
            .rpc(ApiKeysServiceRpc.class)
            .resetApiKeyToken(ResetApiKeyTokenRequest.newBuilder().setId(old.id()).build())
            .getCredentials();

    assertThat(with(old).getJson("/api/client/v1/users").status()).isEqualTo(401);
    given.approval(alice, client);
    assertThat(with(reset).getJson("/api/client/v1/users").body()).contains(alice.id());
  }

  @Test
  void aDeletedKeyStopsWorkingAndLeavesNothingBehind() {
    var key = given.apiKey("ACCOUNT_SCAFFOLD", "committee");
    db.update(
        """
        INSERT INTO g_api_key_account_scaffold_requires_managed(settings_id,super_group_type_name,created_at)
        SELECT settings_id,super_group_type_name,now() FROM g_api_key_to_super_group_type
        """);

    this.keys.deleteApiKey(delete(key.id()));

    assertThat(with(key).getJson("/api/account-scaffold/v1/users").status()).isEqualTo(401);
    assertThat(list()).isEmpty();
    for (String table :
        List.of(
            "g_api_key_settings",
            "g_api_key_to_super_group_type",
            "g_api_key_account_scaffold_requires_managed",
            "g_text")) {
      assertThat(count(table)).as(table).isZero();
    }
  }

  @Test
  void aClientStaysWhenItsKeyIsDeleted() {
    var client = given.officialClient("official");
    var key = given.keyOf(client);

    this.keys.deleteApiKey(delete(key.id()));

    var page = Requests.page(this.admin, client.id());
    assertThat(page.hasApiKey()).isFalse();
    assertThat(page.getEnDescription()).isEqualTo("The client official");
  }

  @Test
  void deletingAClientWhileAnAdminDeletesItsKeyRemovesBothDescriptions() {
    var client = given.officialClient("official");
    var key = given.keyOf(client);

    var refused =
        refused(() ->
            hold("SELECT 1 FROM g_client_api_key WHERE client_uid=? FOR UPDATE", client.uuid())
                .during(
                    () -> this.keys.deleteApiKey(delete(key.id())),
                    other ->
                        other.update("DELETE FROM g_client WHERE client_uid=?", client.uuid())));

    assertThat(refused.code()).isEqualTo("not_found");
    assertThat(refused.text()).isEqualTo("This api key was not found.");
    assertThat(count("g_client")).isZero();
    assertThat(count("g_api_key")).isZero();
    assertThat(count("g_text")).isZero();
  }

  @Test
  void aKeyThatDoesNotExistIsNotFound() {
    String gone = given.apiKey("INFO").id();
    this.keys.deleteApiKey(delete(gone));

    for (String id : List.of(gone, UUID.randomUUID().toString(), "1-2-3-4-5", "")) {
      List<Runnable> calls =
          List.of(
              () -> open(id),
              () -> this.keys.deleteApiKey(delete(id)),
              () ->
                  this.keys.resetApiKeyToken(
                      ResetApiKeyTokenRequest.newBuilder().setId(id).build()));
      for (var call : calls) {
        var refused = refused(call);
        assertThat(refused.code()).isEqualTo("not_found");
        assertThat(refused.text()).isEqualTo("This api key was not found.");
      }
    }
  }

  private static CreateApiKeyRequest.Builder newKey(String type) {
    return CreateApiKeyRequest.newBuilder()
        .setPrettyName("Sync")
        .setSvDescription("Synken")
        .setEnDescription("The sync")
        .setKeyType(type);
  }

  private ApiKeyCredentials create(CreateApiKeyRequest.Builder request) {
    return this.keys.createApiKey(request.build()).getCredentials();
  }

  private Map<String, String> refusedFields(CreateApiKeyRequest.Builder request) {
    return refused(() -> create(request)).fields();
  }

  private List<ApiKeyDetails> list() {
    return this.keys.listApiKeys(ListApiKeysRequest.getDefaultInstance()).getApiKeysList();
  }

  private GetApiKeyResponse open(String id) {
    return this.keys.getApiKey(GetApiKeyRequest.newBuilder().setId(id).build());
  }

  private static DeleteApiKeyRequest delete(String id) {
    return DeleteApiKeyRequest.newBuilder().setId(id).build();
  }

  private Browser with(ApiKeyCredentials key) {
    return browser()
        .with("Authorization", "pre-shared " + key.getApiKeyId() + ":" + key.getToken());
  }

  private int blobStatus(ApiKeyCredentials key) {
    return with(key).getJson("/api/info/v1/blob").status();
  }
}
