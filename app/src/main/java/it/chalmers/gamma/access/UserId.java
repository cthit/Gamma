package it.chalmers.gamma.access;

import it.chalmers.gamma.people.UserIdentifier;
import it.chalmers.gamma.platform.Id;
import java.util.Objects;
import java.util.UUID;

public record UserId(UUID value) implements Id<UUID>, UserIdentifier {

  public UserId {
    Objects.requireNonNull(value);
  }

  public static UserId generate() {
    return new UserId(UUID.randomUUID());
  }

  public static UserId valueOf(String value) {
    return new UserId(UUID.fromString(value));
  }
}
