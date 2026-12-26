package it.chalmers.gamma.clients;

import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.testing.Servers;
import java.util.List;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

/** What starting this version does to the api keys in a database of version 20. */
class ApiKeyUpgradeTest {

  private JdbcTemplate db;

  @BeforeEach
  void aDatabaseOfVersion20() {
    this.db = Servers.emptyDatabase();
    Flyway.configure().dataSource(this.db.getDataSource()).target("20").load().migrate();
  }

  @Test
  void aClientKeyThatNoClientUsesIsRemovedWithItsDescription() {
    var unused = key("CLIENT");
    var info = key("INFO");

    upgrade();

    assertThat(ids("SELECT api_key_id FROM g_api_key")).containsExactly(info);
    assertThat(ids("SELECT text_id FROM g_text")).containsExactly(info).doesNotContain(unused);
  }

  @Test
  void theKeyOfAClientStaysAndSharesItsDescriptionUntilBothAreGone() {
    var owned = key("CLIENT");
    this.db.update(
        """
        INSERT INTO g_client (client_uid,client_id,client_secret,redirect_uri,pretty_name,created_at,description,official)
        VALUES (?,'official','{bcrypt}$dummy','https://example.org','Official',now(),?,true)
        """,
        owned,
        owned);
    this.db.update(
        "INSERT INTO g_client_api_key (client_uid,api_key_id,created_at) VALUES (?,?,now())",
        owned,
        owned);

    upgrade();
    assertThat(ids("SELECT api_key_id FROM g_api_key")).containsExactly(owned);

    this.db.update("DELETE FROM g_api_key");
    assertThat(ids("SELECT description FROM g_client")).containsExactly(owned);
    this.db.update("DELETE FROM g_client");
    assertThat(ids("SELECT text_id FROM g_text")).isEmpty();
  }

  @Test
  void aTypeIsManagedOnlyWhenTheKeyReadsIt() {
    var scaffold = key("ACCOUNT_SCAFFOLD");
    this.db.update("INSERT INTO g_super_group_type VALUES ('committee',now()),('board',now())");
    this.db.update(
        "INSERT INTO g_api_key_settings (api_key_id,settings_id,created_at,updated_at) VALUES (?,?,now(),now())",
        scaffold,
        scaffold);
    this.db.update(
        "INSERT INTO g_api_key_to_super_group_type (settings_id,super_group_type_name,created_at) VALUES (?,'board',now())",
        scaffold);
    this.db.update(
        """
        INSERT INTO g_api_key_account_scaffold_requires_managed (settings_id,super_group_type_name,created_at)
        VALUES (?,'committee',now()),(?,'board',now())
        """,
        scaffold,
        scaffold);

    upgrade();

    assertThat(
            this.db.queryForList(
                "SELECT super_group_type_name FROM g_api_key_account_scaffold_requires_managed",
                String.class))
        .containsExactly("board");
  }

  private void upgrade() {
    Flyway.configure().dataSource(this.db.getDataSource()).group(true).load().migrate();
  }

  private List<UUID> ids(String sql) {
    return this.db.queryForList(sql, UUID.class);
  }

  private UUID key(String type) {
    var id = UUID.randomUUID();
    this.db.update("INSERT INTO g_text(text_id,sv,en) VALUES (?,'','')", id);
    this.db.update(
        """
        INSERT INTO g_api_key (api_key_id,pretty_name,token,key_type,created_at,updated_at,description)
        VALUES (?,'Test','{bcrypt}$test',?,now(),now(),?)
        """,
        id,
        type,
        id);
    return id;
  }
}
