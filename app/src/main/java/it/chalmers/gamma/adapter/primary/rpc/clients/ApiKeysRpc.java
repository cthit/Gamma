package it.chalmers.gamma.adapter.primary.rpc.clients;

import it.chalmers.gamma.adapter.primary.rpc.FieldErrors;
import it.chalmers.gamma.adapter.primary.rpc.RpcException;
import it.chalmers.gamma.app.apikey.ApiKeyFacade;
import it.chalmers.gamma.app.apikey.ApiKeySettingsFacade;
import it.chalmers.gamma.app.apikey.domain.ApiKeyScope;
import it.chalmers.gamma.app.apikey.domain.ApiKeyScopeBundle;
import it.chalmers.gamma.app.apikey.domain.settings.ApiKeySettingsRepository;
import it.chalmers.gamma.app.common.StaleDomainObjectException;
import it.chalmers.gamma.app.common.TextValue.TextValueValidator;
import it.chalmers.gamma.app.supergroup.SuperGroupFacade;
import it.chalmers.gamma.rpc.v1.ApiKeyAccountScaffoldSettings;
import it.chalmers.gamma.rpc.v1.ApiKeyAccountScaffoldType;
import it.chalmers.gamma.rpc.v1.ApiKeyCredentials;
import it.chalmers.gamma.rpc.v1.ApiKeyDirectorySettings;
import it.chalmers.gamma.rpc.v1.ApiKeyInfoSettings;
import it.chalmers.gamma.rpc.v1.ApiKeyProvisionSettings;
import it.chalmers.gamma.rpc.v1.ApiKeyProvisionType;
import it.chalmers.gamma.rpc.v1.ApiKeyScopeBundleOption;
import it.chalmers.gamma.rpc.v1.ApiKeyScopeOption;
import it.chalmers.gamma.rpc.v1.ApiKeysServiceRpc;
import it.chalmers.gamma.rpc.v1.CreateApiKeyRequest;
import it.chalmers.gamma.rpc.v1.CreateApiKeyResponse;
import it.chalmers.gamma.rpc.v1.DeleteApiKeyRequest;
import it.chalmers.gamma.rpc.v1.DeleteApiKeyResponse;
import it.chalmers.gamma.rpc.v1.GetApiKeyFormOptionsRequest;
import it.chalmers.gamma.rpc.v1.GetApiKeyFormOptionsResponse;
import it.chalmers.gamma.rpc.v1.GetApiKeyRequest;
import it.chalmers.gamma.rpc.v1.GetApiKeyResponse;
import it.chalmers.gamma.rpc.v1.ListApiKeyTypesRequest;
import it.chalmers.gamma.rpc.v1.ListApiKeyTypesResponse;
import it.chalmers.gamma.rpc.v1.ListApiKeysRequest;
import it.chalmers.gamma.rpc.v1.ListApiKeysResponse;
import it.chalmers.gamma.rpc.v1.ResetApiKeyTokenRequest;
import it.chalmers.gamma.rpc.v1.ResetApiKeyTokenResponse;
import it.chalmers.gamma.rpc.v1.SetApiKeyAccountScaffoldSettingsRequest;
import it.chalmers.gamma.rpc.v1.SetApiKeyAccountScaffoldSettingsResponse;
import it.chalmers.gamma.rpc.v1.SetApiKeyDirectorySettingsRequest;
import it.chalmers.gamma.rpc.v1.SetApiKeyDirectorySettingsResponse;
import it.chalmers.gamma.rpc.v1.SetApiKeyInfoSettingsRequest;
import it.chalmers.gamma.rpc.v1.SetApiKeyInfoSettingsResponse;
import it.chalmers.gamma.rpc.v1.SetApiKeyProvisionSettingsRequest;
import it.chalmers.gamma.rpc.v1.SetApiKeyProvisionSettingsResponse;
import it.chalmers.gamma.rpc.v1.SetApiKeyScopesRequest;
import it.chalmers.gamma.rpc.v1.SetApiKeyScopesResponse;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Component;

@Component
@SuppressWarnings("deprecation")
public class ApiKeysRpc implements ApiKeysServiceRpc {

