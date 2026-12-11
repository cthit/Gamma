package it.chalmers.gamma.adapter.primary.rpc.clients;

import it.chalmers.gamma.adapter.primary.rpc.FieldErrors;
import it.chalmers.gamma.adapter.primary.rpc.RpcException;
import it.chalmers.gamma.app.apikey.ApiKeyFacade;
import it.chalmers.gamma.app.apikey.ApiKeySettingsFacade;
import it.chalmers.gamma.app.common.PrettyName.PrettyNameValidator;
import it.chalmers.gamma.app.common.TextValue.TextValueValidator;
import it.chalmers.gamma.app.supergroup.SuperGroupFacade;
import it.chalmers.gamma.rpc.v1.ApiKeyAccountScaffoldSettings;
import it.chalmers.gamma.rpc.v1.ApiKeyAccountScaffoldType;
import it.chalmers.gamma.rpc.v1.ApiKeyCredentials;
import it.chalmers.gamma.rpc.v1.ApiKeyInfoSettings;
import it.chalmers.gamma.rpc.v1.ApiKeysServiceRpc;
import it.chalmers.gamma.rpc.v1.CreateApiKeyRequest;
import it.chalmers.gamma.rpc.v1.CreateApiKeyResponse;
import it.chalmers.gamma.rpc.v1.DeleteApiKeyRequest;
import it.chalmers.gamma.rpc.v1.DeleteApiKeyResponse;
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
import it.chalmers.gamma.rpc.v1.SetApiKeyInfoSettingsRequest;
import it.chalmers.gamma.rpc.v1.SetApiKeyInfoSettingsResponse;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * Api keys and their settings. The facades decide who may do what: admins manage api keys, and the
 * owner of a client may see and reset the api key of their client.
 */
@Component
public class ApiKeysRpc implements ApiKeysServiceRpc {

  static final String API_KEY_NOT_FOUND = "This api key was not found.";

