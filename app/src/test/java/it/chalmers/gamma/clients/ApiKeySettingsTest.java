package it.chalmers.gamma.clients;

import static it.chalmers.gamma.clients.Requests.MODIFIED_MEANWHILE;
import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.rpc.v1.ApiKeyAccountScaffoldSettings;
import it.chalmers.gamma.rpc.v1.ApiKeyAccountScaffoldType;
import it.chalmers.gamma.rpc.v1.ApiKeyInfoSettings;
import it.chalmers.gamma.rpc.v1.ApiKeysServiceRpc;
import it.chalmers.gamma.rpc.v1.GetApiKeyRequest;
import it.chalmers.gamma.rpc.v1.GetApiKeyResponse;
import it.chalmers.gamma.rpc.v1.SetApiKeyAccountScaffoldSettingsRequest;
import it.chalmers.gamma.rpc.v1.SetApiKeyInfoSettingsRequest;
import it.chalmers.gamma.testing.GammaTest;
import it.chalmers.gamma.testing.Given.ApiKey;
import it.chalmers.gamma.testing.Refused;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** Which super group types an api key may read. */
class ApiKeySettingsTest extends GammaTest {

  private static final Map<String, String> NO_SUCH_TYPE =
      Map.of("superGroupTypes", "A chosen super group type does not exist.");

  private ApiKeysServiceRpc keys;

  @BeforeEach
  void signInAsAdmin() {
    this.keys = signIn(given.admin("admin")).rpc(ApiKeysServiceRpc.class);
    given.superGroupType("committee");
    given.superGroupType("board");
  }

  @Test
  void theSettingsAreSavedAndCanBeSavedAgainWithoutReloading() {
    var key = given.apiKey("INFO");

    var first = saveInfo(key, 0, "committee", "board", "committee");
    assertThat(first).isEqualTo(info(1, "committee", "board"));

    var second = saveInfo(key, first.getVersion(), "board");
    assertThat(second).isEqualTo(info(2, "board"));
    assertThat(open(key).getInfoSettings()).isEqualTo(second);
  }

  @Test
  void whatIsSavedDecidesWhatTheKeyReads() {
    var bruno = given.member("bruno");
    given.gdprTraining(bruno);
    given.membership(
        bruno,
        given.group("digit24", given.superGroup("digit", "committee")),
        given.post("Chairman"));
    given.superGroup("styrit", "board");
    var info = given.apiKey("INFO", "committee");
    var scaffold = given.apiKey("ACCOUNT_SCAFFOLD", "committee");
    assertThat(with(scaffold).getJson("/api/account-scaffold/v1/users").body()).isEqualTo("[]");

    saveInfo(info, 0, "board");
    saveScaffold(scaffold, 0, type("board", false), type("committee", true));

    assertThat(open(info).getSuperGroupTypesList()).containsExactly("board", "committee");
    assertThat(values(with(info).getJson("/api/info/v1/blob").body(), "name"))
        .containsExactly("styrit");
    assertThat(values(with(scaffold).getJson("/api/account-scaffold/v1/users").body(), "cid"))
        .containsExactly("bruno");
  }

  @Test
  void settingsThatSomeoneElseSavedAreNotSavedOver() {
    var key = given.apiKey("INFO");
    saveInfo(key, 0, "committee");

    assertStale(refused(() -> saveInfo(key, 0, "board")));

    assertThat(open(key).getInfoSettings()).isEqualTo(info(1, "committee"));
  }

  @Test
  void ofTwoWhoSaveAtTheSameTimeOnlyTheFirstIsSaved() {
    var key = given.apiKey("INFO", "committee");

    var refused =
        refused(() ->
            hold("UPDATE g_api_key_settings SET version=1 WHERE version=0 RETURNING version")
                .during(() -> saveInfo(key, 0, "board")));

    assertStale(refused);
    assertThat(open(key).getInfoSettings()).isEqualTo(info(1, "committee"));
  }

  @Test
  void settingsFromBeforeThereWereVersionsAreSavedOnce() {
    var key = given.apiKey("INFO", "committee");
    db.update("UPDATE g_api_key_settings SET version=NULL");
    assertThat(open(key).getInfoSettings()).isEqualTo(info(0, "committee"));

    assertThat(saveInfo(key, 0, "board")).isEqualTo(info(1, "board"));

    assertStale(refused(() -> saveInfo(key, 0)));
  }

  @Test
  void aTypeThatDoesNotExistStopsTheWholeChange() {
    var info = given.apiKey("INFO", "committee");
    var scaffold = given.apiKey("ACCOUNT_SCAFFOLD", "committee");

    for (String unknown : List.of("gone", "Not a type!", "")) {
      var refused = refused(() -> saveInfo(info, 0, "board", unknown));
      assertThat(refused.code()).isEqualTo("invalid_argument");
      assertThat(refused.fields()).isEqualTo(NO_SUCH_TYPE);
      assertThat(
              refused(() -> saveScaffold(scaffold, 0, type("board", true), type(unknown, true)))
                  .fields())
          .isEqualTo(NO_SUCH_TYPE);
    }

    assertThat(open(info).getInfoSettings()).isEqualTo(info(0, "committee"));
    assertThat(open(scaffold).getAccountScaffoldSettings())
        .isEqualTo(scaffold(0, type("committee", false)));
  }

  @Test
  void aTypeThatIsDeletedMeanwhileStopsTheWholeChange() {
    var key = given.apiKey("INFO", "committee");

    var refused =
        refused(() ->
            hold("DELETE FROM g_super_group_type WHERE super_group_type_name='board' RETURNING 1")
                .during(() -> saveInfo(key, 0, "board")));

    assertThat(refused.fields()).isEqualTo(NO_SUCH_TYPE);
    assertThat(open(key).getInfoSettings()).isEqualTo(info(0, "committee"));
  }

