package it.chalmers.gamma.platform.rpc;

import org.jspecify.annotations.Nullable;

public final class Protobuf {

  private Protobuf() {}

  /** A message can't hold null, so a text that is missing is sent as an empty one. */
  public static String orEmpty(@Nullable String text) {
    return text == null ? "" : text;
  }
}
