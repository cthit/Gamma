package it.chalmers.gamma.startup;

import it.chalmers.gamma.testing.Servers;
import java.util.UUID;
import org.flywaydb.core.Flyway;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;

/** Databases of version 18, the last before Gamma was split in modules. */
final class OldDatabase {

  /** In {@code upgrade-v18.sql}. Alice can sign in, and Bruno, who owns the client, is locked. */
  static final UUID ALICE = md5("student");

  static final UUID GROUP = md5("term");
  static final UUID CLIENT = md5("client");

  private OldDatabase() {}

  static JdbcTemplate with(String... scripts) {
    var db = Servers.emptyDatabase();
    Flyway.configure().dataSource(db.getDataSource()).target("18").load().migrate();
    var data = new ResourceDatabasePopulator();
    for (var script : scripts) data.addScript(new ClassPathResource(script));
    data.execute(db.getDataSource());
    return db;
  }

  static Flyway upgrade(JdbcTemplate db) {
    return Flyway.configure().dataSource(db.getDataSource()).group(true).load();
  }

  /** A link to choose a new password, mailed before the upgrade. */
  static void resetLink(JdbcTemplate db, String token, String cid) {
    db.update(
        """
        INSERT INTO g_password_reset(user_id,token,created_at)
        SELECT user_id,encode(sha256(?::bytea),'hex'),now()-INTERVAL '1 minute' FROM g_user WHERE cid=?
        """,
        token,
        cid);
  }

  private static UUID md5(String text) {
    var hash = org.springframework.util.DigestUtils.md5DigestAsHex(text.getBytes());
    return UUID.fromString(hash.replaceFirst("(.{8})(.{4})(.{4})(.{4})(.{12})", "$1-$2-$3-$4-$5"));
  }
}