  static final String API_KEY_NOT_FOUND = "This api key was not found.";
  static final String NO_SUCH_TYPE = "A chosen super group type does not exist.";
  static final String STALE_SCOPES =
      "Someone else changed this API key's scopes. Reload the page and try again.";

  private final ApiKeyFacade apiKeyFacade;
  private final ApiKeySettingsFacade apiKeySettingsFacade;
  private final SuperGroupFacade superGroupFacade;

  public ApiKeysRpc(
      ApiKeyFacade apiKeyFacade,
      ApiKeySettingsFacade apiKeySettingsFacade,
      SuperGroupFacade superGroupFacade) {
    this.apiKeyFacade = apiKeyFacade;
    this.apiKeySettingsFacade = apiKeySettingsFacade;
    this.superGroupFacade = superGroupFacade;
  }

  @Override
  public ListApiKeysResponse listApiKeys(ListApiKeysRequest request) {
    return ListApiKeysResponse.newBuilder()
        .addAllApiKeys(this.apiKeyFacade.getAll().stream().map(ClientsRpc::apiKeyDetails).toList())
        .build();
  }

  @Override
  public ListApiKeyTypesResponse listApiKeyTypes(ListApiKeyTypesRequest request) {
    return ListApiKeyTypesResponse.newBuilder()
        .addAllKeyTypes(Arrays.stream(ApiKeyScopeBundle.values()).map(Enum::name).toList())
        .build();
  }

  @Override
  public GetApiKeyFormOptionsResponse getApiKeyFormOptions(GetApiKeyFormOptionsRequest request) {
    return GetApiKeyFormOptionsResponse.newBuilder()
        .addAllScopes(
            Arrays.stream(ApiKeyScope.values())
                .filter(scope -> !scope.clientOnly())
                .map(ApiKeysRpc::scopeOption)
                .toList())
        .addAllBundles(
            Arrays.stream(ApiKeyScopeBundle.values()).map(ApiKeysRpc::bundleOption).toList())
        .build();
  }

  @Override
  public GetApiKeyResponse getApiKey(GetApiKeyRequest request) {
    ApiKeyFacade.ApiKeyDTO apiKey = requireApiKey(request.getId());
    Set<ApiKeyScope> scopes = apiKey.scopeSet();
    GetApiKeyResponse.Builder response =
        GetApiKeyResponse.newBuilder()
            .setApiKey(ClientsRpc.apiKeyDetails(apiKey))
            .addAllScopeOptions(
                Arrays.stream(ApiKeyScope.values()).map(ApiKeysRpc::scopeOption).toList());

    boolean needsTypes = false;
    if (apiKey.canEditScopes() && ApiKeyScope.usesDirectoryFilter(scopes)) {
      ApiKeySettingsFacade.ApiKeyDirectorySettingsDTO settings =
          this.apiKeySettingsFacade.getDirectorySettings(apiKey.id());
      response
          .setDirectorySettings(
              ApiKeyDirectorySettings.newBuilder()
                  .setVersion(settings.version())
                  .setRestrictSuperGroupTypes(settings.restrictSuperGroupTypes())
                  .addAllSuperGroupTypes(settings.superGroupTypes()))
          .setInfoSettings(
              ApiKeyInfoSettings.newBuilder()
                  .setVersion(settings.version())
                  .addAllSuperGroupTypes(settings.superGroupTypes()));
      needsTypes = true;
    }
    if (apiKey.canEditScopes() && ApiKeyScope.usesProvisionSettings(scopes)) {
      ApiKeySettingsFacade.ApiKeyProvisionSettingsDTO settings =
          this.apiKeySettingsFacade.getProvisionSettings(apiKey.id());
      response
          .setProvisionSettings(
              ApiKeyProvisionSettings.newBuilder()
                  .setVersion(settings.version())
                  .addAllSuperGroupTypes(
                      settings.superGroupTypes().stream()
                          .map(type ->
                              ApiKeyProvisionType.newBuilder()
                                  .setType(type.type())
                                  .setRequiresManaged(type.requiresManaged())
                                  .build())
                          .toList()))
          .setAccountScaffoldSettings(
              ApiKeyAccountScaffoldSettings.newBuilder()
                  .setVersion(settings.version())
                  .addAllSuperGroupTypes(
                      settings.superGroupTypes().stream()
                          .map(type ->
                              ApiKeyAccountScaffoldType.newBuilder()
                                  .setType(type.type())
                                  .setRequiresManaged(type.requiresManaged())
                                  .build())
                          .toList()));
      needsTypes = true;
    }
    if (needsTypes) {
      response.addAllSuperGroupTypes(superGroupTypes());
    }

    return response.build();
  }

