package it.chalmers.gamma.people;

import static it.chalmers.gamma.platform.Rule.NOT_EMPTY;
import static it.chalmers.gamma.platform.Rule.NO_HTML;
import static it.chalmers.gamma.platform.Rule.all;
import static it.chalmers.gamma.platform.Rule.atMost;
import static it.chalmers.gamma.platform.Rule.that;

import it.chalmers.gamma.platform.Rule;
import java.time.Year;

/** What may be typed in the forms about a person. See also {@link Cid} and {@link NewPassword}. */
public final class PersonRules {
  private static final int FIRST_YEAR = 2001;

  private PersonRules() {}

  /** A nick, a first name or a last name. */
  public static final Rule NAME = all(NOT_EMPTY, NO_HTML, atMost(50));

  public static final Rule LANGUAGE = that(Language::isLanguage, "Choose Swedish or English");

  public static final Rule ACCEPTANCE_YEAR =
      that(
          year ->
              Integer.parseInt(year) >= FIRST_YEAR
                  && Integer.parseInt(year) <= Year.now().getValue(),
          "Acceptance year must be between " + FIRST_YEAR + " and current year");
}
