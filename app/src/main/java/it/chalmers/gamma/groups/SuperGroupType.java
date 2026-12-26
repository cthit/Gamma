package it.chalmers.gamma.groups;

import static it.chalmers.gamma.platform.Rule.NOT_EMPTY;
import static it.chalmers.gamma.platform.Rule.all;
import static it.chalmers.gamma.platform.Rule.matches;

import it.chalmers.gamma.platform.Id;
import it.chalmers.gamma.platform.Rule;

public record SuperGroupType(String value) implements Id<String> {
  public static final Rule RULE =
      all(
          NOT_EMPTY,
          matches("^([a-z]{3,30})$", "must be made using a-z, with length between 3-30"));

  public SuperGroupType {
    RULE.require(value);
  }

  public static boolean isAlumni(String type) {
    return "alumni".equalsIgnoreCase(type);
  }

  public static SuperGroupType valueOf(String name) {
    return new SuperGroupType(name);
  }
}
