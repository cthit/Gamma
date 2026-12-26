package it.chalmers.gamma.platform;

import java.io.Serializable;

public record PrettyName(String value) implements Serializable {
  public static final Rule RULE = Rule.PRETTY_NAME;

  public PrettyName {
    RULE.require(value);
  }
}