  @Override
  public CreateApiKeyResponse createApiKey(CreateApiKeyRequest request) {
    FieldErrors errors =
        new FieldErrors()
            .check("prettyName", CredentialNames.VALIDATOR, request.getPrettyName())
            .check("svDescription", new TextValueValidator(), request.getSvDescription())
            .check("enDescription", new TextValueValidator(), request.getEnDescription());
    Set<ApiKeyScope> scopes;
    boolean restrictTypes = request.getRestrictSuperGroupTypes();
    if (request.getScopesList().isEmpty() && !request.getKeyType().isEmpty()) {
      Optional<ApiKeyScopeBundle> bundle =
          Arrays.stream(ApiKeyScopeBundle.values())
              .filter(candidate -> candidate.name().equals(request.getKeyType()))
              .findFirst();
      if (bundle.isEmpty()) {
        errors.add("keyType", "Choose a key type");
        scopes = Set.of();
      } else {
        scopes = bundle.get().scopes();
        restrictTypes = bundle.get().defaultRestrictSuperGroupTypes();
      }
    } else {
      scopes = parseScopes(request.getScopesList(), errors, false);
    }
    errors.throwIfAny();

    ApiKeyFacade.CreatedApiKey created =
        this.apiKeyFacade.create(
            new ApiKeyFacade.NewApiKey(
                request.getPrettyName(),
                request.getSvDescription(),
                request.getEnDescription(),
                scopes,
                restrictTypes));

    return CreateApiKeyResponse.newBuilder()
        .setCredentials(credentials(created.apiKey().id(), created.token()))
        .build();
  }

  @Override
  public ResetApiKeyTokenResponse resetApiKeyToken(ResetApiKeyTokenRequest request) {
    UUID id = requireApiKey(request.getId()).id();
    return ResetApiKeyTokenResponse.newBuilder()
        .setCredentials(credentials(id, this.apiKeyFacade.resetApiKey(id)))
        .build();
  }

  @Override
  public DeleteApiKeyResponse deleteApiKey(DeleteApiKeyRequest request) {
    UUID id =
        Ids.parse(request.getId()).orElseThrow(() -> RpcException.notFound(API_KEY_NOT_FOUND));
    try {
      this.apiKeyFacade.delete(id);
    } catch (ApiKeyFacade.ApiKeyNotFoundException e) {
      throw RpcException.notFound(API_KEY_NOT_FOUND);
    }
    return DeleteApiKeyResponse.getDefaultInstance();
  }

  @Override
  public SetApiKeyScopesResponse setApiKeyScopes(SetApiKeyScopesRequest request) {
    ApiKeyFacade.ApiKeyDTO apiKey = requireApiKey(request.getId());
    if (!apiKey.canEditScopes()) {
      throw RpcException.failedPrecondition("Scopes of this api key cannot be edited.");
    }
    boolean isClientKey = apiKey.scopeSet().contains(ApiKeyScope.CLIENTS_SELF);
    FieldErrors errors = new FieldErrors();
    Set<ApiKeyScope> scopes = parseScopes(request.getScopesList(), errors, isClientKey);
    if (isClientKey && !scopes.contains(ApiKeyScope.CLIENTS_SELF)) {
      errors.add("scopes", "Client API keys must retain clients:self");
    }
    errors.throwIfAny();

    int version;
    try {
      version = this.apiKeyFacade.setScopes(apiKey.id(), request.getVersion(), scopes);
    } catch (StaleDomainObjectException e) {
      throw RpcException.aborted(STALE_SCOPES);
    } catch (IllegalStateException e) {
      throw RpcException.failedPrecondition(e.getMessage());
    } catch (IllegalArgumentException e) {
      throw RpcException.invalidField("scopes", e.getMessage());
    }

    List<String> saved =
        scopes.stream()
            .sorted(Comparator.comparingInt(Enum::ordinal))
            .map(ApiKeyScope::value)
            .toList();
    return SetApiKeyScopesResponse.newBuilder().setVersion(version).addAllScopes(saved).build();
  }

