package it.chalmers.gamma.adapter.secondary.jdbc;

import static org.junit.jupiter.api.Assertions.*;

import it.chalmers.gamma.adapter.secondary.jdbc.apikey.ApiKeyRepositoryAdapter;
import it.chalmers.gamma.adapter.secondary.jdbc.client.ClientRepositoryAdapter;
import it.chalmers.gamma.adapter.secondary.jdbc.client.approvals.ClientApprovalsRepositoryAdapter;
import it.chalmers.gamma.adapter.secondary.jdbc.datadeletion.DataDeletionRequestRepositoryAdapter;
import it.chalmers.gamma.adapter.secondary.jdbc.datadeletion.JdbcDeletionClients;
import it.chalmers.gamma.adapter.secondary.jdbc.directory.JdbcDirectoryQueries;
import it.chalmers.gamma.adapter.secondary.jdbc.secret.MasterSecretConfig;
import it.chalmers.gamma.adapter.secondary.jdbc.signin.JdbcSignInRequirements;
import it.chalmers.gamma.adapter.secondary.jdbc.signin.TotpSecretCipher;
import it.chalmers.gamma.adapter.secondary.jdbc.signin.UserTotpRepositoryAdapter;
import it.chalmers.gamma.adapter.secondary.jdbc.user.UserPasswordResetRepositoryAdapter;
import it.chalmers.gamma.app.apikey.domain.ApiKeyId;
import it.chalmers.gamma.app.apikey.domain.ApiKeyScope;
import it.chalmers.gamma.app.client.domain.ClientUid;
import it.chalmers.gamma.app.client.domain.ClientUserOwner;
import it.chalmers.gamma.app.client.domain.Scope;
import it.chalmers.gamma.app.signin.domain.Totp;
import it.chalmers.gamma.app.signin.domain.TotpSecret;
import it.chalmers.gamma.app.supergroup.domain.SuperGroupId;
import it.chalmers.gamma.app.user.DirectoryVisibility;
import it.chalmers.gamma.app.user.ProfileVisibility;
import it.chalmers.gamma.app.user.domain.UserId;
import it.chalmers.gamma.app.user.passwordreset.domain.PasswordResetToken;
import it.chalmers.gamma.security.oauth2.GammaRegisteredClientRepository;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.FlywayException;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.testcontainers.postgresql.PostgreSQLContainer;

