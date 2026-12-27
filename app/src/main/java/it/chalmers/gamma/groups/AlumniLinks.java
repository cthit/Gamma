package it.chalmers.gamma.groups;

import it.chalmers.gamma.platform.db.Db;
import it.chalmers.gamma.platform.db.Lock;
import it.chalmers.gamma.platform.db.Row;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class AlumniLinks {
  record Group(SuperGroupId id, String prettyName, int version) {}

  record Entry(Group alumni, Status status) {}

  sealed interface Status {}

  record Separate() implements Status {}

  record Linked(Group current) implements Status {}

  record Suggestion(
      Group current, int terms, int firstYear, int lastYear, List<String> names, boolean dismissed)
      implements Status {}

  enum Decision {
    CONNECT,
    KEEP_SEPARATE
  }

  record Loaded(SuperGroupId id, int version) {}

  private final Db db;

  AlumniLinks(Db db) {
    this.db = db;
  }

  List<Entry> list() {
    return this.db.list(
        """
        SELECT a.super_group_id AS alumni_id,a.pretty_name AS alumni_name,
               a.version AS alumni_version,
               c.super_group_id AS current_id,c.pretty_name AS current_name,
               c.version AS current_version,
               s.terms,s.first_year,s.last_year,s.names,
               a.dismissed_alumni_of=s.current_id AS dismissed
        FROM g_super_group a
        LEFT JOIN g_alumni_suggestion s ON s.alumni_id=a.super_group_id
        LEFT JOIN g_super_group c ON c.super_group_id=coalesce(a.alumni_of,s.current_id)
        WHERE lower(a.super_group_type_name)='alumni'
        ORDER BY lower(a.pretty_name),a.super_group_id
        """,
        row -> new Entry(group(row, "alumni"), status(row)));
  }

  private static Status status(Row row) {
    if (row.uuid("current_id") == null) return new Separate();
    var current = group(row, "current");
    int terms = row.number("terms");
    if (terms == 0) return new Linked(current);
    return new Suggestion(
        current,
        terms,
        row.number("first_year"),
        row.number("last_year"),
        row.texts("names"),
        row.is("dismissed"));
  }

  private static Group group(Row row, String role) {
    return new Group(
        new SuperGroupId(row.uuid(role + "_id")),
        row.text(role + "_name"),
        row.number(role + "_version"));
  }

  boolean lockAffectedYearbooks(SuperGroupId group, Optional<SuperGroupId> newCurrent) {
    this.db.lock(Lock.SUPER_GROUPS);
    var locked =
        this.db.list(
            """
            SELECT affected.super_group_id FROM g_super_group edited
            JOIN g_super_group affected
              ON affected.super_group_id IN (edited.super_group_id, edited.alumni_of, ?)
              OR edited.super_group_id IN (affected.alumni_of, affected.dismissed_alumni_of)
            WHERE edited.super_group_id=?
            ORDER BY affected.super_group_id FOR UPDATE OF affected
            """,
            row -> row.uuid("super_group_id"),
            newCurrent,
            group);
    return locked.contains(group.value());
  }

  @Transactional
  public void decide(Decision decision, Loaded alumni, Loaded current) {
    lockAffectedYearbooks(alumni.id(), Optional.of(current.id()));
    this.db.updateOne(
        """
        UPDATE g_super_group a
        SET alumni_of=CASE WHEN ? THEN s.current_id END,
            dismissed_alumni_of=CASE WHEN ? THEN s.current_id END,
            version=coalesce(a.version,0)+1,updated_at=clock_timestamp()
        FROM g_alumni_suggestion s
        JOIN g_super_group c ON c.active_super_group_id=s.current_id
        WHERE a.super_group_id=s.alumni_id AND a.alumni_of IS NULL
          AND s.alumni_id=? AND coalesce(a.version,0)=?
          AND s.current_id=? AND coalesce(c.version,0)=?
        """,
        decision == Decision.CONNECT,
        decision == Decision.KEEP_SEPARATE,
        alumni.id(),
        alumni.version(),
        current.id(),
        current.version());
  }
}
