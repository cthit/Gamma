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

/**
 * The links that let someone who can't sign in choose a new way to do it. An account has at most
 * one, and only the hash of its token is stored.
 *
 * <p>A link also dies when the account is locked or its sessions are revoked, as the session
 * generation of the account then moves on.
 */
@Repository
public class PasswordResets {
  public static final Duration VALIDITY = Duration.ofMinutes(15);

  public enum Purpose {
    /** Asked for with "Forgot password", and mailed. */
    EMAIL,
    /** Made by an administrator, who hands it over. */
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

  /** The token of a new link, which replaces an earlier one. The account must not be locked. */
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

  /** Whose link it is, if it is valid. */
  public Optional<UserId> owner(String token, Purpose purpose) {
    return this.db.find(
        "SELECT user_id FROM g_password_reset WHERE token=? AND admin_recovery=? AND " + VALID,
        row -> new UserId(row.uuid("user_id")),
        Tokens.hash(token),
        purpose == Purpose.ADMIN_RECOVERY,
        VALIDITY.toSeconds());
  }

  /** Uses the link up. False if it is no longer valid. */
  public boolean use(String token, Purpose purpose) {
    return this.db.update(
            "DELETE FROM g_password_reset WHERE token=? AND admin_recovery=? AND " + VALID,
            Tokens.hash(token),
            purpose == Purpose.ADMIN_RECOVERY,
            VALIDITY.toSeconds())
        == 1;
  }

  /** Takes back a mailed link. A link from an administrator stays. */
  void withdraw(UserId user) {
    this.db.update("DELETE FROM g_password_reset WHERE user_id=? AND NOT admin_recovery", user);
  }

  /** The number of links that were removed. */
  public int removeExpired() {
    return this.db.update(
        "DELETE FROM g_password_reset WHERE NOT (" + VALID + ")", VALIDITY.toSeconds());
  }
}
