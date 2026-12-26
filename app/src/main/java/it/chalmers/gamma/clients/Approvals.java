package it.chalmers.gamma.clients;

import it.chalmers.gamma.access.Caller;
import it.chalmers.gamma.access.ClientUid;
import it.chalmers.gamma.access.UserId;
import it.chalmers.gamma.people.PublicProfile;
import it.chalmers.gamma.platform.db.Db;
import java.util.List;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Who has approved which client. Without an approval a client learns nothing about a person.
 *
 * <p>When someone takes back their approval of a client that another member owns, Gamma remembers
 * it, so that they are reminded to ask the owner to delete what the client knows about them.
 */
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

  /** The people who have approved the client. Only administrators see locked accounts. */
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

  /** Whoever approves a client again does not have to write to its owner any longer. */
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

  /** Leaves a reminder to write to the owner, unless the client is official. */
  @Transactional
  public void remove(UserId user, ClientUid client) {
    this.db.update(
        """
        INSERT INTO g_withdrawn_client_contact(user_id,client_uid)
        SELECT a.user_id,a.client_uid
        FROM g_user_approval a JOIN g_client c ON c.client_uid=a.client_uid
        WHERE a.user_id=? AND a.client_uid=? AND NOT c.official
        ON CONFLICT DO NOTHING
        """,
        user,
        client);
    this.db.update("DELETE FROM g_user_approval WHERE user_id=? AND client_uid=?", user, client);
  }

  public void dismissReminder(UserId user, ClientUid client) {
    this.db.update(
        "DELETE FROM g_withdrawn_client_contact WHERE user_id=? AND client_uid=?", user, client);
  }
}
