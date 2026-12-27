package it.chalmers.gamma.platform;

public record Text(String sv, String en) {
  public static final Text EMPTY = new Text("", "");
}
