package it.chalmers.gamma.access;

import it.chalmers.gamma.platform.Id;
import java.util.Objects;
import java.util.UUID;

/** An account. Everyone who has one is called a user in the database and in the public API. */
public record UserId(UUID value) implements Id<UUID> {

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
