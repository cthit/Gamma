package it.chalmers.gamma.app.validation;

/**
 * Text that PostgreSQL can store and compare. It refuses the NUL character in text, and a lone
 * surrogate is not a character at all, so neither may reach it from a request: a query with one
 * fails, which would be an internal error instead of a refused request.
 */
public final class StorableText {

  private StorableText() {}

  /** Whether {@code text} has no NUL character and no surrogate without its pair. */
  public static boolean isStorable(String text) {
    for (int i = 0; i < text.length(); i++) {
      char c = text.charAt(i);
      if (c == '\0') {
        return false;
      }
      if (Character.isHighSurrogate(c)) {
        if (i + 1 < text.length() && Character.isLowSurrogate(text.charAt(i + 1))) {
          i++;
        } else {
          return false;
        }
      } else if (Character.isLowSurrogate(c)) {
        return false;
      }
    }
    return true;
  }
}
