package it.chalmers.gamma.adapter.secondary.jdbc.user.gdpr;

import static it.chalmers.gamma.adapter.secondary.jdbc.JdbcRows.*;

import it.chalmers.gamma.app.user.domain.UserId;
import it.chalmers.gamma.app.user.gdpr.GdprTrainedRepository;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
@Transactional
public class GdprTrainedRepositoryAdapter implements GdprTrainedRepository {
  private final JdbcTemplate db;

  public GdprTrainedRepositoryAdapter(JdbcTemplate db) {
    this.db = db;
  }

  @Override
  public void setGdprTrainedStatus(UserId id, boolean trained) {
    if (trained)
      db.update(
          "INSERT INTO g_gdpr_trained(user_id,created_at) VALUES(?,now()) ON CONFLICT DO NOTHING",
          id.value());
    else db.update("DELETE FROM g_gdpr_trained WHERE user_id=?", id.value());
  }

  @Override
  public List<UserId> getAll() {
    return db.query("SELECT user_id FROM g_gdpr_trained", (r, n) -> new UserId(uuid(r, "user_id")));
  }

  @Override
  public void lockChanges() {
    db.execute("SELECT pg_advisory_xact_lock(7102464)");
  }

  @Override
  public boolean getGdprTrainedStatus(UserId id) {
    return exists(db, "SELECT 1 FROM g_gdpr_trained WHERE user_id=?", id.value());
  }
}
