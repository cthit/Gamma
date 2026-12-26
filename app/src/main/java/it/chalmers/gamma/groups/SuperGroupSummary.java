package it.chalmers.gamma.groups;

import it.chalmers.gamma.platform.db.Row;
import java.util.UUID;

/**
 * What everyone may know about a super group. The names of the parts, and their order, are also
 * those in the public API.
 */
public record SuperGroupSummary(
    UUID id,
    int version,
    String name,
    String prettyName,
    String type,
    String svDescription,
    String enDescription) {

  /** To select from {@link #TABLES}, for {@link #read}. */
  static final String COLUMNS =
      """
      s.super_group_id,s.version AS super_version,s.e_name AS super_name,
      s.pretty_name AS super_pretty,s.super_group_type_name,st.sv AS super_sv,st.en AS super_en
      """;

  static final String TABLES = " g_super_group s JOIN g_text st ON st.text_id=s.description ";

  static final String SELECT = "SELECT " + COLUMNS + " FROM " + TABLES;

  static SuperGroupSummary read(Row row) {
    return new SuperGroupSummary(
        row.uuid("super_group_id"),
        row.number("super_version"),
        row.text("super_name"),
        row.text("super_pretty"),
        row.text("super_group_type_name"),
        row.text("super_sv"),
        row.text("super_en"));
  }

  public SuperGroupSummary(SuperGroup superGroup) {
    this(
        superGroup.id().value(),
        superGroup.version(),
        superGroup.name().value(),
        superGroup.prettyName().value(),
        superGroup.type().value(),
        superGroup.description().sv(),
        superGroup.description().en());
  }
}
