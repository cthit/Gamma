package it.chalmers.gamma.adapter.secondary.jdbc.user;

import static it.chalmers.gamma.adapter.secondary.jdbc.JdbcRows.*;

import it.chalmers.gamma.app.user.domain.CredentialRepository;
import it.chalmers.gamma.app.user.domain.RecoverySettings;
import it.chalmers.gamma.app.user.domain.SessionStart;
import it.chalmers.gamma.app.user.domain.SessionState;
import it.chalmers.gamma.app.user.domain.UnencryptedPassword;
import it.chalmers.gamma.app.user.domain.UserId;
import it.chalmers.gamma.app.user.domain.UserRepository.UserNotFoundException;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
@Transactional
public class JdbcAccountSecurity implements CredentialRepository, RecoverySettings {
  private final JdbcTemplate db;
  private final PasswordEncoder passwords;

  public JdbcAccountSecurity(JdbcTemplate db, PasswordEncoder passwords) {
    this.db = db;
    this.passwords = passwords;
  }

  @Override
  public void lockForUpdate(UserId id) {
    lock(id);
  }

  private boolean lock(UserId id) {
    return one(
            db,
            "SELECT user_id FROM g_user WHERE user_id=? FOR UPDATE",
            (r, n) -> uuid(r, "user_id"),
            id.value())
        .isPresent();
  }

  @Override
  public void lockSignInMethods(UserId id) {
    if (!lock(id)) throw new UserNotFoundException();
  }

  private Optional<String> password(UserId id) {
    return one(
            db,
            "SELECT password FROM g_user WHERE user_id=?",
            (r, n) -> Optional.ofNullable(r.getString(1)),
            id.value())
        .orElseThrow(UserNotFoundException::new);
  }

  @Override
  public boolean checkPassword(UserId id, String candidate) {
    return password(id).filter(hash -> passwords.matches(candidate, hash)).isPresent();
  }

  @Override
  public boolean hasPassword(UserId id) {
    return password(id).isPresent();
  }

  private void change(UserId id, String assignment, Object value) {
    if (db.update(
            "UPDATE g_user SET "
                + assignment
                + ",version=coalesce(version, 0)+1,updated_at=clock_timestamp() WHERE user_id=?",
            value,
            id.value())
        == 0) throw new UserNotFoundException();
  }

  @Override
  public void setPassword(UserId id, UnencryptedPassword password) {
    change(id, "password=?", passwords.encode(password.value()));
  }

  @Override
  public void removePassword(UserId id) {
    change(id, "password=?", null);
  }

  private boolean flag(UserId id, String expression) {
    return one(
            db,
            "SELECT " + expression + " FROM g_user WHERE user_id=?",
            (r, n) -> r.getBoolean(1),
            id.value())
        .orElseThrow(UserNotFoundException::new);
  }

  @Override
  public boolean isLocked(UserId id) {
    return flag(id, "locked");
  }

  @Override
  public SessionState sessions(UserId id) {
    return one(
            db,
            "SELECT session_generation,sessions_revoked_at FROM g_user WHERE user_id=?",
            (r, n) ->
                new SessionState(
                    r.getLong("session_generation"), instant(r, "sessions_revoked_at")),
            id.value())
        .orElseThrow(UserNotFoundException::new);
  }

  @Override
  public SessionStart revokeSessions(UserId id) {
    return revoke(id, false);
  }

  @Override
  public boolean isEmailRecoveryEnabled(UserId id) {
    return flag(id, "email_recovery AND NOT email_recovery_requires_verification");
  }

  @Override
  public void setEmailRecoveryEnabled(UserId id, boolean enabled) {
    change(id, "email_recovery=?", enabled);
  }

  @Override
  public boolean emailRecoveryRequiresVerification(UserId id) {
    return flag(id, "email_recovery_requires_verification");
  }

  @Override
  public void requireEmailRecoveryVerification(UserId id) {
    change(id, "email_recovery_requires_verification=?", true);
  }

  @Override
  public void confirmRecoveryEmail(UserId id) {
    change(id, "email_recovery_requires_verification=?", false);
  }

  private SessionStart revoke(UserId id, boolean lock) {
    return one(
            db,
            """
            UPDATE g_user SET locked=locked OR ?,sessions_revoked_at=clock_timestamp(),
                version=coalesce(version,0)+1,updated_at=clock_timestamp()
            WHERE user_id=? RETURNING session_generation,clock_timestamp() AS started_at
            """,
            (r, n) ->
                new SessionStart(id, instant(r, "started_at"), r.getLong("session_generation")),
            lock,
            id.value())
        .orElseThrow(UserNotFoundException::new);
  }

  @Override
  public void setLocked(UserId id, boolean locked) {
    if (locked) {
      revoke(id, true);
    } else change(id, "locked=?", false);
  }
}
