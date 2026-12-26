package it.chalmers.gamma.clients;

import it.chalmers.gamma.testing.Given;
import it.chalmers.gamma.testing.Person;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;

/** The authorities of one client in the database, with members that its owner may not see. */
record StoredAuthorities(JdbcTemplate db, Given.Client client) {

  StoredAuthorities add(String name) {
    this.db.update(
        "INSERT INTO g_client_authority(client_uid,authority_name,created_at) VALUES(?,?,now())",
        this.client.uuid(),
        name);
    return this;
  }

  StoredAuthorities add(String name, Person... people) {
    add(name);
    for (Person person : people) give(name, person);
    return this;
  }

  StoredAuthorities give(String name, Person person) {
    this.db.update(
        "INSERT INTO g_client_authority_user(client_uid,authority_name,user_id,created_at) VALUES(?,?,?,now())",
        this.client.uuid(),
        name,
        person.uuid());
    return this;
  }

  StoredAuthorities giveSuperGroup(String name, UUID superGroup) {
    this.db.update(
        "INSERT INTO g_client_authority_super_group(client_uid,authority_name,super_group_id,created_at) VALUES(?,?,?,now())",
        this.client.uuid(),
        name,
        superGroup);
    return this;
  }

  StoredAuthorities givePost(String name, UUID superGroup, UUID post) {
    this.db.update(
        """
        INSERT INTO g_client_authority_super_group_post(client_uid,authority_name,super_group_id,post_id,created_at)
        VALUES(?,?,?,?,now())
        """,
        this.client.uuid(),
        name,
        superGroup,
        post);
    return this;
  }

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
