package it.chalmers.gamma.app.authentication;

import org.jspecify.annotations.Nullable;

@FunctionalInterface
public interface CurrentActor {
  @Nullable Actor current();
}
