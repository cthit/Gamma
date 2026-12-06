package it.chalmers.gamma.app.group.domain;

import java.util.Optional;

/**
 * The year a group is for: one year ({@code end} is null), or two consecutive years for a term that
 * spans new year, such as 24/25.
 */
public record GroupYears(int start, Integer end) {

  public static final int MIN_YEAR = 1990;
  public static final int MAX_YEAR = 2200;

  public GroupYears {
    if (start < MIN_YEAR || start > MAX_YEAR) {
      throw new IllegalArgumentException("Year must be between " + MIN_YEAR + " and " + MAX_YEAR);
    }
    if (end != null && end != start + 1) {
      throw new IllegalArgumentException("The second year must follow the first");
    }
  }

  public static GroupYears single(int year) {
    return new GroupYears(year, null);
  }

  public static GroupYears span(int firstYear) {
    return new GroupYears(firstYear, firstYear + 1);
  }

  /** Builds years from nullable database or form values; no start year means no years. */
  public static Optional<GroupYears> of(Integer start, Integer end) {
    if (start == null) {
      if (end != null) {
        throw new IllegalArgumentException("A second year needs a first year");
      }
      return Optional.empty();
    }
    return Optional.of(new GroupYears(start, end));
  }

  public boolean isSpan() {
    return end != null;
  }

  /** "23" for one year, "24/25" for two. */
  public String label() {
    if (end == null) {
      return "%02d".formatted(start % 100);
    }
    return "%02d/%02d".formatted(start % 100, end % 100);
  }

  /** The same kind of years, one year later: 2023 becomes 2024, 24/25 becomes 25/26. */
  public GroupYears next() {
    return end == null ? single(start + 1) : span(start + 1);
  }

  /**
   * The name people and the APIs see: the base name followed by the years, if there are any, such
   * as "digIT 25", "RevisIT 25/26" or "Kandidatmiddagen".
   */
  public static String displayName(String baseName, Optional<GroupYears> years) {
    return years.map(y -> baseName + " " + y.label()).orElse(baseName);
  }
}
