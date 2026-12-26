package it.chalmers.gamma.signin;

import static it.chalmers.gamma.platform.Tokens.CharacterTypes.LOWERCASE;
import static it.chalmers.gamma.platform.Tokens.CharacterTypes.NUMBERS;
import static it.chalmers.gamma.platform.Tokens.CharacterTypes.UPPERCASE;

import it.chalmers.gamma.access.UserId;
import it.chalmers.gamma.platform.Email;
import it.chalmers.gamma.platform.Tokens;
import it.chalmers.gamma.platform.db.Db;
import java.time.Duration;
import java.util.Optional;
import org.springframework.stereotype.Repository;

/**
 * New addresses that wait for their owner to follow the link that was mailed there. An account has
 * at most one, and only the hash of the link's token is stored.
 */
@Repository
public class EmailChanges {
  public static final Duration VALIDITY = Duration.ofHours(1);

  private static final String VALID =
      "token_hash=? AND user_id=? AND created_at>statement_timestamp()-? * INTERVAL '1 second'";

  private final Db db;

  EmailChanges(Db db) {
    this.db = db;
  }

  /** The token of a new link, which replaces an earlier one. */
  public String create(UserId user, Email newEmail) {
    String token = Tokens.generate(72, UPPERCASE, NUMBERS, LOWERCASE);
    this.db.update(
        """
        INSERT INTO g_email_change(user_id,new_email,token_hash,created_at)
        VALUES(?,?,?,clock_timestamp())
        ON CONFLICT(user_id) DO UPDATE SET new_email=excluded.new_email,
            token_hash=excluded.token_hash,created_at=excluded.created_at
        """,
        user,
        newEmail,
        Tokens.hash(token));
    return token;
  }

  /** The new address, if the link is valid and belongs to this account. */
  public Optional<Email> find(String token, UserId user) {
    return newEmail("SELECT new_email FROM g_email_change WHERE " + VALID, token, user);
  }

  /** As {@link #find}, and uses the link up. */
  public Optional<Email> use(String token, UserId user) {
    return newEmail(
        "DELETE FROM g_email_change WHERE " + VALID + " RETURNING new_email", token, user);
  }

  private Optional<Email> newEmail(String sql, String token, UserId user) {
    return this.db.find(
        sql,
        row -> new Email(row.text("new_email")),
        Tokens.hash(token),
        user,
        VALIDITY.toSeconds());
  }

  void delete(UserId user) {
    this.db.update("DELETE FROM g_email_change WHERE user_id=?", user);
  }

  /** The number of links that were removed. */
  public int removeExpired() {
    return this.db.update(
        "DELETE FROM g_email_change WHERE created_at<=statement_timestamp()-? * INTERVAL '1 second'",
        VALIDITY.toSeconds());
  }
}
