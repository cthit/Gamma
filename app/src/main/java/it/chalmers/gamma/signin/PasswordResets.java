package it.chalmers.gamma.signin;

import static it.chalmers.gamma.platform.Tokens.CharacterTypes.LOWERCASE;
import static it.chalmers.gamma.platform.Tokens.CharacterTypes.NUMBERS;
import static it.chalmers.gamma.platform.Tokens.CharacterTypes.UPPERCASE;

import it.chalmers.gamma.access.UserId;
import it.chalmers.gamma.platform.Tokens;
import it.chalmers.gamma.platform.db.Db;
import java.time.Duration;
import java.util.Optional;
import org.springframework.stereotype.Repository;

@Repository
public class PasswordResets {
  public static final Duration VALIDITY = Duration.ofMinutes(15);

  public enum Purpose {
    EMAIL,
    ADMIN_RECOVERY
  }

  private static final String VALID =
      """
      created_at > statement_timestamp() - ? * INTERVAL '1 second'
      AND EXISTS (SELECT 1 FROM g_user u WHERE u.user_id=g_password_reset.user_id AND NOT u.locked
          AND u.session_generation=g_password_reset.session_generation)
      """;

  private final Db db;

  PasswordResets(Db db) {
    this.db = db;
  }

  public String issue(UserId user, Purpose purpose) {
    String token = Tokens.generate(72, UPPERCASE, NUMBERS, LOWERCASE);
    int inserted =
        this.db.update(
            """
            INSERT INTO g_password_reset(user_id,token,admin_recovery,created_at,session_generation)
            SELECT user_id,?,?,clock_timestamp(),session_generation
            FROM g_user WHERE user_id=? AND NOT locked FOR UPDATE
            ON CONFLICT(user_id) DO UPDATE SET token=excluded.token,
                admin_recovery=excluded.admin_recovery,created_at=excluded.created_at,
                session_generation=excluded.session_generation
            """,
            Tokens.hash(token),
            purpose == Purpose.ADMIN_RECOVERY,
            user);
    if (inserted != 1) throw new IllegalStateException("A locked account can't get a link");
    return token;
  }

  public Optional<UserId> owner(String token, Purpose purpose) {
    return this.db.find(
        "SELECT user_id FROM g_password_reset WHERE token=? AND admin_recovery=? AND " + VALID,
        row -> new UserId(row.uuid("user_id")),
        Tokens.hash(token),
        purpose == Purpose.ADMIN_RECOVERY,
        VALIDITY.toSeconds());
  }

  public boolean use(String token, Purpose purpose) {
    return this.db.update(
            "DELETE FROM g_password_reset WHERE token=? AND admin_recovery=? AND " + VALID,
            Tokens.hash(token),
            purpose == Purpose.ADMIN_RECOVERY,
            VALIDITY.toSeconds())
        == 1;
  }

  void withdraw(UserId user) {
    this.db.update("DELETE FROM g_password_reset WHERE user_id=? AND NOT admin_recovery", user);
  }

  public int removeExpired() {
    return this.db.update(
        """
        DELETE FROM g_password_reset WHERE user_id IN (
          SELECT user_id FROM g_password_reset
          WHERE NOT (%s)
          FOR UPDATE SKIP LOCKED
        )
        """
            .formatted(VALID),
        VALIDITY.toSeconds());
  }
}
