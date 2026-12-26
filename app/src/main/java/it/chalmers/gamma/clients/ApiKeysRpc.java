package it.chalmers.gamma.clients;

import it.chalmers.gamma.access.ApiKeyId;
import it.chalmers.gamma.access.ApiKeyType;
import it.chalmers.gamma.clients.ApiKeySettings.ReadableType;
import it.chalmers.gamma.clients.ApiKeySettings.Settings;
import it.chalmers.gamma.groups.SuperGroupFacade;
import it.chalmers.gamma.platform.FieldErrors;
import it.chalmers.gamma.platform.Refusal;
import it.chalmers.gamma.platform.Rule;
import it.chalmers.gamma.platform.Text;
import it.chalmers.gamma.platform.rpc.Allow;
import it.chalmers.gamma.platform.rpc.Who;
import it.chalmers.gamma.rpc.v1.ApiKeyAccountScaffoldSettings;
import it.chalmers.gamma.rpc.v1.ApiKeyAccountScaffoldType;
import it.chalmers.gamma.rpc.v1.ApiKeyCredentials;
import it.chalmers.gamma.rpc.v1.ApiKeyDetails;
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
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import org.springframework.stereotype.Component;

@Component
public class ApiKeysRpc implements ApiKeysServiceRpc {

  private final ApiKeys keys;
  private final ApiKeySettings settings;
  private final SuperGroupFacade superGroups;

  ApiKeysRpc(ApiKeys keys, ApiKeySettings settings, SuperGroupFacade superGroups) {
    this.keys = keys;
    this.settings = settings;
    this.superGroups = superGroups;
  }

  @Override
  @Allow(Who.ADMIN)
  public ListApiKeysResponse listApiKeys(ListApiKeysRequest request) {
    return ListApiKeysResponse.newBuilder()
        .addAllApiKeys(this.keys.list().stream().map(ApiKeysRpc::details).toList())
        .build();
  }

  static ApiKeyDetails details(ApiKey key) {
    return ApiKeyDetails.newBuilder()
        .setId(key.id().value().toString())
        .setPrettyName(key.prettyName())
        .setKeyType(key.type().name())
        .setSvDescription(key.description().sv())
        .setEnDescription(key.description().en())
        .build();
  }

  @Override
  @Allow(Who.ADMIN)
  public ListApiKeyTypesResponse listApiKeyTypes(ListApiKeyTypesRequest request) {
    return ListApiKeyTypesResponse.newBuilder()
        .addAllKeyTypes(ApiKeys.TYPES.stream().map(ApiKeyType::name).toList())
        .build();
  }

  @Override
  @Allow(Who.MEMBER)
  public GetApiKeyResponse getApiKey(GetApiKeyRequest request) {
    var key = this.keys.get(ApiKey.id(request.getId()));
    var response = GetApiKeyResponse.newBuilder().setApiKey(details(key));
    if (ApiKeySettings.has(key.type())) {
      var settings = this.settings.get(key.id());
      if (key.type() == ApiKeyType.INFO) {
        response.setInfoSettings(infoSettings(settings));
      } else {
        response.setAccountScaffoldSettings(scaffoldSettings(settings));
      }
      response.addAllSuperGroupTypes(
          this.superGroups.getAllTypes().stream()
              .sorted(Comparator.comparing(type -> type.toLowerCase(Locale.ROOT)))
              .toList());
    }
    return response.build();
  }

  @Override
  @Allow(Who.ADMIN)
  public CreateApiKeyResponse createApiKey(CreateApiKeyRequest request) {
    var type =
        ApiKeys.TYPES.stream()
            .filter(known -> known.name().equals(request.getKeyType()))
            .findFirst();
    var errors =
        new FieldErrors()
            .check("prettyName", CredentialNames.RULE, request.getPrettyName())
            .check("svDescription", Rule.TEXT, request.getSvDescription())
            .check("enDescription", Rule.TEXT, request.getEnDescription());
    if (type.isEmpty()) errors.add("keyType", "Choose a key type");
    errors.throwIfAny();

    var key =
        this.keys.create(
            request.getPrettyName(),
            new Text(request.getSvDescription(), request.getEnDescription()),
            type.get());
    return CreateApiKeyResponse.newBuilder().setCredentials(credentials(key)).build();
  }

  static ApiKeyCredentials credentials(ApiKeys.Credentials key) {
    return ApiKeyCredentials.newBuilder()
        .setApiKeyId(key.id().value().toString())
        .setToken(key.token())
        .build();
  }

  @Override
  @Allow(Who.MEMBER)
  public ResetApiKeyTokenResponse resetApiKeyToken(ResetApiKeyTokenRequest request) {
    var key = this.keys.reset(ApiKey.id(request.getId()));
    return ResetApiKeyTokenResponse.newBuilder().setCredentials(credentials(key)).build();
  }

  @Override
  @Allow(Who.ADMIN)
  public DeleteApiKeyResponse deleteApiKey(DeleteApiKeyRequest request) {
    this.keys.delete(ApiKey.id(request.getId()));
    return DeleteApiKeyResponse.getDefaultInstance();
  }

  @Override
  @Allow(Who.ADMIN)
  public SetApiKeyInfoSettingsResponse setApiKeyInfoSettings(SetApiKeyInfoSettingsRequest request) {
    var types =
        request.getSuperGroupTypesList().stream()
            .distinct()
            .map(name -> new ReadableType(name, false))
            .toList();
    var edited = new Settings(request.getVersion(), types);
    var saved = this.settings.replace(idOf(ApiKeyType.INFO, request.getId()), edited);
    return SetApiKeyInfoSettingsResponse.newBuilder().setSettings(infoSettings(saved)).build();
  }

  @Override
  @Allow(Who.ADMIN)
  public SetApiKeyAccountScaffoldSettingsResponse setApiKeyAccountScaffoldSettings(
      SetApiKeyAccountScaffoldSettingsRequest request) {
    // Of a type that is there twice the first counts.
    var types = new LinkedHashMap<String, ReadableType>();
    for (var type : request.getSuperGroupTypesList()) {
      types.putIfAbsent(
          type.getType(), new ReadableType(type.getType(), type.getRequiresManaged()));
    }
    var edited = new Settings(request.getVersion(), List.copyOf(types.values()));
    var saved = this.settings.replace(idOf(ApiKeyType.ACCOUNT_SCAFFOLD, request.getId()), edited);
    return SetApiKeyAccountScaffoldSettingsResponse.newBuilder()
        .setSettings(scaffoldSettings(saved))
        .build();
  }

  private ApiKeyId idOf(ApiKeyType type, String id) {
    var key = this.keys.get(ApiKey.id(id));
    if (key.type() != type) throw Refusal.notPossible("This api key has no such settings.");
    return key.id();
  }

  private static ApiKeyInfoSettings infoSettings(Settings settings) {
    return ApiKeyInfoSettings.newBuilder()
        .setVersion(settings.version())
        .addAllSuperGroupTypes(settings.superGroupTypes().stream().map(ReadableType::name).toList())
        .build();
  }

  private static ApiKeyAccountScaffoldSettings scaffoldSettings(Settings settings) {
    return ApiKeyAccountScaffoldSettings.newBuilder()
        .setVersion(settings.version())
        .addAllSuperGroupTypes(
            settings.superGroupTypes().stream()
                .map(type ->
                    ApiKeyAccountScaffoldType.newBuilder()
                        .setType(type.name())
                        .setRequiresManaged(type.requiresManaged())
                        .build())
                .toList())
        .build();
  }
}
