package it.chalmers.gamma.platform;

import java.io.Serializable;
import java.util.UUID;
import java.util.function.Supplier;

/** A value with a type of its own, so that a user can't be mistaken for a group. */
public interface Id<T> extends Serializable {
  T value();

  /** The id in a request. What is not an id can't be the id of anything. */
  static UUID parse(String text, Supplier<Refusal> notFound) {
    try {
      return UUID.fromString(text);
    } catch (IllegalArgumentException notAnId) {
      throw notFound.get();
    }
  }
}
