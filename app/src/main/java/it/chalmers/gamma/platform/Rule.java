package it.chalmers.gamma.platform;

import java.util.function.Predicate;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;

/**
 * What may be typed in a kind of field. Compose one from the rules here, stating the first problem.
 */
@FunctionalInterface
public interface Rule {

  /** The problem to show beside the field, or null if there is none. */
  @Nullable String problemWith(@Nullable String value);

  Rule NOT_NULL = value -> value == null ? "Cannot be null" : null;

  Rule NOT_EMPTY = value -> value == null || value.isEmpty() ? "Cannot be empty" : null;

  Rule NO_HTML =
      that(
          value -> value.chars().noneMatch(character -> "<>&'\"".indexOf(character) >= 0),
          "Cannot have illegal html characters");

  /** The name of a group, a super group or a client. */
  Rule PRETTY_NAME = all(NOT_EMPTY, NO_HTML, between(2, 50));

  /** A description in one language. It may be empty. */
  Rule TEXT = all(NOT_NULL, NO_HTML, atMost(2048));

  static Rule that(Predicate<String> holds, String problem) {
    return value -> holds.test(value) ? null : problem;
  }

  static Rule atMost(int characters) {
    return that(value -> value.length() <= characters, "Must be between 1 and " + characters);
  }

  static Rule atLeast(int characters) {
    return that(value -> value.length() >= characters, "Must be at least " + characters);
  }

  static Rule between(int least, int most) {
    return that(
        value -> value.length() >= least && value.length() <= most,
        "Must be between " + least + " and " + most);
  }

  static Rule matches(String regex, String problem) {
    var pattern = Pattern.compile(regex);
    return that(value -> pattern.matcher(value).matches(), problem);
  }

  /** The rules in order. The first problem is the one that is shown. */
  static Rule all(Rule... rules) {
    return value -> {
      for (Rule rule : rules) {
        String problem = rule.problemWith(value);
        if (problem != null) return problem;
      }
      return null;
    };
  }

  /** For a type that can't exist with a wrong value. */
  default void require(@Nullable String value) {
    String problem = problemWith(value);
    if (problem != null) throw new IllegalArgumentException(problem);
  }
}
