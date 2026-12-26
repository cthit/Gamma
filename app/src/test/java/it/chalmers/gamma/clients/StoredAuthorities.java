package it.chalmers.gamma.clients;

import it.chalmers.gamma.testing.Given;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;

/** The authorities of one client in the database, also what its owner may not see. */
record StoredAuthorities(JdbcTemplate db, Given.Client client) {

  List<String> names() {
    return this.db.queryForList(
        "SELECT authority_name FROM g_client_authority WHERE client_uid=? ORDER BY 1",
        String.class,
        this.client.uuid());
  }

  /** The cids of the people who were given the authority themselves, also of locked accounts. */
  List<String> people(String name) {
    return this.db.queryForList(
        """
        SELECT cid FROM g_client_authority_user JOIN g_user USING(user_id)
        WHERE client_uid=? AND authority_name=? ORDER BY cid
        """,
        String.class,
        this.client.uuid(),
        name);
  }
}