  @Test
  void aKeyThatIsDeletedMeanwhileGetsNoSettings() {
    var key = given.apiKey("INFO");

    var saving =
        refused(() ->
            hold("DELETE FROM g_api_key WHERE api_key_id=? RETURNING api_key_id", key.uuid())
                .during(() -> saveInfo(key, 0, "board")));

    assertStale(saving);
    assertThat(count("g_api_key_to_super_group_type")).isZero();
    var refused = refused(() -> saveInfo(key, 0));
    assertThat(refused.code()).isEqualTo("not_found");
    assertThat(refused.text()).isEqualTo("This api key was not found.");
  }

  @Test
  void aTypeCanAskForManagedAccounts() {
    var key = given.apiKey("ACCOUNT_SCAFFOLD");

    var saved = saveScaffold(key, 0, type("committee", true), type("board", false));

    assertThat(saved).isEqualTo(scaffold(1, type("committee", true), type("board", false)));
    assertThat(open(key).getAccountScaffoldSettings().getVersion()).isEqualTo(1);
    assertThat(open(key).getAccountScaffoldSettings().getSuperGroupTypesList())
        .containsExactlyInAnyOrder(type("committee", true), type("board", false));
  }

  @Test
  void onlyTheKeyThatAskedForManagedAccountsAsksForThem() {
    var asks = given.apiKey("ACCOUNT_SCAFFOLD");
    var other = given.apiKey("ACCOUNT_SCAFFOLD");
    saveScaffold(asks, 0, type("committee", true));
    saveScaffold(other, 0, type("committee", false));

    assertThat(open(other).getAccountScaffoldSettings())
        .isEqualTo(scaffold(1, type("committee", false)));
  }

  @Test
  void ofATypeChosenTwiceTheFirstCounts() {
    var key = given.apiKey("ACCOUNT_SCAFFOLD");

    var saved = saveScaffold(key, 0, type("committee", false), type("committee", true));

    assertThat(saved).isEqualTo(scaffold(1, type("committee", false)));
    assertThat(open(key).getAccountScaffoldSettings()).isEqualTo(saved);
  }

  @Test
  void aTypeThatIsRemovedForgetsThatItAskedForManagedAccounts() {
    var key = given.apiKey("ACCOUNT_SCAFFOLD");
    saveScaffold(key, 0, type("committee", true));
    saveScaffold(key, 1);

    saveScaffold(key, 2, type("committee", false));

    assertThat(open(key).getAccountScaffoldSettings())
        .isEqualTo(scaffold(3, type("committee", false)));
  }

  @Test
  void aScaffoldKeyIsNotSavedOverEither() {
    var key = given.apiKey("ACCOUNT_SCAFFOLD");
    saveScaffold(key, 0, type("committee", true));

    assertStale(refused(() -> saveScaffold(key, 0)));

    assertThat(open(key).getAccountScaffoldSettings())
        .isEqualTo(scaffold(1, type("committee", true)));
  }

  @Test
  void aKeyTakesOnlyTheSettingsOfItsKind() {
    var client = given.keyOf(given.officialClient("official"));

    for (var refused :
        List.of(
            refused(() -> saveInfo(client, 0)),
            refused(() -> saveInfo(given.apiKey("ACCOUNT_SCAFFOLD"), 0)),
            refused(() -> saveScaffold(client, 0)),
            refused(() -> saveScaffold(given.apiKey("INFO"), 0)))) {
      assertThat(refused.code()).isEqualTo("failed_precondition");
      assertThat(refused.text()).isEqualTo("This api key has no such settings.");
    }
  }

  private ApiKeyInfoSettings saveInfo(ApiKey key, int version, String... types) {
    return this.keys
        .setApiKeyInfoSettings(
            SetApiKeyInfoSettingsRequest.newBuilder()
                .setId(key.id())
                .setVersion(version)
                .addAllSuperGroupTypes(List.of(types))
                .build())
        .getSettings();
  }

  private ApiKeyAccountScaffoldSettings saveScaffold(
      ApiKey key, int version, ApiKeyAccountScaffoldType... types) {
    return this.keys
        .setApiKeyAccountScaffoldSettings(
            SetApiKeyAccountScaffoldSettingsRequest.newBuilder()
                .setId(key.id())
                .setVersion(version)
                .addAllSuperGroupTypes(List.of(types))
                .build())
        .getSettings();
  }

  private GetApiKeyResponse open(ApiKey key) {
    return this.keys.getApiKey(GetApiKeyRequest.newBuilder().setId(key.id()).build());
  }

  private static ApiKeyInfoSettings info(int version, String... types) {
    return ApiKeyInfoSettings.newBuilder()
        .setVersion(version)
        .addAllSuperGroupTypes(List.of(types))
        .build();
  }

  private static ApiKeyAccountScaffoldSettings scaffold(
      int version, ApiKeyAccountScaffoldType... types) {
    return ApiKeyAccountScaffoldSettings.newBuilder()
        .setVersion(version)
        .addAllSuperGroupTypes(List.of(types))
        .build();
  }

  private static ApiKeyAccountScaffoldType type(String name, boolean managed) {
    return ApiKeyAccountScaffoldType.newBuilder().setType(name).setRequiresManaged(managed).build();
  }

  private static void assertStale(Refused refused) {
    assertThat(refused.code()).isEqualTo("aborted");
    assertThat(refused.text()).isEqualTo(MODIFIED_MEANWHILE);
  }
}
