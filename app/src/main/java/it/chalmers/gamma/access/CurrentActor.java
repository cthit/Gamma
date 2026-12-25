package it.chalmers.gamma.access;

import org.jspecify.annotations.Nullable;

@FunctionalInterface
public interface CurrentActor {
  @Nullable Actor current();
}
