package it.chalmers.gamma.adapter.primary.rpc.clients;

import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

final class Ids {

  private Ids() {}

  static Optional<UUID> parse(String value) {
    try {
      UUID id = UUID.fromString(value);
      return id.toString().equals(value.toLowerCase(Locale.ROOT))
          ? Optional.of(id)
          : Optional.empty();
    } catch (IllegalArgumentException e) {
      return Optional.empty();
    }
  }
}
