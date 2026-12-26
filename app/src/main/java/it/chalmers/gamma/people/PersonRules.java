package it.chalmers.gamma.people;

import static it.chalmers.gamma.platform.Rule.NOT_EMPTY;
import static it.chalmers.gamma.platform.Rule.NO_HTML;
import static it.chalmers.gamma.platform.Rule.all;
import static it.chalmers.gamma.platform.Rule.atMost;
import static it.chalmers.gamma.platform.Rule.that;

import it.chalmers.gamma.platform.Rule;
import java.time.Year;

public final class PersonRules {
  private static final int FIRST_YEAR = 2001;

  private PersonRules() {}

  static final Rule NAME = all(NOT_EMPTY, NO_HTML, atMost(50));

  static final Rule LANGUAGE =
      that(value -> "SV".equals(value) || "EN".equals(value), "Choose Swedish or English");

  public static final Rule ACCEPTANCE_YEAR =
      that(
          year ->
              Integer.parseInt(year) >= FIRST_YEAR
                  && Integer.parseInt(year) <= Year.now().getValue(),
          "Acceptance year must be between " + FIRST_YEAR + " and current year");
}
