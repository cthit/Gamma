package it.chalmers.gamma.adapter.secondary.jdbc.user;

import static it.chalmers.gamma.adapter.secondary.jdbc.JdbcRows.*;

import it.chalmers.gamma.app.user.activation.domain.UserActivation;
import it.chalmers.gamma.app.user.activation.domain.UserActivationRepository;
import it.chalmers.gamma.app.user.activation.domain.UserActivationToken;
import it.chalmers.gamma.app.user.domain.Cid;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Repository
@Transactional
public class UserActivationRepositoryAdapter implements UserActivationRepository {
  private final JdbcTemplate db;

  public UserActivationRepositoryAdapter(JdbcTemplate db) {
    this.db = db;
  }

  @Override
  public Optional<UserActivationToken> createActivationToken(Cid cid) {
    var token = UserActivationToken.generate();
    int affected =
        db.update(
            """
            INSERT INTO g_user_activation(cid,token,created_at)
            SELECT cid,?,clock_timestamp() FROM g_allow_list WHERE cid=? FOR KEY SHARE
            ON CONFLICT(cid) DO UPDATE SET token=excluded.token,created_at=excluded.created_at
            """,
            token.hashed(),
            cid.value());
    return affected == 0 ? Optional.empty() : Optional.of(token);
  }

  @Override
  public List<UserActivation> getAll() {
    return db.query(
        "SELECT cid,created_at FROM g_user_activation",
        (r, n) -> new UserActivation(new Cid(r.getString(1)), instant(r, "created_at")));
  }

  @Override
  public Optional<Instant> validUntil(UserActivationToken token) {
    return one(
        db,
        """
        SELECT created_at FROM g_user_activation WHERE token=?
          AND created_at>statement_timestamp()-? * INTERVAL '1 second'
        """,
        (r, n) -> instant(r, "created_at").plus(UserActivation.LIFETIME),
        token.hashed(),
        UserActivation.LIFETIME.toSeconds());
  }

  @Override
  @Transactional(propagation = Propagation.MANDATORY)
  public Optional<Cid> hold(UserActivationToken token) {
    return one(
        db,
        """
        SELECT cid FROM g_user_activation WHERE token=?
          AND created_at>statement_timestamp()-? * INTERVAL '1 second' FOR SHARE
        """,
        (r, n) -> new Cid(r.getString(1)),
        token.hashed(),
        UserActivation.LIFETIME.toSeconds());
  }

  @Override
  public Optional<Cid> useToken(UserActivationToken token) {
    var cid =
        one(
            db,
            """
            SELECT l.cid FROM g_allow_list l JOIN g_user_activation a ON a.cid=l.cid
            WHERE a.token=? FOR UPDATE OF l
            """,
            (r, n) -> new Cid(r.getString(1)),
            token.hashed());
    return cid.filter(owner ->
        db.update(
                """
                DELETE FROM g_user_activation WHERE cid=? AND token=?
                  AND created_at>clock_timestamp()-? * INTERVAL '1 second'
                """,
                owner.value(),
                token.hashed(),
                UserActivation.LIFETIME.toSeconds())
            == 1);
  }

  @Override
  public void removeActivation(Cid cid) {
    db.update("DELETE FROM g_user_activation WHERE cid=?", cid.value());
  }

  @Override
  public int removeInvalidActivationCodes() {
    return db.update(
        "DELETE FROM g_user_activation WHERE created_at<=statement_timestamp()-? * INTERVAL '1 second'",
        UserActivation.LIFETIME.toSeconds());
  }
}
