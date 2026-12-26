package it.chalmers.gamma.oauth;

import it.chalmers.gamma.access.Caller;
import it.chalmers.gamma.access.ClientUid;
import it.chalmers.gamma.deletion.DataDeletionRecorder;
import it.chalmers.gamma.people.People;
import it.chalmers.gamma.platform.db.Db;
import it.chalmers.gamma.platform.db.Row;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The clients that the person who is signed in approved, and how they take that back.
 *
 * <p>A client keeps what it already knows. An official one gets a request to delete it. The owner
 * of any other client has to be asked by the person, who is reminded of that until they dismiss it.
 */
@Service
public class AcceptedClients {

  /** Either approved, or a reminder to contact the owner. */
  record Accepted(UUID clientUid, String name, String description, boolean approved) {
    private static Accepted read(Row row) {
      return new Accepted(
          row.uuid("client_uid"),
          row.text("pretty_name"),
          row.text("description"),
          row.is("approved"));
    }
  }

  private final Db db;
  private final People people;
  private final DataDeletionRecorder dataDeletion;
  private final Grants grants;

  AcceptedClients(Db db, People people, DataDeletionRecorder dataDeletion, Grants grants) {
    this.db = db;
    this.people = people;
    this.dataDeletion = dataDeletion;
    this.grants = grants;
  }

  List<Accepted> list() {
    return this.db.list(
        """
        SELECT c.client_uid,c.pretty_name,c.description,a.approved
        FROM g_consent_contact a JOIN g_client_summary c USING(client_uid)
        WHERE a.user_id=?
        """,
        Accepted::read,
        Caller.me());
  }

  @Transactional
  public void retract(ClientUid client) {
    var me = Caller.me();
    this.people.lock(me);
    // Both look at the approval, so they come before it is deleted.
    this.dataDeletion.recordApprovalRevoked(me, client);
    this.db.update(
        """
        INSERT INTO g_withdrawn_client_contact(user_id,client_uid)
        SELECT a.user_id,a.client_uid
        FROM g_user_approval a JOIN g_client_summary c USING(client_uid)
        WHERE a.user_id=? AND a.client_uid=? AND NOT c.official
        ON CONFLICT DO NOTHING
        """,
        me,
        client);
    this.db.update("DELETE FROM g_user_approval WHERE user_id=? AND client_uid=?", me, client);
    this.grants.revoke(me, client);
  }

  void dismissReminder(ClientUid client) {
    this.db.update(
        "DELETE FROM g_withdrawn_client_contact WHERE user_id=? AND client_uid=?",
        Caller.me(),
        client);
  }
}
