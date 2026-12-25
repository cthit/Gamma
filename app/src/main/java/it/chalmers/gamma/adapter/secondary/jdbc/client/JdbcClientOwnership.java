package it.chalmers.gamma.adapter.secondary.jdbc.client;

import static it.chalmers.gamma.adapter.secondary.jdbc.JdbcRows.exists;

import it.chalmers.gamma.app.apikey.domain.ApiKeyId;
import it.chalmers.gamma.app.authentication.ClientOwnership;
import it.chalmers.gamma.app.client.domain.ClientUid;
import it.chalmers.gamma.app.user.domain.UserId;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class JdbcClientOwnership implements ClientOwnership {
  private final JdbcTemplate db;

  public JdbcClientOwnership(JdbcTemplate db) {
    this.db = db;
  }

  @Override
  public boolean owns(UserId user, ClientUid client) {
    return exists(
        db,
        "SELECT 1 FROM g_client WHERE client_uid=? AND created_by=? AND NOT official",
        client.value(),
        user.value());
  }

  @Override
  public boolean ownsKey(UserId user, ApiKeyId key) {
    return exists(
        db,
        """
        SELECT 1 FROM g_client c
        JOIN g_client_api_key k USING (client_uid)
        WHERE k.api_key_id=? AND c.created_by=? AND NOT c.official
        """,
        key.value(),
        user.value());
  }

  @Override
  public boolean ownsAny(UserId user) {
    return exists(db, "SELECT 1 FROM g_client WHERE created_by=?", user.value());
  }
}
