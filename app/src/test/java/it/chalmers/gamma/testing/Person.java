package it.chalmers.gamma.testing;

import java.util.UUID;

/** An account that a test put in the database. The password is {@link Given#PASSWORD}. */
public record Person(UUID uuid, String cid, String email) {

  public String id() {
    return this.uuid.toString();
  }
}