  private static final String INFO = "INFO";
  private static final String ACCOUNT_SCAFFOLD = "ACCOUNT_SCAFFOLD";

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
        .addAllKeyTypes(Arrays.asList(this.apiKeyFacade.getApiKeyTypes()))
        .build();
  }

  @Override
  public GetApiKeyResponse getApiKey(GetApiKeyRequest request) {
    ApiKeyFacade.ApiKeyDTO apiKey = requireApiKey(request.getId());
    GetApiKeyResponse.Builder response =
        GetApiKeyResponse.newBuilder().setApiKey(ClientsRpc.apiKeyDetails(apiKey));

    if (apiKey.keyType().equals(INFO)) {
      ApiKeySettingsFacade.ApiKeySettingsInfoDTO settings =
          this.apiKeySettingsFacade.getInfoSettings(apiKey.id());
      response
          .setInfoSettings(
              ApiKeyInfoSettings.newBuilder()
                  .setVersion(settings.version())
                  .addAllSuperGroupTypes(settings.superGroupTypes()))
          .addAllSuperGroupTypes(superGroupTypes());
    } else if (apiKey.keyType().equals(ACCOUNT_SCAFFOLD)) {
      ApiKeySettingsFacade.ApiKeySettingsAccountScaffoldDTO settings =
          this.apiKeySettingsFacade.getAccountScaffoldSettings(apiKey.id());
      response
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
                          .toList()))
          .addAllSuperGroupTypes(superGroupTypes());
    }

    return response.build();
  }

  @Override
  public CreateApiKeyResponse createApiKey(CreateApiKeyRequest request) {
    FieldErrors errors =
        new FieldErrors()
            .check("prettyName", new PrettyNameValidator(), request.getPrettyName())
            .check("svDescription", new TextValueValidator(), request.getSvDescription())
            .check("enDescription", new TextValueValidator(), request.getEnDescription());
    if (!Arrays.asList(this.apiKeyFacade.getApiKeyTypes()).contains(request.getKeyType())) {
      errors.add("keyType", "Choose a key type");
    }
    errors.throwIfAny();

    ApiKeyFacade.CreatedApiKey created =
        this.apiKeyFacade.create(
            new ApiKeyFacade.NewApiKey(
                request.getPrettyName(),
                request.getSvDescription(),
                request.getEnDescription(),
                request.getKeyType()));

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
  public SetApiKeyInfoSettingsResponse setApiKeyInfoSettings(SetApiKeyInfoSettingsRequest request) {
    UUID id = requireApiKeyOfType(request.getId(), INFO);
    List<String> types = request.getSuperGroupTypesList().stream().distinct().toList();
    requireKnownTypes(types);

    int version =
        this.apiKeySettingsFacade.setInfoSettings(
            id, new ApiKeySettingsFacade.ApiKeySettingsInfoDTO(request.getVersion(), types));

    return SetApiKeyInfoSettingsResponse.newBuilder()
        .setSettings(
            ApiKeyInfoSettings.newBuilder().setVersion(version).addAllSuperGroupTypes(types))
        .build();
  }

  @Override
  public SetApiKeyAccountScaffoldSettingsResponse setApiKeyAccountScaffoldSettings(
      SetApiKeyAccountScaffoldSettingsRequest request) {
    UUID id = requireApiKeyOfType(request.getId(), ACCOUNT_SCAFFOLD);
    // A type chosen twice counts once, as it was first chosen.
    Map<String, Boolean> types = new LinkedHashMap<>();
    for (ApiKeyAccountScaffoldType type : request.getSuperGroupTypesList()) {
      types.putIfAbsent(type.getType(), type.getRequiresManaged());
    }
    requireKnownTypes(types.keySet());

    int version =
        this.apiKeySettingsFacade.setAccountScaffoldSettings(
            id,
            new ApiKeySettingsFacade.ApiKeySettingsAccountScaffoldDTO(
                request.getVersion(),
                types.entrySet().stream()
                    .map(type ->
                        new ApiKeySettingsFacade.AccountScaffoldTypeDTO(
                            type.getKey(), type.getValue()))
                    .toList()));

    ApiKeyAccountScaffoldSettings.Builder saved =
        ApiKeyAccountScaffoldSettings.newBuilder().setVersion(version);
    types.forEach((type, requiresManaged) ->
        saved.addSuperGroupTypes(
            ApiKeyAccountScaffoldType.newBuilder()
                .setType(type)
                .setRequiresManaged(requiresManaged)));
    return SetApiKeyAccountScaffoldSettingsResponse.newBuilder().setSettings(saved).build();
  }

  /**
   * The api key, once the facade has checked that the signed in user may see it. Whether a key
   * exists is only revealed to those who may see it.
   */
  private ApiKeyFacade.ApiKeyDTO requireApiKey(String id) {
    UUID uuid = Ids.parse(id).orElseThrow(() -> RpcException.notFound(API_KEY_NOT_FOUND));
    return this.apiKeyFacade
        .getById(uuid)
        .orElseThrow(() -> RpcException.notFound(API_KEY_NOT_FOUND));
  }

  private UUID requireApiKeyOfType(String id, String type) {
    ApiKeyFacade.ApiKeyDTO apiKey = requireApiKey(id);
    if (!apiKey.keyType().equals(type)) {
      throw RpcException.failedPrecondition("This api key has no such settings.");
    }
    return apiKey.id();
  }

  private void requireKnownTypes(Iterable<String> types) {
    List<String> known = this.superGroupFacade.getAllTypes();
    for (String type : types) {
      if (!known.contains(type)) {
        throw RpcException.invalidField(
            "superGroupTypes", "The super group type '" + type + "' does not exist");
      }
    }
  }

  private List<String> superGroupTypes() {
    return this.superGroupFacade.getAllTypes().stream()
        .sorted(Comparator.comparing(type -> type.toLowerCase(Locale.ROOT)))
        .toList();
  }

  private static ApiKeyCredentials credentials(UUID id, String token) {
    return ApiKeyCredentials.newBuilder().setApiKeyId(id.toString()).setToken(token).build();
  }
}
