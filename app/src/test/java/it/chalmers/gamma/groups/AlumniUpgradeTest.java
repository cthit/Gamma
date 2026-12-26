package it.chalmers.gamma.groups;

import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.testing.Servers;
import java.util.Locale;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

/** What an upgrade from before alumni links does with the alumni groups that exist. */
class AlumniUpgradeTest {

  private final JdbcTemplate db = Servers.emptyDatabase();
  private UUID digit;
  private UUID didit;

  @BeforeEach
  void alumniBeforeTheUpgrade() {
    migrateTo("17");
    this.db.update(
        "INSERT INTO g_super_group_type(super_group_type_name,created_at) VALUES('committee',now()),('alumni',now())");
    this.digit = superGroup("digIT", "committee");
    this.didit = superGroup("didIT", "alumni");
    group("digIT 2024", this.didit);
    group("DIGIT 23/24", this.didit);
  }

  @Test
  void theUpgradeSuggestsLinksButMakesNone() {
    migrateTo("latest");

    assertThat(
            db.queryForList(
                "SELECT count(*) FROM g_super_group WHERE alumni_of IS NOT NULL OR dismissed_alumni_of IS NOT NULL OR version<>1",
                Integer.class))
        .containsExactly(0);
    assertThat(
            db.queryForMap(
                "SELECT alumni_id,current_id,terms,first_year,last_year FROM g_alumni_suggestion"))
        .containsEntry("alumni_id", didit)
        .containsEntry("current_id", digit)
        .containsEntry("terms", 2L)
        .containsEntry("first_year", 2023)
        .containsEntry("last_year", 2024);
  }

  @Test
  void anotherStartKeepsWhatAnAdminDecided() {
    migrateTo("latest");
    db.update("UPDATE g_super_group SET alumni_of=? WHERE super_group_id=?", digit, didit);

    migrateTo("latest");

    assertThat(
            db.queryForObject(
                "SELECT alumni_of FROM g_super_group WHERE super_group_id=?", UUID.class, didit))
        .isEqualTo(digit);
  }

  private void migrateTo(String version) {
    Flyway.configure().dataSource(db.getDataSource()).target(version).load().migrate();
  }

  private UUID superGroup(String prettyName, String type) {
    var id = UUID.randomUUID();
    db.update(
        """
        INSERT INTO g_super_group(super_group_id,e_name,pretty_name,super_group_type_name,created_at,updated_at,version)
        VALUES(?,?,?,?,now(),now(),1)
        """,
        id,
        prettyName.toLowerCase(Locale.ROOT),
        prettyName,
        type);
    return id;
  }

  private void group(String prettyName, UUID superGroup) {
    db.update(
        """
        INSERT INTO g_group(group_id,e_name,pretty_name,super_group_id,created_at,updated_at,version)
        VALUES(?,?,?,?,now(),now(),1)
        """,
        UUID.randomUUID(),
        UUID.randomUUID().toString(),
        prettyName,
        superGroup);
  }
}
