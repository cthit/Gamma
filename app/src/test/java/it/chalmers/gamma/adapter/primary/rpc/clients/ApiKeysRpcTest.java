package it.chalmers.gamma.adapter.primary.rpc.clients;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import it.chalmers.gamma.adapter.primary.rpc.RpcCode;
import it.chalmers.gamma.adapter.primary.rpc.RpcException;
import it.chalmers.gamma.app.apikey.ApiKeyFacade;
import it.chalmers.gamma.app.apikey.ApiKeySettingsFacade;
import it.chalmers.gamma.app.apikey.domain.ApiKeyScope;
import it.chalmers.gamma.app.apikey.domain.settings.ApiKeySettingsRepository;
import it.chalmers.gamma.app.authentication.AccessGuard;
import it.chalmers.gamma.app.supergroup.SuperGroupFacade;
import it.chalmers.gamma.rpc.v1.CreateApiKeyRequest;
import it.chalmers.gamma.rpc.v1.FieldViolations;
import it.chalmers.gamma.rpc.v1.GetApiKeyRequest;
import it.chalmers.gamma.rpc.v1.ResetApiKeyTokenRequest;
import it.chalmers.gamma.rpc.v1.SetApiKeyDirectorySettingsRequest;
import it.chalmers.gamma.rpc.v1.SetApiKeyScopesRequest;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class ApiKeysRpcTest {

  private static final UUID INFO_KEY = UUID.fromString("0b6d8a43-7f5e-4f4e-a5f5-d1c1a7d6e2b1");
  private static final UUID CLIENT_KEY = UUID.fromString("9c1e0e4a-1e43-4d7a-9a33-0c9d8d3b6c21");
  private static final UUID ALLOW_KEY = UUID.fromString("1d2e3f4a-5b6c-4d7e-8f9a-0b1c2d3e4f5a");

  private final List<String> calls = new ArrayList<>();

  private final ApiKeyFacade apiKeys =
      new ApiKeyFacade(null, null, null, null) {
        @Override
        public Optional<ApiKeyDTO> getById(UUID apiKeyId) {
          calls.add("get");
          if (apiKeyId.equals(INFO_KEY)) {
            return Optional.of(
                new ApiKeyDTO(
                    INFO_KEY,
                    1,
                    "Info",
                    "",
                    "",
                    List.of(
                        "profiles:read", "super-groups:read", "groups:read", "memberships:read"),
                    true,
                    true));
          }
          if (apiKeyId.equals(CLIENT_KEY)) {
            return Optional.of(
                new ApiKeyDTO(
                    CLIENT_KEY,
                    1,
                    "Client",
                    "",
                    "",
                    List.of("clients:self", "super-groups:read", "groups:read"),
                    false,
                    false));
          }
          if (apiKeyId.equals(ALLOW_KEY)) {
            return Optional.of(
                new ApiKeyDTO(
                    ALLOW_KEY, 1, "Allow", "", "", List.of("allowlist:write"), false, true));
          }
          throw new AccessGuard.AccessDeniedException();
        }

        @Override
        public String resetApiKey(UUID apiKeyId) {
          calls.add("reset");
          return "token";
        }

        @Override
        public int setScopes(UUID apiKeyId, int version, Set<ApiKeyScope> scopes) {
          calls.add("set scopes " + scopes.size());
          return version + 1;
        }

        @Override
        public CreatedApiKey create(NewApiKey newApiKey) {
          calls.add("create");
          throw new AssertionError("Must not create an invalid api key");
        }
      };

  private final ApiKeySettingsFacade settings =
      new ApiKeySettingsFacade(null, null) {
        @Override
        public int setDirectorySettings(UUID apiKeyId, ApiKeyDirectorySettingsDTO settings) {
          if (!List.of("committee", "society").containsAll(settings.superGroupTypes())) {
            throw new ApiKeySettingsRepository.SuperGroupTypeNotFoundRuntimeException();
          }
          calls.add("set directory settings " + settings.superGroupTypes());
          return settings.version() + 1;
        }
      };

  private final SuperGroupFacade superGroups =
      new SuperGroupFacade(null, null, null) {
        @Override
        public List<String> getAllTypes() {
          return List.of("committee", "society");
        }
      };

  private final ApiKeysRpc rpc = new ApiKeysRpc(this.apiKeys, this.settings, this.superGroups);

  @Test
  void resettingTheTokenOfAKeyTheUserMayNotSeeIsDeniedBeforeAnythingChanges() {
    assertThrows(
        AccessGuard.AccessDeniedException.class,
        () ->
            this.rpc.resetApiKeyToken(
                ResetApiKeyTokenRequest.newBuilder().setId(UUID.randomUUID().toString()).build()));
    assertEquals(List.of("get"), this.calls);
  }

  @Test
  void resettingTheTokenReturnsItOnce() {
    var credentials =
        this.rpc
            .resetApiKeyToken(
                ResetApiKeyTokenRequest.newBuilder().setId(INFO_KEY.toString()).build())
            .getCredentials();
    assertEquals(INFO_KEY.toString(), credentials.getApiKeyId());
    assertEquals("token", credentials.getToken());
    assertEquals(List.of("get", "reset"), this.calls);
  }

  @Test
  void anIdThatIsNotAUuidIsNotFound() {
    RpcException error =
        assertThrows(
            RpcException.class,
            () -> this.rpc.getApiKey(GetApiKeyRequest.newBuilder().setId("nope").build()));
    assertEquals(RpcCode.NOT_FOUND, error.code());
    assertTrue(this.calls.isEmpty());
  }

  @Test
  void clientSelfScopeCannotBeCreatedOnStandaloneKey() {
    RpcException error =
        assertThrows(
            RpcException.class,
            () ->
                this.rpc.createApiKey(
                    CreateApiKeyRequest.newBuilder()
                        .setPrettyName("Key")
                        .addScopes("clients:self")
                        .build()));
    assertEquals(RpcCode.INVALID_ARGUMENT, error.code());
    assertEquals("scopes", fields(error).getFirst());
    assertTrue(this.calls.isEmpty());
  }

  @Test
  void userOwnedClientKeyScopesCannotBeEdited() {
    RpcException error =
        assertThrows(
            RpcException.class,
            () ->
                this.rpc.setApiKeyScopes(
                    SetApiKeyScopesRequest.newBuilder()
                        .setId(CLIENT_KEY.toString())
                        .setVersion(1)
                        .addScopes("clients:self")
                        .addScopes("directory:read")
                        .build()));
    assertEquals(RpcCode.FAILED_PRECONDITION, error.code());
    assertEquals(List.of("get"), this.calls);
  }

  @Test
  void anEmptyApiKeyFormGetsAnErrorForItsName() {
    RpcException error =
        assertThrows(
            RpcException.class,
            () ->
                this.rpc.createApiKey(
                    CreateApiKeyRequest.newBuilder().addScopes("profiles:read").build()));
    assertEquals(List.of("prettyName"), fields(error));
  }

  @Test
  void anApiKeyNameLongerThanCanBeStoredIsAFieldError() {
    RpcException error =
        assertThrows(
            RpcException.class,
            () ->
                this.rpc.createApiKey(
                    CreateApiKeyRequest.newBuilder()
                        .addScopes("profiles:read")
                        .setPrettyName("A".repeat(31))
                        .build()));
    assertEquals(List.of("prettyName"), fields(error));
  }

  @Test
  void directorySettingsOnlyTakeSuperGroupTypesThatExist() {
    RpcException error =
        assertThrows(
            RpcException.class,
            () ->
                this.rpc.setApiKeyDirectorySettings(
                    SetApiKeyDirectorySettingsRequest.newBuilder()
                        .setId(INFO_KEY.toString())
                        .setRestrictSuperGroupTypes(true)
                        .addSuperGroupTypes("committee")
                        .addSuperGroupTypes("unknown")
                        .build()));
    assertEquals(List.of("superGroupTypes"), fields(error));
    assertEquals(List.of("get"), this.calls);
  }

  @Test
  void onlyKeysWithDirectoryScopesHaveDirectorySettings() {
    RpcException error =
        assertThrows(
            RpcException.class,
            () ->
                this.rpc.setApiKeyDirectorySettings(
                    SetApiKeyDirectorySettingsRequest.newBuilder()
                        .setId(ALLOW_KEY.toString())
                        .build()));
    assertEquals(RpcCode.FAILED_PRECONDITION, error.code());
    assertEquals(List.of("get"), this.calls);
  }

  @Test
  void directorySettingsAreSavedAndComeBackWithTheirNewVersion() {
    var saved =
        this.rpc
            .setApiKeyDirectorySettings(
                SetApiKeyDirectorySettingsRequest.newBuilder()
                    .setId(INFO_KEY.toString())
                    .setVersion(3)
                    .setRestrictSuperGroupTypes(true)
                    .addSuperGroupTypes("committee")
                    .addSuperGroupTypes("committee")
                    .build())
            .getSettings();
    assertEquals(List.of("get", "set directory settings [committee]"), this.calls);
    assertEquals(4, saved.getVersion());
    assertTrue(saved.getRestrictSuperGroupTypes());
    assertEquals(List.of("committee"), saved.getSuperGroupTypesList());
  }

  private static List<String> fields(RpcException error) {
    return error.details().stream()
        .filter(FieldViolations.class::isInstance)
        .map(FieldViolations.class::cast)
        .flatMap(violations -> violations.getViolationsList().stream())
        .map(violation -> violation.getField())
        .toList();
  }
}
