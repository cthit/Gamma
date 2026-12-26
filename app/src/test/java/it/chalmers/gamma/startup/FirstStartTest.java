package it.chalmers.gamma.startup;

import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.testing.GammaTest;
import it.chalmers.gamma.testing.Servers;
import java.io.IOException;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;

/** Gamma on an empty database in production. */
class FirstStartTest extends GammaTest {

  @Test
  void anAdministratorWithAPasswordNobodyKnowsIsAllThereIs() throws IOException {
    var db = Servers.emptyDatabase();

    try (var gamma = start(db)) {
      assertThat(gamma.browser().get("/login").status()).isEqualTo(200);
    }

    var users =
        db.queryForList(
            """
            SELECT u.cid,u.email,u.locked FROM g_user u
            JOIN g_admin_user USING(user_id) JOIN g_gdpr_trained USING(user_id)
            """);
    assertThat(users).hasSize(1);
    assertThat(users.getFirst())
        .containsEntry("cid", "admin")
        .containsEntry("email", "admin@chalmers.it")
        .containsEntry("locked", false);
    assertThat(db.queryForList("SELECT 1 FROM g_user")).hasSize(1);
    assertThat(db.queryForList("SELECT 1 FROM g_group")).isEmpty();
    var password = db.queryForObject("SELECT password FROM g_user", String.class);
    assertThat(
            PasswordEncoderFactories.createDelegatingPasswordEncoder()
                .matches("password1337", password))
        .isFalse();
  }

  /** That is what operations/recover-admin.sql does, until they have signed in again. */
  @Test
  void whileTheOnlyAdministratorIsGettingBackInNoOtherIsMade() throws IOException {
    var db = Servers.emptyDatabase();
    try (var _ = start(db)) {
      db.update("UPDATE g_user SET cid='alice',email='alice@example.org'");
      db.update("INSERT INTO g_admin_recovery(user_id) SELECT user_id FROM g_admin_user");
      db.update("DELETE FROM g_admin_user");
    }

    try (var _ = start(db)) {
      assertThat(db.queryForList("SELECT cid FROM g_user", String.class)).containsExactly("alice");
      assertThat(db.queryForList("SELECT 1 FROM g_admin_user")).isEmpty();
    }
  }

  private AnotherGamma start(JdbcTemplate db) throws IOException {
    return new AnotherGamma(
        db,
        redis.getConnectionFactory(),
        "application.production=true",
        "application.admin-setup=true");
  }
}
