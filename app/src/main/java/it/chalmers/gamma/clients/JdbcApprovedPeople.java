package it.chalmers.gamma.clients;


import it.chalmers.gamma.access.ClientUid;
import it.chalmers.gamma.people.DirectoryVisibility;
import it.chalmers.gamma.people.PublicProfile;
import it.chalmers.gamma.people.PublicProfileRows;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class JdbcApprovedPeople implements ApprovedPeople {
  private final JdbcTemplate db;

  public JdbcApprovedPeople(JdbcTemplate db) {
    this.db = db;
  }

  @Override
  public List<PublicProfile> forClient(ClientUid id, DirectoryVisibility visibility) {
    return db.query(
        """
        SELECT %s
        FROM g_user_approval ua
        JOIN g_public_profile u ON u.user_id=ua.user_id
        WHERE ua.client_uid=? AND %s
        """
            .formatted(PublicProfileRows.PERSON, PublicProfileRows.visible("u")),
        PublicProfileRows::profile,
        id.value(),
        visibility.includesLockedAccounts());
  }
}
