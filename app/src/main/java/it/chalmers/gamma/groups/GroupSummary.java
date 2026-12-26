package it.chalmers.gamma.groups;

import it.chalmers.gamma.images.ImageUri;
import it.chalmers.gamma.platform.db.Row;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * What everyone may know about a group, without who is in it. The names of the parts, and their
 * order, are also those in the public API.
 *
 * @param prettyName with the years, such as "digIT 25/26"
 * @param baseName without the years
 * @param years such as "25/26"
 */
public record GroupSummary(
    UUID id,
    String name,
    String prettyName,
    String baseName,
    @Nullable Integer yearStart,
    @Nullable Integer yearEnd,
    @Nullable String years,
    SuperGroupSummary superGroup,
    int version,
    Instant createdAt,
    String avatarVersion,
    String bannerVersion) {

  /** To select from {@link #TABLES}, for {@link #read}. */
  static final String COLUMNS =
      """
      g.group_id,g.version AS group_version,g.e_name AS group_name,g.pretty_name AS group_pretty,
      g.year_start,g.year_end,g.created_at,i.avatar_uri,i.banner_uri,
      """
          + SuperGroupSummary.COLUMNS;

  static final String TABLES =
      " g_group g JOIN ("
          + SuperGroupSummary.TABLES
          + """
          ) ON s.super_group_id=g.super_group_id
          LEFT JOIN %s i ON i.group_id=g.group_id
          """
              .formatted(GroupImages.LATEST_PAIR_PER_GROUP);

  static final String SELECT = "SELECT " + COLUMNS + " FROM " + TABLES;

  /** For {@code ORDER BY}. A group without years belongs to the year it was created. */
  static final String NEWEST_FIRST =
      """
      COALESCE(g.year_start,EXTRACT(YEAR FROM g.created_at AT TIME ZONE 'UTC')) DESC,
      g.created_at DESC,g.group_id
      """;

  static GroupSummary read(Row row) {
    var yearStart = row.numberOrNull("year_start");
    var yearEnd = row.numberOrNull("year_end");
    var years = GroupYears.of(yearStart, yearEnd);
    String baseName = row.text("group_pretty");
    return new GroupSummary(
        row.uuid("group_id"),
        row.text("group_name"),
        GroupYears.displayName(baseName, years),
        baseName,
        yearStart,
        yearEnd,
        years.map(GroupYears::label).orElse(null),
        SuperGroupSummary.read(row),
        row.number("group_version"),
        row.time("created_at"),
        imageVersion(row.text("avatar_uri"), ImageUri.DEFAULT_GROUP_AVATAR),
        imageVersion(row.text("banner_uri"), ImageUri.DEFAULT_GROUP_BANNER));
  }

  private static String imageVersion(@Nullable String uri, ImageUri ifNone) {
    return (uri == null ? ifNone : new ImageUri(uri)).version();
  }

  public static String displayName(
      String baseName, @Nullable Integer yearStart, @Nullable Integer yearEnd) {
    return GroupYears.displayName(baseName, GroupYears.of(yearStart, yearEnd));
  }

  Optional<GroupYears> groupYears() {
    return GroupYears.of(this.yearStart, this.yearEnd);
  }

  public String yearsOrName() {
    return this.years != null ? this.years : this.baseName;
  }
}
