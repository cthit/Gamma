package it.chalmers.gamma.platform;

import java.io.Serializable;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

public interface Id<T> extends Serializable {
  T value();

  static UUID parse(String text, Supplier<Refusal> notFound) {
    return read(text).orElseThrow(notFound);
  }

  static Optional<UUID> read(String text) {
    try {
      var id = UUID.fromString(text);
      return id.toString().equalsIgnoreCase(text) ? Optional.of(id) : Optional.empty();
    } catch (IllegalArgumentException notAnId) {
      return Optional.empty();
    }
  }
}
