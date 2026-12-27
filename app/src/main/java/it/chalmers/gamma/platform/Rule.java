package it.chalmers.gamma.platform;

import java.util.function.Predicate;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;

@FunctionalInterface
public interface Rule {

  @Nullable String problemWith(@Nullable String value);

  Rule NOT_NULL = value -> value == null ? "Cannot be null" : null;

  Rule NOT_EMPTY = value -> value == null || value.isEmpty() ? "Cannot be empty" : null;

  Rule NO_HTML =
      that(
          value -> value.chars().noneMatch(character -> "<>&'\"".indexOf(character) >= 0),
          "Cannot have illegal html characters");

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

  static Rule all(Rule... rules) {
    return value -> {
      for (Rule rule : rules) {
        String problem = rule.problemWith(value);
        if (problem != null) return problem;
      }
      return null;
    };
  }

  default void require(@Nullable String value) {
    String problem = problemWith(value);
    if (problem != null) throw new IllegalArgumentException(problem);
  }
}
