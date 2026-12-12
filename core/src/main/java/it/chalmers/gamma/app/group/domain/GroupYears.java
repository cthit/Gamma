package it.chalmers.gamma.app.group.domain;

import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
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

  /**
   * Years of the same kind as {@code like} (one year or two) starting this year, or next year when
   * those are {@code taken}.
   */
  public static GroupYears suggestedYears(GroupYears like, List<GroupYears> taken, int thisYear) {
    GroupYears current = like.isSpan() ? GroupYears.span(thisYear) : GroupYears.single(thisYear);
    return taken.contains(current) ? current.next() : current;
  }

  /** The year a group is from: its first year, or the year it was created when it has none. */
  public static int yearOf(Integer yearStart, Instant createdAt) {
    return yearStart != null ? yearStart : createdAt.atZone(ZoneOffset.UTC).getYear();
  }

  /**
   * Changes the years at the end of a group's short name ("digit2025", "revisit2425") to {@code
   * next}. Returns null when the old years can't be found in the name.
   */
  public static String nextName(String name, GroupYears years, GroupYears next) {
    List<Pair> candidates = new ArrayList<>();
    if (years.isSpan()) {
      candidates.add(
          new Pair(
              "%d%d".formatted(years.start(), years.end()),
              "%d%d".formatted(next.start(), next.end())));
      candidates.add(
          new Pair(
              "%02d%02d".formatted(years.start() % 100, years.end() % 100),
              "%02d%02d".formatted(next.start() % 100, next.end() % 100)));
    }
    candidates.add(new Pair(String.valueOf(years.start()), String.valueOf(next.start())));
    candidates.add(
        new Pair("%02d".formatted(years.start() % 100), "%02d".formatted(next.start() % 100)));

    String lower = name.toLowerCase(Locale.ROOT);
    for (Pair candidate : candidates) {
      if (lower.endsWith(candidate.from)) {
        return name.substring(0, name.length() - candidate.from.length()) + candidate.to;
      }
    }
    return null;
  }

  private record Pair(String from, String to) {}
}
