package it.chalmers.gamma.startup;

import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.testing.GammaTest;
import it.chalmers.gamma.testing.Given;
import it.chalmers.gamma.testing.Servers;
import java.io.IOException;
import java.util.regex.Pattern;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;

/** Gamma in production, on a database without an administrator. */
@ExtendWith(OutputCaptureExtension.class)
class FirstStartTest extends GammaTest {

  private JdbcTemplate database;

  @BeforeEach
  void anEmptyDatabase() {
    this.database = Servers.emptyDatabase();
  }

  @Test
  void anAdministratorWithAPasswordOnlyInTheLogIsAllThereIs(CapturedOutput log) throws IOException {
    start("application.admin-setup=true");

    var users =
        this.database.queryForList(
            """
            SELECT u.cid,u.email,u.locked FROM g_user u
            JOIN g_admin_user USING(user_id) JOIN g_gdpr_trained USING(user_id)
            """);
    assertThat(users).hasSize(1);
    assertThat(users.getFirst())
        .containsEntry("cid", "admin")
        .containsEntry("email", "admin@chalmers.it")
        .containsEntry("locked", false);
    assertThat(this.database.queryForList("SELECT 1 FROM g_user")).hasSize(1);
    assertThat(this.database.queryForList("SELECT 1 FROM g_group")).isEmpty();
    String password = password(log);
    assertThat(password).hasSize(72);
    assertThat(
            PasswordEncoderFactories.createDelegatingPasswordEncoder()
                .matches(
                    password,
                    this.database.queryForObject("SELECT password FROM g_user", String.class)))
        .isTrue();
    assertThat(log).contains("Running in production without OAUTH2_SIGNING_KEY is deprecated.");
  }

  @Test
  void noAdministratorIsMadeWhenThatIsTurnedOff() throws IOException {
    start("application.admin-setup=false");

    assertThat(this.database.queryForList("SELECT 1 FROM g_user")).isEmpty();
  }

  @ParameterizedTest
  @ValueSource(
      strings = {
        "INSERT INTO g_admin_user(user_id,created_at) SELECT user_id,now() FROM g_user",
        "INSERT INTO g_admin_recovery(user_id) SELECT user_id FROM g_user"
      })
  void anAdministratorIsEnoughAlsoWhileTheyRecover(String admin) throws IOException {
    migrated().member("alice");
    this.database.update(admin);

    start("application.admin-setup=true");

    assertThat(this.database.queryForList("SELECT cid FROM g_user", String.class))
        .containsExactly("alice");
  }

  @ParameterizedTest
  @CsvSource({
    "cid,admin,there is a user that is named admin",
    "email,admin@chalmers.it,another account uses admin@chalmers.it"
  })
  void theOperatorIsToldWhenAnotherAccountIsInTheWay(
      String column, String taken, String reason, CapturedOutput log) throws IOException {
    migrated().member("alice");
    this.database.update("UPDATE g_user SET " + column + "=?", taken);

    start("application.admin-setup=true");

    assertThat(this.database.queryForList("SELECT 1 FROM g_user")).hasSize(1);
    assertThat(this.database.queryForList("SELECT 1 FROM g_admin_user")).isEmpty();
    assertThat(log).contains(reason);
  }

  private Given migrated() {
    OldDatabase.upgrade(this.database).migrate();
    return new Given(this.database);
  }

  private void start(String setting) throws IOException {
    try (var gamma =
        new AnotherGamma(
            this.database, redis.getConnectionFactory(), "application.production=true", setting)) {
      assertThat(gamma.browser().get("/login").status()).isEqualTo(200);
    }
  }

  private static String password(CapturedOutput log) {
    return Pattern.compile("Admin user created -> cid:admin,password:(\\S+)")
        .matcher(log)
        .results()
        .map(line -> line.group(1))
        .findFirst()
        .orElseThrow();
  }
}
