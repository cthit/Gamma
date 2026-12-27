package it.chalmers.gamma.app.apikey.domain;

import it.chalmers.gamma.app.common.PrettyName;
import it.chalmers.gamma.app.common.Text;
import java.util.Objects;
import java.util.Set;

public record ApiKey(
    ApiKeyId id,
    int version,
    PrettyName prettyName,
    Text description,
    Set<ApiKeyScope> scopes,
    boolean restrictSuperGroupTypes,
    ApiKeyToken apiKeyToken) {
  public ApiKey {
    Objects.requireNonNull(id);
    Objects.requireNonNull(prettyName);
    Objects.requireNonNull(description);
    Objects.requireNonNull(scopes);
    Objects.requireNonNull(apiKeyToken);
    scopes = Set.copyOf(scopes);
  }

  public ApiKey(
      ApiKeyId id,
      PrettyName prettyName,
      Text description,
      Set<ApiKeyScope> scopes,
      boolean restrictSuperGroupTypes,
      ApiKeyToken apiKeyToken) {
    this(id, 0, prettyName, description, scopes, restrictSuperGroupTypes, apiKeyToken);
  }

  public boolean hasScope(ApiKeyScope scope) {
    return ApiKeyScope.grants(scopes, scope);
  }

  public boolean isClientKey() {
    return scopes.contains(ApiKeyScope.CLIENTS_SELF);
  }
}
