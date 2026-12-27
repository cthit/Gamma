package it.chalmers.gamma.clients;

import it.chalmers.gamma.access.Caller;
import it.chalmers.gamma.access.ClientUid;
import it.chalmers.gamma.access.UserId;
import it.chalmers.gamma.people.PublicProfile;
import it.chalmers.gamma.platform.db.Db;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class Approvals {
  private final Db db;

  Approvals(Db db) {
    this.db = db;
  }

  public boolean has(UserId user, ClientUid client) {
    return this.db.exists(
        "SELECT 1 FROM g_user_approval WHERE user_id=? AND client_uid=?", user, client);
  }

  List<PublicProfile> people(ClientUid client) {
    return this.db.list(
        "SELECT "
            + PublicProfile.COLUMNS
            + """
             FROM g_user_approval a JOIN g_public_profile u ON u.user_id=a.user_id
            WHERE a.client_uid=? AND\s
            """
            + PublicProfile.VISIBLE,
        PublicProfile::read,
        client,
        Caller.isAdmin());
  }

  @Transactional
  public void add(UserId user, ClientUid client) {
    this.db.update(
        """
        INSERT INTO g_user_approval(user_id,client_uid,created_at) VALUES(?,?,now())
        ON CONFLICT DO NOTHING
        """,
        user,
        client);
    dismissReminder(user, client);
  }

  @Transactional
  public void remove(UserId user, ClientUid client) {
    var official =
        this.db.find(
            "SELECT official FROM g_client WHERE client_uid=? FOR KEY SHARE",
            row -> row.is("official"),
            client);
    if (official.isEmpty()) return;
    int removed =
        this.db.update(
            "DELETE FROM g_user_approval WHERE user_id=? AND client_uid=?", user, client);
    if (removed > 0 && !official.get()) {
      this.db.update(
          "INSERT INTO g_withdrawn_client_contact(user_id,client_uid) VALUES(?,?) ON CONFLICT DO NOTHING",
          user,
          client);
    }
  }

  public void dismissReminder(UserId user, ClientUid client) {
    this.db.update(
        "DELETE FROM g_withdrawn_client_contact WHERE user_id=? AND client_uid=?", user, client);
  }
}
