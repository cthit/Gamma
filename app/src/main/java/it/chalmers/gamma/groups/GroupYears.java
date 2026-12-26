package it.chalmers.gamma.groups;

import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import org.jspecify.annotations.Nullable;

/** The one or two years of a group, such as 2025 or 2025/2026. Some groups have none. */
public record GroupYears(int start, @Nullable Integer end) {

  static final int MIN_YEAR = 1990;
  static final int MAX_YEAR = 2200;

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

  static GroupYears span(int firstYear) {
    return new GroupYears(firstYear, firstYear + 1);
  }

  static Optional<GroupYears> of(@Nullable Integer start, @Nullable Integer end) {
    if (start == null) {
      if (end != null) {
        throw new IllegalArgumentException("A second year needs a first year");
      }
      return Optional.empty();
    }
    return Optional.of(new GroupYears(start, end));
  }

  private boolean isSpan() {
    return end != null;
  }

  /** Such as 25 or 25/26. */
  String label() {
    if (end == null) {
      return "%02d".formatted(start % 100);
    }
    return "%02d/%02d".formatted(start % 100, end % 100);
  }

  GroupYears next() {
    return end == null ? single(start + 1) : span(start + 1);
  }

  static String displayName(String baseName, Optional<GroupYears> years) {
    return years.map(y -> baseName + " " + y.label()).orElse(baseName);
  }

  /** This year, or the next if that is taken, for a group with as many years as {@code like}. */
  static GroupYears suggestedYears(GroupYears like, List<GroupYears> taken, int thisYear) {
    GroupYears current = like.isSpan() ? GroupYears.span(thisYear) : GroupYears.single(thisYear);
    return taken.contains(current) ? current.next() : current;
  }

  /** What groups are ordered by. Those without years have the year they were created. */
  public static int yearOf(@Nullable Integer yearStart, Instant createdAt) {
    return yearStart != null ? yearStart : createdAt.atZone(ZoneOffset.UTC).getYear();
  }

  /** The same name with the next years instead, or null if it does not end with the years. */
  static @Nullable String nextName(String name, GroupYears years, GroupYears next) {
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
