package it.chalmers.gamma.platform;

public record TextValue(String value) {
  public static final Rule RULE = Rule.TEXT;

  public TextValue {
    RULE.require(value);
  }

  public static TextValue empty() {
    return new TextValue("");
  }

  public static TextValue valueOf(String value) {
    return new TextValue(value);
  }
}
