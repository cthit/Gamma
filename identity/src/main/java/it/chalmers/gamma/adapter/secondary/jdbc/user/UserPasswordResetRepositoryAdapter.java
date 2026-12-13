package it.chalmers.gamma.adapter.secondary.jdbc.user;

import static it.chalmers.gamma.adapter.secondary.jdbc.JdbcRows.*;

import it.chalmers.gamma.app.common.Email;
import it.chalmers.gamma.app.user.domain.UserId;
import it.chalmers.gamma.app.user.passwordreset.domain.PasswordResetRepository;
import it.chalmers.gamma.app.user.passwordreset.domain.PasswordResetToken;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
@Transactional
public class UserPasswordResetRepositoryAdapter implements PasswordResetRepository {
  private final JdbcTemplate db;

  public UserPasswordResetRepositoryAdapter(JdbcTemplate db) {
    this.db = db;
  }

  private static final String VALID =
      """
      created_at > statement_timestamp() - ? * INTERVAL '1 second'
      AND EXISTS (SELECT 1 FROM g_user u WHERE u.user_id=g_password_reset.user_id AND NOT u.locked
          AND u.session_generation=g_password_reset.session_generation)
      """;

  @Override
  public Optional<Recipient> recipient(UserId id) {
    return one(
        db,
        """
        SELECT u.email, u.locked,
            EXISTS (SELECT 1 FROM g_admin_user a WHERE a.user_id=u.user_id) AS admin,
            u.email_recovery AND NOT u.email_recovery_requires_verification AS email_recovery
        FROM g_user u WHERE user_id=?
        """,
        (r, n) ->
            new Recipient(
                new Email(r.getString("email")),
                r.getBoolean("locked"),
                r.getBoolean("admin"),
                r.getBoolean("email_recovery")),
        id.value());
  }

  @Override
  public void issue(UserId user, PasswordResetToken token, Purpose purpose) {
    int inserted =
        db.update(
            """
            INSERT INTO g_password_reset(user_id,token,admin_recovery,created_at,session_generation)
            SELECT user_id,?,?,clock_timestamp(),session_generation FROM g_user WHERE user_id=? AND NOT locked FOR UPDATE
            ON CONFLICT(user_id) DO UPDATE SET token=excluded.token,admin_recovery=excluded.admin_recovery,
                created_at=excluded.created_at,session_generation=excluded.session_generation
            """,
            token.hashed(),
            purpose == Purpose.ADMIN_RECOVERY,
            user.value());
    if (inserted != 1) throw new TokenNotFoundRuntimeException();
  }

  private Optional<UserId> owner(PasswordResetToken token, boolean admin, boolean consume) {
    String where = " FROM g_password_reset WHERE token=? AND admin_recovery=? AND " + VALID;
    return one(
        db,
        consume ? "DELETE" + where + " RETURNING user_id" : "SELECT user_id" + where,
        (r, n) -> new UserId(uuid(r, "user_id")),
        token.hashed(),
        admin,
        PasswordResetToken.LIFETIME.toSeconds());
  }

  @Override
  public Optional<UserId> getUserOfValidAdminRecoveryToken(PasswordResetToken token) {
    return owner(token, true, false);
  }

  @Override
  public Optional<UserId> getUserOfValidToken(PasswordResetToken token) {
    return owner(token, false, false);
  }

  @Override
  public UserId useAdminRecoveryToken(PasswordResetToken token) {
    return owner(token, true, true).orElseThrow(TokenNotFoundRuntimeException::new);
  }

  @Override
  public UserId useToken(PasswordResetToken token) {
    return owner(token, false, true).orElseThrow(TokenNotFoundRuntimeException::new);
  }

  @Override
  public void withdraw(UserId user) {
    db.update("DELETE FROM g_password_reset WHERE user_id=? AND NOT admin_recovery", user.value());
  }

  @Override
  public int removeInvalidPasswordResetTokens() {
    return db.update(
        "DELETE FROM g_password_reset WHERE NOT (" + VALID + ")",
        PasswordResetToken.LIFETIME.toSeconds());
  }
}
