package it.chalmers.gamma.adapter.secondary.jdbc.signin;

import static it.chalmers.gamma.adapter.secondary.jdbc.JdbcRows.*;

import it.chalmers.gamma.app.signin.domain.Totp;
import it.chalmers.gamma.app.signin.domain.TotpRepository;
import it.chalmers.gamma.app.signin.domain.TotpSecret;
import it.chalmers.gamma.app.user.domain.UserId;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
@Transactional
public class UserTotpRepositoryAdapter implements TotpRepository {
  private final JdbcTemplate db;
  private final TotpSecretCipher cipher;

  public UserTotpRepositoryAdapter(JdbcTemplate db, TotpSecretCipher cipher) {
    this.db = db;
    this.cipher = cipher;
  }

  @Override
  public Optional<Totp> get(UserId id) {
    return one(
        db,
        "SELECT secret,last_used_time_step FROM g_user_totp WHERE user_id=?",
        (r, n) ->
            new Totp(new TotpSecret(cipher.decrypt(id.value(), r.getString(1))), r.getLong(2)),
        id.value());
  }

  @Override
  public boolean isEnabled(UserId id) {
    return exists(db, "SELECT 1 FROM g_user_totp WHERE user_id=?", id.value());
  }

  @Override
  public void save(UserId id, TotpSecret secret, long step) {
    db.update(
        """
        INSERT INTO g_user_totp(user_id,secret,last_used_time_step,created_at) VALUES(?,?,?,clock_timestamp())
        ON CONFLICT(user_id) DO UPDATE SET secret=excluded.secret,last_used_time_step=excluded.last_used_time_step,created_at=excluded.created_at
        """,
        id.value(),
        cipher.encrypt(id.value(), secret.value()),
        step);
  }

  @Override
  public boolean useTimeStep(UserId id, TotpSecret secret, long step) {
    return one(
            db,
            "SELECT secret FROM g_user_totp WHERE user_id=?",
            (r, n) -> r.getString(1),
            id.value())
        .filter(encrypted -> cipher.decrypt(id.value(), encrypted).equals(secret.value()))
        .map(encrypted ->
            db.update(
                    "UPDATE g_user_totp SET last_used_time_step=? WHERE user_id=? AND secret=? AND last_used_time_step<?",
                    step,
                    id.value(),
                    encrypted,
                    step)
                == 1)
        .orElse(false);
  }

  @Override
  public void delete(UserId id) {
    db.update("DELETE FROM g_user_totp WHERE user_id=?", id.value());
  }
}
