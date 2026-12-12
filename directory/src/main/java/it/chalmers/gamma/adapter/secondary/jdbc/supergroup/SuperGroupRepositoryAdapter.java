package it.chalmers.gamma.adapter.secondary.jdbc.supergroup;

import static it.chalmers.gamma.adapter.secondary.jdbc.JdbcRows.*;

import it.chalmers.gamma.adapter.secondary.jdbc.Texts;
import it.chalmers.gamma.app.common.PrettyName;
import it.chalmers.gamma.app.common.Text;
import it.chalmers.gamma.app.supergroup.domain.SuperGroup;
import it.chalmers.gamma.app.supergroup.domain.SuperGroupId;
import it.chalmers.gamma.app.supergroup.domain.SuperGroupRepository;
import it.chalmers.gamma.app.supergroup.domain.SuperGroupType;
import it.chalmers.gamma.app.user.domain.Name;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
@Transactional
public class SuperGroupRepositoryAdapter implements SuperGroupRepository {
  private final JdbcTemplate db;

  public SuperGroupRepositoryAdapter(JdbcTemplate db) {
    this.db = db;
  }

  private static final String SELECT =
      """
      SELECT s.super_group_id,s.version AS super_version,s.e_name AS super_name,s.pretty_name AS super_pretty,
             s.super_group_type_name,s.alumni_of,st.sv AS super_sv,st.en AS super_en
      FROM g_super_group s JOIN g_text st ON st.text_id=s.description
      """;

  private static SuperGroup read(ResultSet r, int n) throws SQLException {
    return new SuperGroup(
        new SuperGroupId(uuid(r, "super_group_id")),
        r.getInt("super_version"),
        new Name(r.getString("super_name")),
        new PrettyName(r.getString("super_pretty")),
        new SuperGroupType(r.getString("super_group_type_name")),
        new Text(r.getString("super_sv"), r.getString("super_en")),
        Optional.ofNullable(uuid(r, "alumni_of")).map(SuperGroupId::new));
  }

  @Override
  public void save(SuperGroup group) {
    UUID id = group.id().value();
    UUID alumniOf = group.alumniOf().map(SuperGroupId::value).orElse(null);
    var stored =
        one(
            db,
            "SELECT version FROM g_super_group WHERE super_group_id=? FOR NO KEY UPDATE",
            (r, n) -> r.getInt(1),
            id);
    try {
      if (isNew(stored, group.version())) {
        db.update(
            """
            INSERT INTO g_super_group(super_group_id,e_name,pretty_name,super_group_type_name,alumni_of,description,version,created_at,updated_at)
            VALUES(?,?,?,?,?,?,1,now(),now())
            """,
            id,
            group.name().value(),
            group.prettyName().value(),
            group.type().value(),
            alumniOf,
            Texts.insert(db, group.description()));
      } else {
        UUID text =
            db.queryForObject(
                """
                UPDATE g_super_group
                SET e_name=?,pretty_name=?,super_group_type_name=?,alumni_of=?,
                    dismissed_alumni_of=CASE WHEN ? THEN coalesce(alumni_of,dismissed_alumni_of) END,
                    version=coalesce(version, 0)+1,updated_at=clock_timestamp()
                WHERE super_group_id=? RETURNING description
                """,
                UUID.class,
                group.name().value(),
                group.prettyName().value(),
                group.type().value(),
                alumniOf,
                alumniOf == null && SuperGroupType.isAlumni(group.type().value()),
                id);
        Texts.update(db, text, group.description());
      }
    } catch (DataIntegrityViolationException e) {
      if (violates(e, "alumni_target") || violates(e, "alumni_source"))
        throw new SuperGroup.InvalidAlumniLinkException();
      if (violates(e, "g_super_group_super_group_type_name_fkey"))
        throw new TypeNotFoundRuntimeException();
      if (violates(e, "g_super_group_e_name_key")) throw new NameAlreadyExistsRuntimeException();
      throw e;
    }
  }

  @Override
  @Transactional(rollbackFor = SuperGroupIsUsedException.class)
  public void delete(SuperGroupId groupId)
      throws SuperGroupNotFoundException, SuperGroupIsUsedException {
    var id = groupId.value();
    db.execute("SELECT pg_advisory_xact_lock(7102466)");
    if (db.queryForList(
            "SELECT super_group_id FROM g_super_group WHERE super_group_id=? FOR UPDATE",
            UUID.class,
            id)
        .isEmpty()) throw new SuperGroupNotFoundException();
    if (exists(db, "SELECT 1 FROM g_group WHERE super_group_id=?", id))
      throw new SuperGroupIsUsedException(SuperGroupUsage.GROUPS);
    if (exists(db, "SELECT 1 FROM g_client_authority_super_group WHERE super_group_id=?", id))
      throw new SuperGroupIsUsedException(SuperGroupUsage.CLIENT_AUTHORITIES);
    if (exists(
        db,
        """
        SELECT 1 FROM g_client_restriction_super_group r WHERE super_group_id=?
        AND NOT EXISTS (SELECT 1 FROM g_client_restriction_super_group other
         WHERE other.restriction_id=r.restriction_id AND other.super_group_id<>r.super_group_id)
        """,
        id)) throw new SuperGroupIsUsedException(SuperGroupUsage.ONLY_CLIENT_RESTRICTION);
    try {
      db.update(
          """
          WITH removed AS (DELETE FROM g_super_group WHERE super_group_id=? RETURNING description)
          DELETE FROM g_text WHERE text_id IN (SELECT description FROM removed)
          """,
          id);
    } catch (DataIntegrityViolationException e) {
      if (violates(e, "g_group_super_group_id_fkey"))
        throw new SuperGroupIsUsedException(SuperGroupUsage.GROUPS);
      if (violates(e, "g_client_authority_super_group_super_group_id_fkey"))
        throw new SuperGroupIsUsedException(SuperGroupUsage.CLIENT_AUTHORITIES);
      throw e;
    }
  }

  @Override
  public List<SuperGroup> getAll() {
    return db.query(SELECT, SuperGroupRepositoryAdapter::read);
  }

  @Override
  public List<SuperGroup> getAllByType(SuperGroupType type) {
    if (!exists(db, "SELECT 1 FROM g_super_group_type WHERE super_group_type_name=?", type.value()))
      throw new TypeNotFoundRuntimeException();
    return db.query(
        SELECT + " WHERE s.super_group_type_name=?",
        SuperGroupRepositoryAdapter::read,
        type.value());
  }

  @Override
  public Optional<SuperGroup> get(SuperGroupId id) {
    return one(
        db, SELECT + " WHERE s.super_group_id=?", SuperGroupRepositoryAdapter::read, id.value());
  }
}
