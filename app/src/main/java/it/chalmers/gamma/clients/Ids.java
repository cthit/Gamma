package it.chalmers.gamma.clients;

import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

/**
 * Reads the id of a client or an API key as it is written on its page.
 *
 * <p>Java also reads shorter ids, such as 1-1-1-1-1. Here they are not ids.
 */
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
