package it.chalmers.gamma.deletion;

import it.chalmers.gamma.platform.Id;
import java.util.Objects;
import java.util.UUID;

public record DataDeletionRequestId(UUID value) implements Id<UUID> {

  public DataDeletionRequestId {
    Objects.requireNonNull(value);
  }

  public static DataDeletionRequestId generate() {
    return new DataDeletionRequestId(UUID.randomUUID());
  }
}
