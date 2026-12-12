package it.chalmers.gamma.adapter.secondary.jdbc.allowlist;

import static it.chalmers.gamma.adapter.secondary.jdbc.JdbcRows.*;

import it.chalmers.gamma.app.user.allowlist.AllowListRepository;
import it.chalmers.gamma.app.user.domain.Cid;
import java.util.List;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
@Transactional
public class AllowListRepositoryAdapter implements AllowListRepository {
  private final JdbcTemplate db;

  public AllowListRepositoryAdapter(JdbcTemplate db) {
    this.db = db;
  }

  @Override
  public void allow(Cid cid) throws AlreadyAllowedException {
    if (db.update(
            "INSERT INTO g_allow_list(cid,created_at) VALUES(?,now()) ON CONFLICT DO NOTHING",
            cid.value())
        == 0) throw new AlreadyAllowedException();
  }

  @Override
  @Transactional(rollbackFor = HasActivationCodeException.class)
  public void remove(Cid cid) throws HasActivationCodeException {
    if (exists(db, "SELECT 1 FROM g_user_activation WHERE cid=?", cid.value()))
      throw new HasActivationCodeException();
    try {
      db.update("DELETE FROM g_allow_list WHERE cid=?", cid.value());
    } catch (DataIntegrityViolationException e) {
      if (violates(e, "g_user_activation_cid_fkey")) throw new HasActivationCodeException();
      throw e;
    }
  }

  @Override
  public boolean isAllowed(Cid cid) {
    return exists(db, "SELECT 1 FROM g_allow_list WHERE cid=?", cid.value());
  }

  @Override
  public List<Cid> getAllowList() {
    return db.query("SELECT cid FROM g_allow_list", (r, n) -> new Cid(r.getString(1)));
  }
}
