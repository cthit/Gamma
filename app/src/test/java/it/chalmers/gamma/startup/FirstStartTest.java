package it.chalmers.gamma.startup;

import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.testing.GammaTest;
import it.chalmers.gamma.testing.Servers;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;

/** Gamma on an empty database in production. */
class FirstStartTest extends GammaTest {

  @Test
  void anAdministratorWithAPasswordNobodyKnowsIsAllThereIs() throws Exception {
    var db = Servers.emptyDatabase();

    try (var gamma =
        new AnotherGamma(
            db,
            redis.getConnectionFactory(),
            "application.production=true",
            "application.admin-setup=true")) {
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
    assertThat(db.queryForObject("SELECT count(*) FROM g_user", Integer.class)).isOne();
    assertThat(db.queryForObject("SELECT count(*) FROM g_group", Integer.class)).isZero();
    var password = db.queryForObject("SELECT password FROM g_user", String.class);
    assertThat(
            PasswordEncoderFactories.createDelegatingPasswordEncoder()
                .matches("password1337", password))
        .isFalse();
  }
}
