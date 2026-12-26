package it.chalmers.gamma.groups.yearbook;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.entry;

import it.chalmers.gamma.rpc.v1.ApiKeyAccountScaffoldSettings;
import it.chalmers.gamma.rpc.v1.ApiKeyAccountScaffoldType;
import it.chalmers.gamma.rpc.v1.ApiKeyInfoSettings;
import it.chalmers.gamma.rpc.v1.ApiKeysServiceRpc;
import it.chalmers.gamma.rpc.v1.DeleteSuperGroupTypeRequest;
import it.chalmers.gamma.rpc.v1.GetApiKeyRequest;
import it.chalmers.gamma.rpc.v1.GetApiKeyResponse;
import it.chalmers.gamma.rpc.v1.SetApiKeyAccountScaffoldSettingsRequest;
import it.chalmers.gamma.rpc.v1.SetApiKeyInfoSettingsRequest;
import it.chalmers.gamma.rpc.v1.SuperGroupTypesServiceRpc;
import it.chalmers.gamma.testing.Browser;
import it.chalmers.gamma.testing.Given.ApiKey;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** The settings of a key decide which part of the directory it reads. */
class ApiKeySettingsTest extends YearbookSetup {

  private static final String BLOB = "/api/info/v1/blob";

  private Browser admin;

  @BeforeEach
  void twoTypes() {
    superGroup("digIT", "committee");
    superGroup("styrIT", "board");
    this.admin = signIn(given.admin("alice"));
  }

  @Test
  void anInfoKeyReadsTheTypesThatAnAdminChoseLast() {
    var key = given.apiKey("INFO", "committee");

    var saved = saveInfo(key, 0, "board", "board");

    var settings =
        ApiKeyInfoSettings.newBuilder().setVersion(1).addSuperGroupTypes("board").build();
    assertThat(saved).isEqualTo(settings);
    assertThat(page(key).getInfoSettings()).isEqualTo(settings);
    assertThat(page(key).getSuperGroupTypesList()).containsExactly("board", "committee");
    assertThat(values(with(key).getJson(BLOB).body(), "name")).containsExactly("styrit");
  }

  @Test
  void anAccountScaffoldKeyRemembersWhichTypesHaveManagedAccounts() {
    var key = given.apiKey("ACCOUNT_SCAFFOLD");
    var alice = given.member("scaffolded");
    gdprTrained(alice);
    given.membership(alice, group("digIT24", superGroup("didIT", "committee")), given.post("Post"));
    var types =
        new ApiKeyAccountScaffoldType[] {
          ApiKeyAccountScaffoldType.newBuilder().setType("board").build(),
          ApiKeyAccountScaffoldType.newBuilder()
              .setType("committee")
              .setRequiresManaged(true)
              .build()
        };
    var request =
        SetApiKeyAccountScaffoldSettingsRequest.newBuilder()
            .setId(key.id())
            .addSuperGroupTypes(types[0])
            .addSuperGroupTypes(types[1])
            .build();

    var saved = this.admin.rpc(ApiKeysServiceRpc.class).setApiKeyAccountScaffoldSettings(request);

    assertThat(saved.getSettings())
        .isEqualTo(
            ApiKeyAccountScaffoldSettings.newBuilder()
                .setVersion(1)
                .addSuperGroupTypes(types[0])
                .addSuperGroupTypes(types[1])
                .build());
    assertThat(page(key).getAccountScaffoldSettings().getSuperGroupTypesList())
        .containsExactlyInAnyOrder(types);
    assertThat(values(with(key).getJson("/api/account-scaffold/v1/users").body(), "cid"))
        .containsExactly("scaffolded");
  }

  @Test
  void settingsThatSomeoneElseChangedMeanwhileAreNotOverwritten() {
    var key = given.apiKey("INFO", "committee");
    saveInfo(key, 0, "board");

    var refused = refused(() -> saveInfo(key, 0, "committee"));

    assertThat(refused.code()).isEqualTo("aborted");
    assertThat(refused.text())
        .startsWith("This item was modified by someone else while you were editing it.");
    assertThat(page(key).getInfoSettings().getSuperGroupTypesList()).containsExactly("board");
  }

  @Test
  void aTypeThatDoesNotExistIsRefusedAndTheKeyKeepsItsTypes() {
    var key = given.apiKey("INFO", "committee");

    var refused = refused(() -> saveInfo(key, 0, "board", "society"));

    assertThat(refused.code()).isEqualTo("invalid_argument");
    assertThat(refused.fields())
        .containsExactly(entry("superGroupTypes", "A chosen super group type does not exist."));
    assertThat(page(key).getInfoSettings())
        .isEqualTo(ApiKeyInfoSettings.newBuilder().addSuperGroupTypes("committee").build());
  }

  @Test
  void aTypeThatAKeyReadsIsNotDeleted() {
    given.apiKey("INFO", "society");
    var types = this.admin.rpc(SuperGroupTypesServiceRpc.class);

    var refused =
        refused(() ->
            types.deleteSuperGroupType(
                DeleteSuperGroupTypeRequest.newBuilder().setType("society").build()));

    assertThat(refused.code()).isEqualTo("failed_precondition");
    assertThat(refused.text())
        .isEqualTo(
            "API keys still use this type. Remove it from their settings before deleting it.");
  }

  private ApiKeyInfoSettings saveInfo(ApiKey key, int version, String... types) {
    return this.admin
        .rpc(ApiKeysServiceRpc.class)
        .setApiKeyInfoSettings(
            SetApiKeyInfoSettingsRequest.newBuilder()
                .setId(key.id())
                .setVersion(version)
                .addAllSuperGroupTypes(List.of(types))
                .build())
        .getSettings();
  }

  private GetApiKeyResponse page(ApiKey key) {
    return this.admin
        .rpc(ApiKeysServiceRpc.class)
        .getApiKey(GetApiKeyRequest.newBuilder().setId(key.id()).build());
  }
}
