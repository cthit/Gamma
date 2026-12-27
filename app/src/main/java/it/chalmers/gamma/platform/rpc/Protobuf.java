package it.chalmers.gamma.platform.rpc;

import org.jspecify.annotations.Nullable;

public final class Protobuf {

  private Protobuf() {}

  public static String orEmpty(@Nullable String text) {
    return text == null ? "" : text;
  }
}
