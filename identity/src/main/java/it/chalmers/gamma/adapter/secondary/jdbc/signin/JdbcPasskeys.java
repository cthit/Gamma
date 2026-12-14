package it.chalmers.gamma.adapter.secondary.jdbc.signin;

import static it.chalmers.gamma.adapter.secondary.jdbc.JdbcRows.*;

import it.chalmers.gamma.app.signin.PasskeyOwners;
import it.chalmers.gamma.app.signin.domain.Passkey;
import it.chalmers.gamma.app.signin.domain.PasskeyRepository;
import it.chalmers.gamma.app.user.domain.UserId;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class JdbcPasskeys implements PasskeyRepository, PasskeyOwners {
  private final JdbcTemplate db;

  public JdbcPasskeys(JdbcTemplate db) {
    this.db = db;
  }

  @Override
  public Optional<Owner> activeOwner(String credentialId) {
    return one(
        db,
        """
        SELECT u.user_id, e.id, u.session_generation
        FROM user_credentials c JOIN user_entities e ON c.user_entity_user_id=e.id
        JOIN g_user u ON u.user_id=e.name::uuid
        WHERE c.credential_id=? AND NOT u.locked
        """,
        (row, n) ->
            new Owner(
                new UserId(uuid(row, "user_id")),
                row.getString("id"),
                row.getLong("session_generation")),
        credentialId);
  }

  static Passkey read(ResultSet row) throws SQLException {
    return new Passkey(
        row.getString("credential_id"),
        row.getString("label"),
        instant(row, "created"),
        instant(row, "last_used"));
  }

  @Override
  public List<Passkey> getAll(UserId user) {
    return db.query(
        """
        SELECT c.credential_id, c.label, c.created, c.last_used
        FROM user_entities e JOIN user_credentials c ON c.user_entity_user_id=e.id
        WHERE e.name=? ORDER BY c.created NULLS FIRST, c.credential_id
        """,
        (row, n) -> read(row),
        user.value().toString());
  }

  @Override
  public boolean hasAny(UserId user) {
    return exists(db, "SELECT 1 FROM g_passkey_holder WHERE name=?", user.value().toString());
  }

  @Override
  public boolean delete(UserId user, String credentialId) {
    return db.update(
            """
            DELETE FROM user_credentials c USING user_entities e
            WHERE c.user_entity_user_id=e.id AND e.name=? AND c.credential_id=?
            """,
            user.value().toString(),
            credentialId)
        == 1;
  }

  @Override
  public void deleteAll(UserId user) {
    db.update("DELETE FROM user_entities WHERE name=?", user.value().toString());
  }
}
