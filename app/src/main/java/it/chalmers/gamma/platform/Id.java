package it.chalmers.gamma.platform;

import java.io.Serializable;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;

/** A value with a type of its own, so that a user can't be mistaken for a group. */
public interface Id<T> extends Serializable {
  T value();

  /** The id in a request. What is not an id can't be the id of anything. */
  static UUID parse(String text, Supplier<Refusal> notFound) {
    return read(text).orElseThrow(notFound);
  }

  /**
   * Empty if it is not an id. Java also reads shorter ones, such as 1-1-1-1-1. Here they are not.
   */
  static Optional<UUID> read(String text) {
    try {
      var id = UUID.fromString(text);
      return id.toString().equalsIgnoreCase(text) ? Optional.of(id) : Optional.empty();
    } catch (IllegalArgumentException notAnId) {
      return Optional.empty();
    }
  }
}
