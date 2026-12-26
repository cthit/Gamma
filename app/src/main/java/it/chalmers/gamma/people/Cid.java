package it.chalmers.gamma.people;

import static it.chalmers.gamma.platform.Rule.NOT_EMPTY;
import static it.chalmers.gamma.platform.Rule.all;
import static it.chalmers.gamma.platform.Rule.matches;

import it.chalmers.gamma.platform.Id;
import it.chalmers.gamma.platform.Rule;

/**
 * The name of an account at Chalmers. Check {@link #RULE} when someone types one. Some that were
 * stored long ago don't follow it.
 */
public record Cid(String value) implements Id<String> {
  public static final Rule RULE =
      all(
          NOT_EMPTY,
          matches(
              "^([a-z]{4,12})$",
              "Cid length must be between 4 and 12, and only have letters between a - z"));
}
