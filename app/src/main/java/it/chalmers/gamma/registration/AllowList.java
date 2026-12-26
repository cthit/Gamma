package it.chalmers.gamma.registration;

import it.chalmers.gamma.people.Cid;
import it.chalmers.gamma.people.People;
import it.chalmers.gamma.platform.Refusal;
import it.chalmers.gamma.platform.db.Db;
import java.util.List;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

/** The cids that may create an account. A cid leaves the list when it has one. */
@Service
public class AllowList {
  record Allowed(String cid, boolean hasActivationCode) {}

  private final Db db;
  private final People people;

  AllowList(Db db, People people) {
    this.db = db;
    this.people = people;
  }

  List<Allowed> list() {
    return this.db.list(
        """
        SELECT l.cid,a.cid IS NOT NULL AS activated
        FROM g_allow_list l LEFT JOIN g_user_activation a ON a.cid=l.cid ORDER BY l.cid
        """,
        row -> new Allowed(row.text("cid"), row.is("activated")));
  }

  boolean has(Cid cid) {
    return this.db.exists("SELECT 1 FROM g_allow_list WHERE cid=?", cid);
  }

  void add(Cid cid) {
    if (this.people.findId(cid).isPresent()) {
      throw Refusal.field("cid", "The cid already has an account");
    }
    int added =
        this.db.update(
            "INSERT INTO g_allow_list(cid,created_at) VALUES(?,now()) ON CONFLICT DO NOTHING", cid);
    if (added == 0) throw Refusal.field("cid", "The cid is already allowed");
  }

  /** Does nothing if it is not on the list. */
  void remove(String cid) {
    try {
      this.db.update("DELETE FROM g_allow_list WHERE cid=?", cid);
    } catch (DataIntegrityViolationException e) {
      if (!Db.violates(e, "g_user_activation_cid_fkey")) throw e;
      throw Refusal.notPossible(
          "This cid has an activation code. Delete the code on the activation codes page first.");
    }
  }
}
