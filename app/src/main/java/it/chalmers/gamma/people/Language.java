package it.chalmers.gamma.people;

import java.util.Arrays;
import org.jspecify.annotations.Nullable;

/** The language Gamma speaks to someone. */
public enum Language {
  SV,
  EN;

  static boolean isLanguage(String name) {
    return orNull(name) != null;
  }

  public static @Nullable Language orNull(String name) {
    return Arrays.stream(values())
        .filter(language -> language.name().equals(name))
        .findFirst()
        .orElse(null);
  }
}
