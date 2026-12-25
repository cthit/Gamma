package it.chalmers.gamma.adapter.secondary.jdbc;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.postgresql.PostgreSQLContainer;

class ApiKeyMigrationTest {
  @Test
  void onlyUnownedClientKeysAndUnselectedFlagsAreRemovedOnUpgrade() {
    try (var postgres = new PostgreSQLContainer("postgres:16")) {
      postgres.start();
      var source =
          new DriverManagerDataSource(
              postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
      Flyway.configure().dataSource(source).target("20").load().migrate();
      var db = new JdbcTemplate(source);
      var orphan = insertKey(db, "CLIENT");
      var owned = insertKey(db, "CLIENT");
      var sync = insertKey(db, "ACCOUNT_SCAFFOLD");
      db.update(
          """
          INSERT INTO g_client (client_uid,client_id,client_secret,redirect_uri,pretty_name,created_at,description,official)
          VALUES (?,'official','{bcrypt}$dummy','https://example.org','Official',now(),?,true)
          """,
          owned,
          owned);
      db.update(
          "INSERT INTO g_client_api_key (client_uid,api_key_id,created_at) VALUES (?,?,now())",
          owned,
          owned);
      db.update("INSERT INTO g_super_group_type VALUES ('committee',now()),('board',now())");
      db.update(
          "INSERT INTO g_api_key_settings (api_key_id,settings_id,created_at,updated_at) VALUES (?,?,now(),now())",
          sync,
          sync);
      db.update(
          "INSERT INTO g_api_key_to_super_group_type (settings_id,super_group_type_name,created_at) VALUES (?,'board',now())",
          sync);
      db.update(
          """
          INSERT INTO g_api_key_account_scaffold_requires_managed (settings_id,super_group_type_name,created_at)
          VALUES (?,'committee',now()),(?,'board',now())
          """,
          sync,
          sync);

      Flyway.configure().dataSource(source).group(true).load().migrate();
      assertEquals(
          List.of(sync, owned),
          db.queryForList("SELECT api_key_id FROM g_api_key ORDER BY key_type", UUID.class));
      assertEquals(
          0,
          db.queryForObject("SELECT count(*) FROM g_text WHERE text_id=?", Integer.class, orphan));
      assertEquals(
          List.of("board"),
          db.queryForList(
              "SELECT super_group_type_name FROM g_api_key_account_scaffold_requires_managed",
              String.class));

      db.update("DELETE FROM g_api_key WHERE api_key_id=?", owned);
      assertEquals(
          1,
          db.queryForObject(
              "SELECT count(*) FROM g_client WHERE description=?", Integer.class, owned));
      db.update("DELETE FROM g_client WHERE client_uid=?", owned);
      assertEquals(List.of(sync), db.queryForList("SELECT text_id FROM g_text", UUID.class));
    }
  }

  private static UUID insertKey(JdbcTemplate db, String type) {
    var id = UUID.randomUUID();
    db.update("INSERT INTO g_text(text_id,sv,en) VALUES (?,'','')", id);
    db.update(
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
