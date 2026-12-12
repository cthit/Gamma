package it.chalmers.gamma.adapter.secondary.jdbc.supergroup;

import static it.chalmers.gamma.adapter.secondary.jdbc.JdbcRows.*;

import it.chalmers.gamma.app.supergroup.domain.SuperGroupType;
import it.chalmers.gamma.app.supergroup.domain.SuperGroupTypeRepository;
import java.util.List;
import org.postgresql.util.PSQLException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
@Transactional
public class SuperGroupTypeRepositoryAdapter implements SuperGroupTypeRepository {
  private final JdbcTemplate db;

  public SuperGroupTypeRepositoryAdapter(JdbcTemplate db) {
    this.db = db;
  }

  @Override
  public void add(SuperGroupType type) throws SuperGroupTypeAlreadyExistsException {
    if (db.update(
            "INSERT INTO g_super_group_type(super_group_type_name,created_at) VALUES(?,now()) ON CONFLICT DO NOTHING",
            type.value())
        == 0) throw new SuperGroupTypeAlreadyExistsException(type.value());
  }

  @Override
  @Transactional(rollbackFor = SuperGroupTypeHasUsagesException.class)
  public void delete(SuperGroupType groupType)
      throws SuperGroupTypeNotFoundException, SuperGroupTypeHasUsagesException {
    String type = groupType.value();
    if (!exists(db, "SELECT 1 FROM g_super_group_type WHERE super_group_type_name=?", type))
      throw new SuperGroupTypeNotFoundException();
    if (exists(db, "SELECT 1 FROM g_super_group WHERE super_group_type_name=?", type))
      throw new SuperGroupTypeHasUsagesException(SuperGroupTypeUsage.SUPER_GROUPS);
    if (exists(
        db,
        """
        SELECT 1 FROM g_api_key_to_super_group_type WHERE super_group_type_name=?
        UNION ALL SELECT 1 FROM g_api_key_account_scaffold_requires_managed WHERE super_group_type_name=?
        """,
        type,
        type)) throw new SuperGroupTypeHasUsagesException(SuperGroupTypeUsage.API_KEYS);
    try {
      db.update("DELETE FROM g_super_group_type WHERE super_group_type_name=?", type);
    } catch (DataIntegrityViolationException e) {
      if (violates(e, "g_super_group_super_group_type_name_fkey"))
        throw new SuperGroupTypeHasUsagesException(SuperGroupTypeUsage.SUPER_GROUPS);
      if (e.getMostSpecificCause() instanceof PSQLException pg && "23503".equals(pg.getSQLState()))
        throw new SuperGroupTypeHasUsagesException(SuperGroupTypeUsage.API_KEYS);
      throw e;
    }
  }

  @Override
  public List<SuperGroupType> getAll() {
    return db.query(
        "SELECT super_group_type_name FROM g_super_group_type",
        (r, n) -> new SuperGroupType(r.getString(1)));
  }
}