  @Override
  public SetApiKeyInfoSettingsResponse setApiKeyInfoSettings(SetApiKeyInfoSettingsRequest request) {
    ApiKeyDirectorySettings saved =
        setApiKeyDirectorySettings(
                SetApiKeyDirectorySettingsRequest.newBuilder()
                    .setId(request.getId())
                    .setVersion(request.getVersion())
                    .setRestrictSuperGroupTypes(true)
                    .addAllSuperGroupTypes(request.getSuperGroupTypesList())
                    .build())
            .getSettings();
    return SetApiKeyInfoSettingsResponse.newBuilder()
        .setSettings(
            ApiKeyInfoSettings.newBuilder()
                .setVersion(saved.getVersion())
                .addAllSuperGroupTypes(saved.getSuperGroupTypesList()))
        .build();
  }

  @Override
  public SetApiKeyAccountScaffoldSettingsResponse setApiKeyAccountScaffoldSettings(
      SetApiKeyAccountScaffoldSettingsRequest request) {
    ApiKeyProvisionSettings saved =
        setApiKeyProvisionSettings(
                SetApiKeyProvisionSettingsRequest.newBuilder()
                    .setId(request.getId())
                    .setVersion(request.getVersion())
                    .addAllSuperGroupTypes(
                        request.getSuperGroupTypesList().stream()
                            .map(type ->
                                ApiKeyProvisionType.newBuilder()
                                    .setType(type.getType())
                                    .setRequiresManaged(type.getRequiresManaged())
                                    .build())
                            .toList())
                    .build())
            .getSettings();
    return SetApiKeyAccountScaffoldSettingsResponse.newBuilder()
        .setSettings(
            ApiKeyAccountScaffoldSettings.newBuilder()
                .setVersion(saved.getVersion())
                .addAllSuperGroupTypes(
                    saved.getSuperGroupTypesList().stream()
                        .map(type ->
                            ApiKeyAccountScaffoldType.newBuilder()
                                .setType(type.getType())
                                .setRequiresManaged(type.getRequiresManaged())
                                .build())
                        .toList()))
        .build();
  }

  @Override
  public SetApiKeyDirectorySettingsResponse setApiKeyDirectorySettings(
      SetApiKeyDirectorySettingsRequest request) {
    ApiKeyFacade.ApiKeyDTO apiKey = requireApiKey(request.getId());
    if (!ApiKeyScope.usesDirectoryFilter(apiKey.scopeSet())) {
      throw RpcException.failedPrecondition("This api key has no directory settings.");
    }
    List<String> types = request.getSuperGroupTypesList().stream().distinct().toList();

    int version;
    try {
      version =
          this.apiKeySettingsFacade.setDirectorySettings(
              apiKey.id(),
              new ApiKeySettingsFacade.ApiKeyDirectorySettingsDTO(
                  request.getVersion(), request.getRestrictSuperGroupTypes(), types));
    } catch (ApiKeySettingsRepository.SuperGroupTypeNotFoundRuntimeException e) {
      throw RpcException.invalidField("superGroupTypes", NO_SUCH_TYPE);
    }

    return SetApiKeyDirectorySettingsResponse.newBuilder()
        .setSettings(
            ApiKeyDirectorySettings.newBuilder()
                .setVersion(version)
                .setRestrictSuperGroupTypes(request.getRestrictSuperGroupTypes())
                .addAllSuperGroupTypes(types))
        .build();
  }

