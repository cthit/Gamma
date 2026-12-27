package it.chalmers.gamma.testing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.SQLException;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;

class TestTablesTest extends GammaTest {

  @Test
  void aResetClearsTestDataAndTheSameConnectionStillEnforcesForeignKeysAndRunsTriggers()
      throws SQLException {
    var alice = given.member("alice");
    given.avatar(alice, "old.png");
    given.approval(alice, given.officialClient("Wiki"));
    var migrations = count("flyway_schema_history");
    var secrets = count("g_application_secret");

    try (var connection = db.getDataSource().getConnection()) {
      var same = new JdbcTemplate(new SingleConnectionDataSource(connection, true));
      var tables = new TestTables(same);
      tables.clearWithoutRunningTriggers();

      assertThat(tables.contents().values()).isNotEmpty().allMatch(String::isEmpty);
      assertThat(count("flyway_schema_history")).isEqualTo(migrations);
      assertThat(count("g_application_secret")).isEqualTo(secrets);
      var next = new Given(same);
      assertThatThrownBy(() -> next.avatar(alice, "missing.png"))
          .isInstanceOf(DataIntegrityViolationException.class);
      var bruno = next.member("bruno");
      next.avatar(bruno, "new.png");
      same.update("DELETE FROM g_user WHERE user_id=?", bruno.uuid());
      assertThat(count("g_user_avatar_uri")).isZero();
      assertThat(same.queryForList("SELECT image_uri FROM g_image_removal", String.class))
          .containsExactly("new.png");
    }
  }

  @Test
  void aFailedResetRollsBackEveryTable() {
    given.adminRights(given.member("alice"));
    var before = everythingStored();
    try (var _ = failing("DELETE OR TRUNCATE ON g_user")) {
      db.execute("ALTER TABLE g_user ENABLE ALWAYS TRIGGER broken");
      assertThatThrownBy(new TestTables(db)::clearWithoutRunningTriggers)
          .isInstanceOf(DataAccessException.class)
          .hasStackTraceContaining("broken by a test");
    }
    assertThat(everythingStored()).isEqualTo(before);
  }
}
