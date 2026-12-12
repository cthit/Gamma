package it.chalmers.gamma.app.user.domain;

public enum Language {
  SV,
  EN;

  public static boolean isLanguage(String name) {
    for (Language language : values()) {
      if (language.name().equals(name)) {
        return true;
      }
    }
    return false;
  }
}
