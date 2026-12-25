package it.chalmers.gamma.clients;

import java.util.UUID;

public record ClientRestrictionId(UUID value) {

  public static ClientRestrictionId generate() {
    return new ClientRestrictionId(UUID.randomUUID());
  }
}
