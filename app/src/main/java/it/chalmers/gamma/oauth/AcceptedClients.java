package it.chalmers.gamma.oauth;

import it.chalmers.gamma.access.Caller;
import it.chalmers.gamma.access.ClientUid;
import it.chalmers.gamma.clients.Approvals;
import it.chalmers.gamma.deletion.DeletionRequests;
import it.chalmers.gamma.people.People;
import it.chalmers.gamma.platform.db.Db;
import it.chalmers.gamma.platform.db.Row;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class AcceptedClients {

  record Listed(UUID clientUid, String name, String description, boolean approved) {
    private static Listed read(Row row) {
      return new Listed(
          row.uuid("client_uid"),
          row.text("pretty_name"),
          row.text("description"),
          row.is("approved"));
    }
  }

  private final Db db;
  private final People people;
  private final DeletionRequests deletionRequests;
  private final Approvals approvals;
  private final Grants grants;

  AcceptedClients(
      Db db, People people, DeletionRequests deletionRequests, Approvals approvals, Grants grants) {
    this.db = db;
    this.people = people;
    this.deletionRequests = deletionRequests;
    this.approvals = approvals;
    this.grants = grants;
  }

  List<Listed> list() {
    return this.db.list(
        """
        SELECT c.client_uid,c.pretty_name,c.description,a.approved
        FROM g_consent_contact a JOIN g_client_summary c USING(client_uid)
        WHERE a.user_id=?
        """,
        Listed::read,
        Caller.me());
  }

  @Transactional
  public void retract(ClientUid client) {
    var me = Caller.me();
    this.people.lock(me);
    this.deletionRequests.recordBeforeApprovalRemoval(me, client);
    this.approvals.remove(me, client);
    this.grants.revoke(me, client);
  }

  void dismissReminder(ClientUid client) {
    this.approvals.dismissReminder(Caller.me(), client);
  }
}
