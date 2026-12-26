package it.chalmers.gamma.signin;

import it.chalmers.gamma.access.UserId;
import it.chalmers.gamma.platform.db.Db;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Repository;

/**
 * Whose passkeys there are.
 *
 * <p>Spring Security owns the two tables. In {@code user_entities} a user has a random id, which
 * their devices know them by, and {@code name} is their id in Gamma.
 */
@Repository
public class Passkeys {

  record Owner(UserId user, String idOnDevices, long generation) {}

  private final Db db;

  Passkeys(Db db) {
    this.db = db;
  }

  public List<Passkey> of(UserId user) {
    return this.db.list(
        """
        SELECT c.credential_id, c.label, c.created, c.last_used
        FROM user_entities e JOIN user_credentials c ON c.user_entity_user_id = e.id
        WHERE e.name = ? ORDER BY c.created NULLS FIRST, c.credential_id
        """,
        Passkey::read,
        name(user));
  }

  /** Empty also if the account of the owner is locked. */
  Optional<Owner> owner(String credentialId) {
    return this.db.find(
        """
        SELECT u.user_id, e.id, u.session_generation
        FROM user_credentials c
        JOIN user_entities e ON e.id = c.user_entity_user_id
        JOIN g_user u ON u.user_id = e.name::uuid
        WHERE c.credential_id = ? AND NOT u.locked
        """,
        row ->
            new Owner(
                new UserId(row.uuid("user_id")), row.text("id"), row.big("session_generation")),
        credentialId);
  }

  public boolean remove(UserId user, String credentialId) {
    return this.db.update(
            """
            DELETE FROM user_credentials c USING user_entities e
            WHERE e.id = c.user_entity_user_id AND e.name = ? AND c.credential_id = ?
            """,
            name(user),
            credentialId)
        == 1;
  }

  public void removeAll(UserId user) {
    this.db.update("DELETE FROM user_entities WHERE name = ?", name(user));
  }

  private static String name(UserId user) {
    return user.value().toString();
  }
}
