package it.chalmers.gamma.access;

import it.chalmers.gamma.platform.Id;
import java.util.Objects;
import java.util.UUID;

/** An API key. The service sends it together with the token of the key. */
public record ApiKeyId(UUID value) implements Id<UUID> {

  public ApiKeyId {
    Objects.requireNonNull(value);
  }

  public ApiKeyId(String value) {
    this(UUID.fromString(value));
  }

  public static ApiKeyId generate() {
    return new ApiKeyId(UUID.randomUUID());
  }
}
