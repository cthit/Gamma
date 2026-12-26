package it.chalmers.gamma.platform;

/** The same text in Swedish and in English. {@link Rule#TEXT} says what may be typed. */
public record Text(String sv, String en) {
  public static final Text EMPTY = new Text("", "");
}
