package it.chalmers.gamma.groups;

import static it.chalmers.gamma.platform.db.Db.violates;
import static java.util.stream.Collectors.toUnmodifiableMap;

import it.chalmers.gamma.platform.Id;
import it.chalmers.gamma.platform.Refusal;
import it.chalmers.gamma.platform.Text;
import it.chalmers.gamma.platform.db.Db;
import it.chalmers.gamma.platform.db.Lock;
import it.chalmers.gamma.platform.db.Texts;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class SuperGroups {
  private static final String DELETED =
      "This super group no longer exists. Your changes were not saved.";

  public record Details(
      String name, String prettyName, String type, Text description, Link alumniOf) {}

  public sealed interface Link {
    record Keep() implements Link {}

    record Remove() implements Link {}

    record To(SuperGroupId current) implements Link {}
  }

  private final Db db;
  private final Texts texts;
  private final SuperGroupTypes types;
  private final AlumniLinks alumniLinks;

  SuperGroups(Db db, Texts texts, SuperGroupTypes types, AlumniLinks alumniLinks) {
    this.db = db;
    this.texts = texts;
    this.types = types;
    this.alumniLinks = alumniLinks;
  }

  static SuperGroupId id(String text) {
    return new SuperGroupId(Id.parse(text, SuperGroups::notFound));
  }

  static Refusal notFound() {
    return Refusal.notFound("Super group not found");
  }

  public List<SuperGroupSummary> list() {
    return this.db.list(SuperGroupSummary.SELECT, SuperGroupSummary::read);
  }

  List<SuperGroupSummary> ofType(String type) {
    if (!this.types.has(type)) throw SuperGroupTypes.notFound();
    return this.db.list(
        SuperGroupSummary.SELECT + " WHERE s.super_group_type_name=?",
        SuperGroupSummary::read,
        type);
  }

  SuperGroupSummary get(SuperGroupId id) {
    return this.db
        .find(SuperGroupSummary.SELECT + " WHERE s.super_group_id=?", SuperGroupSummary::read, id)
        .orElseThrow(SuperGroups::notFound);
  }

  public Map<SuperGroupId, SuperGroupSummary> find(Collection<SuperGroupId> ids) {
    if (ids.isEmpty()) return Map.of();
    return this.db
        .list(
            SuperGroupSummary.SELECT + " WHERE s.super_group_id = ANY (?)",
            SuperGroupSummary::read,
            ids)
        .stream()
        .collect(toUnmodifiableMap(found -> new SuperGroupId(found.id()), Function.identity()));
  }

  @Transactional(propagation = Propagation.MANDATORY)
  public boolean lockAllReferences(Set<SuperGroupId> ids) {
    return this.db.lockReferences(
            """
            SELECT 1 FROM g_super_group
            WHERE super_group_id = ANY (?) AND description IS NOT NULL ORDER BY super_group_id
            """,
            ids)
        == ids.size();
  }

  @Transactional
  public void create(SuperGroupId id, Details superGroup) {
    this.db.lock(Lock.SUPER_GROUPS);
    try {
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
          alumniOf(superGroup, Optional.empty()),
          this.texts.add(superGroup.description()));
    } catch (DataIntegrityViolationException e) {
      throw refusalOf(e);
    }
  }

  @Transactional
  void change(SuperGroupId id, int version, Details superGroup) {
    Optional<SuperGroupId> linkedTo =
        this.db
            .find(
                "SELECT alumni_of FROM g_super_group WHERE super_group_id=?",
                row -> Optional.ofNullable(row.uuid("alumni_of")).map(SuperGroupId::new),
                id)
            .orElseThrow(() -> Refusal.notFound(DELETED));
    var alumniOf = alumniOf(superGroup, linkedTo);
    boolean unlinked = SuperGroupTypes.isAlumni(superGroup.type()) && alumniOf.isEmpty();
    if (!this.alumniLinks.lockAffectedYearbooks(id, alumniOf)) throw Refusal.changed(DELETED);
    try {
      var description =
          this.db
              .find(
                  """
                  UPDATE g_super_group
                  SET e_name=?,pretty_name=?,super_group_type_name=?,alumni_of=?,
                      dismissed_alumni_of=
                        CASE WHEN ? THEN coalesce(alumni_of,dismissed_alumni_of) END,
                      version=coalesce(version,0)+1,updated_at=clock_timestamp()
                  WHERE super_group_id=? AND coalesce(version,0)=? RETURNING description
                  """,
                  row -> row.uuid("description"),
                  superGroup.name(),
                  superGroup.prettyName(),
                  superGroup.type(),
                  alumniOf,
                  unlinked,
                  id,
                  version)
              .orElseThrow(Refusal::changed);
      this.texts.change(description, superGroup.description());
    } catch (DataIntegrityViolationException e) {
      throw refusalOf(e);
    }
  }

  private static Optional<SuperGroupId> alumniOf(
      Details superGroup, Optional<SuperGroupId> linkedTo) {
    return switch (superGroup.alumniOf()) {
      case Link.Keep() -> SuperGroupTypes.isAlumni(superGroup.type()) ? linkedTo : Optional.empty();
      case Link.Remove() -> Optional.empty();
      case Link.To(var current) -> Optional.of(current);
    };
  }

  private static RuntimeException refusalOf(DataIntegrityViolationException e) {
    if (violates(e, "g_super_group_e_name_key")) {
      return Refusal.field("name", "Super group with name already exists");
    }
    if (violates(e, "g_super_group_super_group_type_name_fkey")) {
      return Refusal.field("type", "Choose a type");
    }
    if (violates(e, "alumni_source") || violates(e, "alumni_target")) return invalidAlumniOf();
    return e;
  }

  static Refusal invalidAlumniOf() {
    return Refusal.field("alumniOf", "Choose an existing group outside Alumni or remove the link.");
  }

  @Transactional
  void delete(SuperGroupId id) {
    this.db.lock(Lock.CLIENT_CASCADES);
    this.alumniLinks.lockAffectedYearbooks(id, Optional.empty());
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
      if (this.db.update("DELETE FROM g_super_group WHERE super_group_id=?", id) == 0) {
        throw notFound();
      }
    } catch (DataIntegrityViolationException e) {
      if (violates(e, "g_group_super_group_id_fkey")) throw Use.GROUPS.refusal();
      if (violates(e, "g_client_authority_super_group_super_group_id_fkey")) {
        throw Use.CLIENT_AUTHORITIES.refusal();
      }
      throw e;
    }
  }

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