class PopulatedUpgradeTest {
  private static JdbcTemplate version18(PostgreSQLContainer postgres, String... fixtures) {
    postgres.start();
    var source =
        new DriverManagerDataSource(
            postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
    Flyway.configure().dataSource(source).target("18").load().migrate();
    var data = new ResourceDatabasePopulator();
    for (var fixture : fixtures) data.addScript(new ClassPathResource(fixture));
    data.execute(source);
    return new JdbcTemplate(source);
  }

  private static Flyway upgrade(JdbcTemplate db) {
    return Flyway.configure().dataSource(db.getDataSource()).group(true).load();
  }

  @Test
  void twentyYearsOfDirectoryRecordsSurviveUpgradeAndRestart() {
    try (var postgres = new PostgreSQLContainer("postgres:16")) {
      var db = version18(postgres, "fixtures/students.sql", "fixtures/directory-history.sql");
      assertEquals(10000, db.queryForObject("SELECT count(*) FROM g_user", Integer.class));
      assertEquals(2000, db.queryForObject("SELECT count(*) FROM g_group", Integer.class));
      assertEquals(24000, db.queryForObject("SELECT count(*) FROM g_membership", Integer.class));
      var before = directoryContents(db);
      var upgrade = upgrade(db);
      assertTrue(upgrade.migrate().migrationsExecuted > 0);
      upgrade.validate();
      assertEquals(0, upgrade.migrate().migrationsExecuted);
      assertEquals(before, directoryContents(db));
      assertEquals(
          0,
          db.queryForObject(
              "SELECT count(*) FROM g_super_group WHERE alumni_of IS NOT NULL OR dismissed_alumni_of IS NOT NULL",
              Integer.class));
      assertEquals(
          10000,
          db.queryForObject(
              "SELECT count(*) FROM g_user WHERE session_generation=0", Integer.class));
      assertEquals(
          24000, db.queryForObject("SELECT count(*) FROM g_directory_assignment", Integer.class));
    }
  }

  private static Map<String, String> directoryContents(JdbcTemplate db) {
    var contents = new LinkedHashMap<String, String>();
    for (var table :
        List.of(
            "g_user",
            "g_user_avatar_uri",
            "g_super_group_type",
            "g_super_group",
            "g_group",
            "g_group_images_uri",
            "g_post",
            "g_text",
            "g_membership")) {
      var digest =
          db.queryForObject(
              """
              SELECT md5(jsonb_agg(entry ORDER BY entry)::text) FROM (
                SELECT to_jsonb(t) - ARRAY['session_generation','active_super_group_id','alumni_of','dismissed_alumni_of'] AS entry
                FROM %s t
              ) original
              """
                  .formatted(table),
              String.class);
      assertNotNull(digest, table);
      contents.put(table, digest);
    }
    return contents;
  }

  @Test
  void anUpgradeStopsOnConflictingAddressesAndCanResumeAfterAnExplicitCorrection()
      throws Exception {
    try (var postgres = new PostgreSQLContainer("postgres:16")) {
      var db = version18(postgres, "upgrade-v18.sql");
      db.update("UPDATE g_user SET email='Alice@Example.org' WHERE cid='bruno'");
      var preflight =
          new ClassPathResource("check-email-identities.sql")
              .getContentAsString(StandardCharsets.UTF_8);
      assertEquals("{alice,bruno}", db.queryForObject(preflight, String.class));
      db.update(
          "INSERT INTO g_api_key (api_key_id,pretty_name,token,key_type,created_at,updated_at,description) VALUES (md5('unowned')::uuid,'Unowned','{bcrypt}$old','CLIENT',now(),now(),md5('client')::uuid)");
      var upgrade = upgrade(db);
      var failure = assertThrows(FlywayException.class, upgrade::migrate);
      assertTrue(failure.getMessage().contains("case-insensitive email address"));
      assertEquals("18", upgrade.info().current().getVersion().getVersion());
      assertNull(db.queryForObject("SELECT to_regclass('g_notification_outbox')", String.class));
      assertNull(db.queryForObject("SELECT to_regclass('g_oauth_authorization')", String.class));
      assertEquals(2, db.queryForObject("SELECT count(*) FROM g_api_key", Integer.class));
      assertEquals(
          0,
          db.queryForObject(
              "SELECT count(*) FROM information_schema.columns WHERE table_name='g_user' AND column_name='session_generation'",
              Integer.class));
      assertEquals(
          List.of("alice@example.org", "Alice@Example.org"),
          db.queryForList("SELECT email FROM g_user ORDER BY cid", String.class));
      db.update("UPDATE g_user SET email='bruno@example.org' WHERE cid='bruno'");
      assertTrue(db.queryForList(preflight).isEmpty());
      assertTrue(upgrade.migrate().migrationsExecuted > 0);
      upgrade.validate();
      assertEquals(2, db.queryForObject("SELECT count(*) FROM g_user", Integer.class));
      assertEquals(1, db.queryForObject("SELECT count(*) FROM g_api_key", Integer.class));
    }
  }

  @Test
  void upgradingFromVersion18PreservesLiveStateAcrossAllFiveModules() {
    try (var postgres = new PostgreSQLContainer("postgres:16")) {
      var db = version18(postgres, "upgrade-v18.sql");
      var student =
          new UserId(db.queryForObject("SELECT user_id FROM g_user WHERE cid='alice'", UUID.class));
      var client = new ClientUid(db.queryForObject("SELECT client_uid FROM g_client", UUID.class));
      var key = new ApiKeyId(db.queryForObject("SELECT api_key_id FROM g_api_key", UUID.class));
      var reset = PasswordResetToken.generate();
      db.update(
          "INSERT INTO g_password_reset(user_id,token,created_at) VALUES (?,?,now())",
          student.value(),
          reset.hashed());
      var stale = PasswordResetToken.generate();
      db.update(
          "INSERT INTO g_password_reset(user_id,token,created_at) SELECT user_id,?,now()-interval '1 minute' FROM g_user WHERE cid='bruno'",
          stale.hashed());
      db.update("UPDATE g_user SET sessions_revoked_at=now() WHERE cid='bruno'");
      var original = new Totp(new TotpSecret("test-secret"), 42);
      totp(db).save(student, original.secret(), original.lastUsedTimeStep());

      var upgrade = upgrade(db);
      assertTrue(upgrade.migrate().migrationsExecuted > 0);
      upgrade.validate();
      assertEquals(0, upgrade.migrate().migrationsExecuted);

      var methods = new JdbcSignInRequirements(db).find(student).orElseThrow();
      assertTrue(methods.hasPassword());
      assertTrue(methods.hasPasskey());
      assertTrue(methods.hasTotp());
      assertEquals(original, totp(db).get(student).orElseThrow());
      assertFalse(totp(db).useTimeStep(student, original.secret(), 42));
      var passwords = new UserPasswordResetRepositoryAdapter(db);
      assertEquals(student, passwords.getUserOfValidToken(reset).orElseThrow());
      assertTrue(passwords.getUserOfValidToken(stale).isEmpty());
      assertEquals(1, db.queryForObject("SELECT count(*) FROM g_password_reset", Integer.class));

      var directory = new JdbcDirectoryQueries(db);
      var term = directory.current(DirectoryVisibility.PUBLIC).getFirst();
      assertEquals(2024, term.group().yearStart());
      assertEquals(2025, term.group().yearEnd());
      assertEquals(
          List.of(student.value()), term.members().stream().map(m -> m.user().id()).toList());
      assertEquals(
          2, directory.current(DirectoryVisibility.ADMINISTRATOR).getFirst().members().size());

      var keys = new ApiKeyRepositoryAdapter(db);
      assertTrue(keys.getById(key).orElseThrow().scopes().contains(ApiKeyScope.CLIENTS_SELF));
      var clients = new ClientRepositoryAdapter(db, keys);
      var migrated = clients.get(client).orElseThrow();
      assertEquals("GAMMALEGACYCLIENT1234567890123", migrated.clientId().value());
      assertEquals(Set.of(Scope.PROFILE, Scope.EMAIL), Set.copyOf(migrated.scopes()));
      assertEquals(key, migrated.clientApiKey().orElseThrow().id());
      var owner =
          new UserId(db.queryForObject("SELECT user_id FROM g_user WHERE cid='bruno'", UUID.class));
      assertEquals(new ClientUserOwner(owner), migrated.owner());
      var restrictions = migrated.restrictions().orElseThrow();
      assertEquals(
          db.queryForObject("SELECT md5('restriction')::uuid", UUID.class),
          restrictions.id().value());
      assertEquals(
          List.of(
              new SuperGroupId(
                  db.queryForObject("SELECT super_group_id FROM g_super_group", UUID.class))),
          restrictions.superGroups());
      var registered = new GammaRegisteredClientRepository(clients);
      var forLogin = registered.findByClientId(migrated.clientId().value());
      assertNotNull(forLogin);
      assertEquals(client.getValue(), forLogin.getId());
      assertEquals(forLogin, registered.findById(client.getValue()));
      assertEquals(Set.of("openid", "profile", "email"), forLogin.getScopes());
      assertEquals(Set.of("https://example.org/callback"), forLogin.getRedirectUris());
      assertEquals(
          Set.of(AuthorizationGrantType.AUTHORIZATION_CODE), forLogin.getAuthorizationGrantTypes());
      assertTrue(forLogin.getClientSettings().isRequireAuthorizationConsent());
      assertEquals(
          Boolean.FALSE,
          forLogin.getClientSettings().getSetting(GammaRegisteredClientRepository.IS_OFFICIAL));
      var approvals = new ClientApprovalsRepositoryAdapter(db);
      assertTrue(approvals.isApprovedByUser(student, client));
      var contacts =
          new JdbcDeletionClients(
              db,
              (id, locked) ->
                  locked ? ProfileVisibility.Access.HIDDEN : ProfileVisibility.Access.PUBLIC);
      assertEquals(
          "bruno@example.org",
          contacts.sharedWith(student).getFirst().owner().orElseThrow().email().value());
      var requests = new DataDeletionRequestRepositoryAdapter(db);
      assertEquals("Former", requests.getOpenFor(student).getFirst().clientName().value());
      assertTrue(db.queryForObject("SELECT pending FROM g_oauth_upgrade", Boolean.class));
      assertEquals(
          0,
          db.queryForObject(
              """
              SELECT (SELECT count(*) FROM g_oauth_authorization) +
                     (SELECT count(*) FROM g_notification_outbox) +
                     (SELECT count(*) FROM g_session_cleanup) +
                     (SELECT count(*) FROM g_image_removal)
              """,
              Integer.class));

      db.update("UPDATE g_user SET email='new@example.org' WHERE user_id=?", student.value());
      assertTrue(passwords.getUserOfValidToken(reset).isEmpty());
      db.update("DELETE FROM g_user WHERE cid='bruno'");
      assertFalse(approvals.isApprovedByUser(student, client));
      assertTrue(keys.getById(key).isEmpty());
      assertEquals(2, db.queryForObject("SELECT count(*) FROM g_text", Integer.class));
      assertEquals(1, requests.getOpenFor(student).size());
      assertEquals(term, directory.current(DirectoryVisibility.PUBLIC).getFirst());
    }
  }

  private static UserTotpRepositoryAdapter totp(JdbcTemplate db) {
    var secret = new MasterSecretConfig().masterSecret(db);
    return new UserTotpRepositoryAdapter(db, new TotpSecretCipher(secret));
  }
}
