package it.chalmers.gamma.access;

import it.chalmers.gamma.platform.Id;
import java.util.Objects;
import java.util.UUID;

/** A client. It is not the client id of OAuth, which the client itself uses. */
public record ClientUid(UUID value) implements Id<UUID> {

  public ClientUid {
    Objects.requireNonNull(value);
  }

  public static ClientUid generate() {
    return new ClientUid(UUID.randomUUID());
  }

  public static ClientUid valueOf(String uid) {
    return new ClientUid(UUID.fromString(uid));
  }
}
