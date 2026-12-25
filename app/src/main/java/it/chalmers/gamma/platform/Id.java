package it.chalmers.gamma.platform;

import java.io.Serializable;

/** A value with a type of its own, so that a user can't be mistaken for a group. */
public interface Id<T> extends Serializable {
  T value();
}
