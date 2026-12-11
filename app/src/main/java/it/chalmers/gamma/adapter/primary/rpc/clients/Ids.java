package it.chalmers.gamma.adapter.primary.rpc.clients;

import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

/** Reads the ids of requests, which are UUIDs in their usual form. */
final class Ids {

  private Ids() {}

  /** The id, or nothing when it is not a UUID. Lenient forms such as {@code 1-2-3-4-5} are not. */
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
