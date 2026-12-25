package it.chalmers.gamma.clients;

import it.chalmers.gamma.access.ApiKeyId;
import it.chalmers.gamma.access.ApiKeyType;
import it.chalmers.gamma.platform.PrettyName;
import it.chalmers.gamma.platform.Text;
import java.util.Objects;

public record ApiKey(
    ApiKeyId id,
    PrettyName prettyName,
    Text description,
    ApiKeyType keyType,
    ApiKeyToken apiKeyToken) {
  public ApiKey {
    Objects.requireNonNull(id);
    Objects.requireNonNull(prettyName);
    Objects.requireNonNull(description);
    Objects.requireNonNull(keyType);
    Objects.requireNonNull(apiKeyToken);
  }
}
