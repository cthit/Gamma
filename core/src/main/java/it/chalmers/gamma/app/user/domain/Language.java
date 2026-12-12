package it.chalmers.gamma.app.user.domain;

public enum Language {
  SV,
  EN;

  /** Whether {@code name} is the name of a language, as forms send it. */
  public static boolean isLanguage(String name) {
    for (Language language : values()) {
      if (language.name().equals(name)) {
        return true;
      }
    }
    return false;
  }
}
