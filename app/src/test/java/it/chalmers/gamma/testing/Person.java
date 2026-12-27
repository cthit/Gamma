package it.chalmers.gamma.testing;

import java.util.UUID;

public record Person(UUID uuid, String cid, String email) {

  public String id() {
    return this.uuid.toString();
  }
}
