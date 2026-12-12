package it.chalmers.gamma.adapter.secondary.jdbc.user;

import static it.chalmers.gamma.adapter.secondary.jdbc.JdbcRows.*;

import it.chalmers.gamma.app.mail.domain.MailPurpose.Challenge;
import it.chalmers.gamma.app.mail.domain.MailPurpose.Flow;
import it.chalmers.gamma.app.mail.domain.MailService;
import it.chalmers.gamma.app.user.activation.domain.UserActivation;
import it.chalmers.gamma.app.user.activation.domain.UserActivationRepository;
import it.chalmers.gamma.app.user.activation.domain.UserActivationToken;
import it.chalmers.gamma.app.user.domain.Cid;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
@Transactional
public class UserActivationRepositoryAdapter implements UserActivationRepository {
  private final JdbcTemplate db;
  private final MailService mail;

  public UserActivationRepositoryAdapter(JdbcTemplate db, MailService mail) {
    this.db = db;
    this.mail = mail;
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
  public boolean isTokenValid(UserActivationToken token) {
    return expiresAt(token).filter(expiry -> expiry.isAfter(Instant.now())).isPresent();
  }

  @Override
  public Optional<Instant> expiresAt(UserActivationToken token) {
    return one(
        db,
        "SELECT created_at FROM g_user_activation WHERE token=?",
        (r, n) -> instant(r, "created_at").plus(UserActivation.LIFETIME),
        token.hashed());
  }

  @Override
  public Cid useToken(UserActivationToken token) {
    return one(
            db,
            "DELETE FROM g_user_activation WHERE token=? AND created_at>? RETURNING cid",
            (r, n) -> new Cid(r.getString(1)),
            token.hashed(),
            timestamp(Instant.now().minus(UserActivation.LIFETIME)))
        .orElseThrow(TokenNotActivatedRuntimeException::new);
  }

  @Override
  public void removeActivation(Cid cid) {
    db.update("DELETE FROM g_user_activation WHERE cid=?", cid.value());
    mail.cancelChallenge(new Challenge(Flow.ACTIVATION, cid.value()));
  }

  @Override
  public int removeInvalidActivationCodes() {
    return db.update(
        "DELETE FROM g_user_activation WHERE created_at<=?",
        timestamp(Instant.now().minus(UserActivation.LIFETIME)));
  }
}