  @Override
  public SetApiKeyProvisionSettingsResponse setApiKeyProvisionSettings(
      SetApiKeyProvisionSettingsRequest request) {
    ApiKeyFacade.ApiKeyDTO apiKey = requireApiKey(request.getId());
    if (!ApiKeyScope.usesProvisionSettings(apiKey.scopeSet())) {
      throw RpcException.failedPrecondition("This api key has no provisioning settings.");
    }
    Map<String, Boolean> types = new LinkedHashMap<>();
    for (ApiKeyProvisionType type : request.getSuperGroupTypesList()) {
      types.putIfAbsent(type.getType(), type.getRequiresManaged());
    }

    int version;
    try {
      version =
          this.apiKeySettingsFacade.setProvisionSettings(
              apiKey.id(),
              new ApiKeySettingsFacade.ApiKeyProvisionSettingsDTO(
                  request.getVersion(),
                  types.entrySet().stream()
                      .map(type ->
                          new ApiKeySettingsFacade.ProvisionTypeDTO(type.getKey(), type.getValue()))
                      .toList()));
    } catch (ApiKeySettingsRepository.SuperGroupTypeNotFoundRuntimeException e) {
      throw RpcException.invalidField("superGroupTypes", NO_SUCH_TYPE);
    }

    ApiKeyProvisionSettings.Builder saved =
        ApiKeyProvisionSettings.newBuilder().setVersion(version);
    types.forEach((type, requiresManaged) ->
        saved.addSuperGroupTypes(
            ApiKeyProvisionType.newBuilder().setType(type).setRequiresManaged(requiresManaged)));
    return SetApiKeyProvisionSettingsResponse.newBuilder().setSettings(saved).build();
  }

  private static Set<ApiKeyScope> parseScopes(
      List<String> rawScopes, FieldErrors errors, boolean allowClientSelf) {
    Set<ApiKeyScope> scopes = new LinkedHashSet<>();
    for (String raw : rawScopes) {
      Optional<ApiKeyScope> parsed = ApiKeyScope.findByValue(raw);
      if (parsed.isEmpty()) {
        errors.add("scopes", "Unknown scope: " + raw);
      } else if (parsed.get().clientOnly() && !allowClientSelf) {
        errors.add("scopes", "The clients:self scope can only be used on client API keys");
      } else {
        scopes.add(parsed.get());
      }
    }
    if (scopes.isEmpty()) {
      errors.add("scopes", "Choose at least one scope");
    }
    return scopes;
  }

  private ApiKeyFacade.ApiKeyDTO requireApiKey(String id) {
    UUID uuid = Ids.parse(id).orElseThrow(() -> RpcException.notFound(API_KEY_NOT_FOUND));
    return this.apiKeyFacade
        .getById(uuid)
        .orElseThrow(() -> RpcException.notFound(API_KEY_NOT_FOUND));
  }

  private List<String> superGroupTypes() {
    return this.superGroupFacade.getAllTypes().stream()
        .sorted(Comparator.comparing(type -> type.toLowerCase(Locale.ROOT)))
        .toList();
  }

  private static ApiKeyScopeOption scopeOption(ApiKeyScope scope) {
    return ApiKeyScopeOption.newBuilder()
        .setName(scope.value())
        .setLabel(scope.label())
        .setDescription(scope.description())
        .setSensitive(scope.sensitive())
        .setClientOnly(scope.clientOnly())
        .addAllImplies(scope.impliedScopes().stream().map(ApiKeyScope::value).toList())
        .build();
  }

  private static ApiKeyScopeBundleOption bundleOption(ApiKeyScopeBundle bundle) {
    return ApiKeyScopeBundleOption.newBuilder()
        .setId(bundle.id())
        .setLabel(bundle.label())
        .setDescription(bundle.description())
        .addAllScopes(
            bundle.scopes().stream()
                .sorted(Comparator.comparingInt(Enum::ordinal))
                .map(ApiKeyScope::value)
                .toList())
        .setDefaultRestrictSuperGroupTypes(bundle.defaultRestrictSuperGroupTypes())
        .setSensitive(bundle.sensitive())
        .build();
  }

  private static ApiKeyCredentials credentials(UUID id, String token) {
    return ApiKeyCredentials.newBuilder().setApiKeyId(id.toString()).setToken(token).build();
  }
}
