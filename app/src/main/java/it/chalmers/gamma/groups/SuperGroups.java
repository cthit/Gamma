package it.chalmers.gamma.groups;

import static it.chalmers.gamma.platform.db.Db.violates;
import static java.util.stream.Collectors.toUnmodifiableMap;

import it.chalmers.gamma.platform.Id;
import it.chalmers.gamma.platform.Refusal;
import it.chalmers.gamma.platform.Text;
import it.chalmers.gamma.platform.db.Db;
import it.chalmers.gamma.platform.db.Lock;
import it.chalmers.gamma.platform.db.Row;
import it.chalmers.gamma.platform.db.Texts;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The super groups, such as digIT, which has one group for each term.
 *
 * <p>Those of the type alumni can be linked to the current super group they are the alumni of. The
 * two then share a yearbook. A change of a link concerns several super groups, so everything that
 * changes one takes {@link Lock#SUPER_GROUPS} first.
 */
@Service
public class SuperGroups {
  /** What an administrator decides about a super group. */
  public record Details(
      String name, String prettyName, String type, Text description, Link alumniOf) {}

  /** What to do with the link from an alumni group to the current one. */
  public sealed interface Link {
    /** The form did not say anything about it. */
    record Keep() implements Link {}

    record Remove() implements Link {}

    record To(SuperGroupId current) implements Link {}
  }

  private static final String SELECT =
      """
      SELECT s.super_group_id,s.version,s.e_name,s.pretty_name,s.super_group_type_name,
             t.sv AS sv_description,t.en AS en_description
      FROM g_super_group s JOIN g_text t ON t.text_id=s.description
      """;

  private final Db db;
  private final Texts texts;
  private final SuperGroupTypeList types;

  SuperGroups(Db db, Texts texts, SuperGroupTypeList types) {
    this.db = db;
    this.texts = texts;
    this.types = types;
  }

  /** The id in a request. */
  static SuperGroupId id(String text) {
    return new SuperGroupId(Id.parse(text, SuperGroups::notFound));
  }

  static Refusal notFound() {
    return Refusal.notFound("Super group not found");
  }

  public List<SuperGroupSummary> list() {
    return this.db.list(SELECT, SuperGroups::read);
  }

  List<SuperGroupSummary> ofType(String type) {
    if (!this.types.has(type)) throw SuperGroupTypeList.notFound();
    return this.db.list(SELECT + " WHERE s.super_group_type_name=?", SuperGroups::read, type);
  }

  SuperGroupSummary get(SuperGroupId id) {
    return this.db
        .find(SELECT + " WHERE s.super_group_id=?", SuperGroups::read, id)
        .orElseThrow(SuperGroups::notFound);
  }

  /** Those that do not exist are left out. */
  public Map<SuperGroupId, SuperGroupSummary> find(Collection<SuperGroupId> ids) {
    if (ids.isEmpty()) return Map.of();
    return this.db
        .list(SELECT + " WHERE s.super_group_id = ANY (?)", SuperGroups::read, ids)
        .stream()
        .collect(toUnmodifiableMap(found -> new SuperGroupId(found.id()), Function.identity()));
  }

  private static SuperGroupSummary read(Row row) {
    return new SuperGroupSummary(
        row.uuid("super_group_id"),
        row.number("version"),
        row.text("e_name"),
        row.text("pretty_name"),
        row.text("super_group_type_name"),
        row.text("sv_description"),
        row.text("en_description"));
  }

  @Transactional
  public void create(SuperGroupId id, Details superGroup) {
    save(id, 0, superGroup, alumniOf(superGroup, Optional.empty()));
  }

  /** {@code version} is that of the super group when the form was loaded. */
  @Transactional
  public void change(SuperGroupId id, int version, Details superGroup) {
    Optional<SuperGroupId> linkedTo =
        this.db
            .find(
                "SELECT alumni_of FROM g_super_group WHERE super_group_id=?",
                row -> Optional.ofNullable(row.uuid("alumni_of")).map(SuperGroupId::new),
                id)
            .orElseThrow(SuperGroups::notFound);
    save(id, version, superGroup, alumniOf(superGroup, linkedTo));
  }

  private static Optional<SuperGroupId> alumniOf(
      Details superGroup, Optional<SuperGroupId> linkedTo) {
    return switch (superGroup.alumniOf()) {
      case Link.Keep() -> SuperGroupTypes.isAlumni(superGroup.type()) ? linkedTo : Optional.empty();
      case Link.Remove() -> Optional.empty();
      case Link.To(var current) -> Optional.of(current);
    };
  }

  /** {@code version} is what the caller believes is stored, and 0 for one that is new. */
  private void save(
      SuperGroupId id, int version, Details superGroup, Optional<SuperGroupId> alumniOf) {
    this.db.lock(Lock.SUPER_GROUPS);
    var stored =
        this.db.find(
            "SELECT version FROM g_super_group WHERE super_group_id=? FOR NO KEY UPDATE",
            row -> row.number("version"),
            id);
    if (stored.orElse(0) != version) throw Refusal.changed();
    try {
      if (stored.isEmpty()) {
        this.db.update(
            """
            INSERT INTO g_super_group(super_group_id,e_name,pretty_name,super_group_type_name,
                                      alumni_of,description,version,created_at,updated_at)
            VALUES(?,?,?,?,?,?,1,now(),now())
            """,
            id,
            superGroup.name(),
            superGroup.prettyName(),
            superGroup.type(),
            alumniOf,
            this.texts.add(superGroup.description()));
      } else {
        // An alumni group without a link remembers the last one, so that Gamma can tell that the
        // administrator has already said no to it.
        boolean unlinked = SuperGroupTypes.isAlumni(superGroup.type()) && alumniOf.isEmpty();
        var description =
            this.db.get(
                """
                UPDATE g_super_group
                SET e_name=?,pretty_name=?,super_group_type_name=?,alumni_of=?,
                    dismissed_alumni_of=
                      CASE WHEN ? THEN coalesce(alumni_of,dismissed_alumni_of) END,
                    version=coalesce(version,0)+1,updated_at=clock_timestamp()
                WHERE super_group_id=? RETURNING description
                """,
                row -> row.uuid("description"),
                superGroup.name(),
                superGroup.prettyName(),
                superGroup.type(),
                alumniOf,
                unlinked,
                id);
        this.texts.change(description, superGroup.description());
      }
    } catch (DataIntegrityViolationException e) {
      throw refusalOf(e);
    }
  }

  private static RuntimeException refusalOf(DataIntegrityViolationException e) {
    if (violates(e, "g_super_group_e_name_key")) {
      return Refusal.field("name", "Super group with name already exists");
    }
    if (violates(e, "g_super_group_super_group_type_name_fkey")) {
      return Refusal.field("type", "Choose a type");
    }
    // Only alumni can have a link, and only to another super group that is not alumni.
    if (violates(e, "alumni_source") || violates(e, "alumni_target")) return invalidAlumniOf();
    return e;
  }

  static Refusal invalidAlumniOf() {
    return Refusal.field("alumniOf", "Choose an existing group outside Alumni or remove the link.");
  }

  @Transactional
  public void delete(SuperGroupId id) {
    this.db.lock(Lock.SUPER_GROUPS);
    this.db
        .find("SELECT 1 FROM g_super_group WHERE super_group_id=? FOR UPDATE", row -> true, id)
        .orElseThrow(SuperGroups::notFound);
    if (this.db.exists("SELECT 1 FROM g_group WHERE super_group_id=?", id)) {
      throw Use.GROUPS.refusal();
    }
    this.db
        .find(
            """
            SELECT dependency FROM g_client_group_usage WHERE super_group_id=?
            ORDER BY dependency LIMIT 1
            """,
            row -> row.one(Use.class, "dependency"),
            id)
        .ifPresent(use -> {
          throw use.refusal();
        });
    try {
      this.db.update("DELETE FROM g_super_group WHERE super_group_id=?", id);
    } catch (DataIntegrityViolationException e) {
      // Someone started to use it after the checks.
      if (violates(e, "g_group_super_group_id_fkey")) throw Use.GROUPS.refusal();
      if (violates(e, "g_client_authority_super_group_super_group_id_fkey")) {
        throw Use.CLIENT_AUTHORITIES.refusal();
      }
      throw e;
    }
  }

  /** What keeps a super group from being deleted. The view g_client_group_usage has these names. */
  private enum Use {
    GROUPS("The super group has groups. Delete them before deleting the super group."),
    CLIENT_AUTHORITIES(
        "Client authorities still use this super group. Remove it from them before deleting the"
            + " super group."),
    ONLY_CLIENT_RESTRICTION(
        "Only members of this super group may sign in to some clients. Without it, everyone could,"
            + " so delete those clients first.");

    private final String problem;

    Use(String problem) {
      this.problem = problem;
    }

    Refusal refusal() {
      return Refusal.notPossible(this.problem);
    }
  }
}
