package it.chalmers.gamma.adapter.secondary.jdbc;

import com.zaxxer.hikari.HikariDataSource;
import it.chalmers.gamma.app.client.domain.ClientUid;
import it.chalmers.gamma.app.user.domain.AcceptanceYear;
import it.chalmers.gamma.app.user.domain.Cid;
import it.chalmers.gamma.app.user.domain.FirstName;
import it.chalmers.gamma.app.user.domain.GammaUser;
import it.chalmers.gamma.app.user.domain.Language;
import it.chalmers.gamma.app.user.domain.LastName;
import it.chalmers.gamma.app.user.domain.Nick;
import it.chalmers.gamma.app.user.domain.UserId;
import java.util.Locale;
import java.util.function.Supplier;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.*;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.testcontainers.postgresql.PostgreSQLContainer;

@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public abstract class PostgresTest {
  @EnableTransactionManagement
  static class Transactions {}

  private final PostgreSQLContainer postgres =
      new PostgreSQLContainer("postgres:16")
          .withCommand("postgres", "-c", "shared_preload_libraries=pg_stat_statements");
  private final HikariDataSource source = new HikariDataSource();
  protected final AnnotationConfigApplicationContext context =
      new AnnotationConfigApplicationContext();
  protected JdbcTemplate db;
  protected final UserId user = UserId.generate();
  protected final UserId hidden = UserId.generate();

  @BeforeAll
  protected final void startDatabase() {
    postgres.start();
    source.setJdbcUrl(postgres.getJdbcUrl());
    source.setUsername(postgres.getUsername());
    source.setPassword(postgres.getPassword());
    source.setMinimumIdle(1);
    source.setMaximumPoolSize(10);
    Flyway.configure().dataSource(source).group(true).load().migrate();
    db = new JdbcTemplate(source);
    db.execute("CREATE SCHEMA measurements");
    db.execute("CREATE EXTENSION pg_stat_statements WITH SCHEMA measurements");
    context.registerBean(JdbcTemplate.class, () -> db);
    context.registerBean(JdbcTransactionManager.class, () -> new JdbcTransactionManager(source));

    context.register(Transactions.class);
    configure();
    context.refresh();
  }

  protected void configure() {}

  protected <T> T withinQueries(int budget, Supplier<T> action) {
    db.execute("SELECT measurements.pg_stat_statements_reset()");
    var result = action.get();
    var statements =
        db.query(
            """
            SELECT calls, query FROM measurements.pg_stat_statements
            WHERE dbid = (SELECT oid FROM pg_database WHERE datname=current_database())
              AND query ~* '^[[:space:]]*(select|with|insert|update|delete|merge)[[:space:]]'
              AND query NOT LIKE '%measurements.pg_stat_statements%'
            ORDER BY calls DESC
            """,
            (r, n) -> new Statement(r.getLong(1), r.getString(2)));
    long executed = statements.stream().mapToLong(Statement::calls).sum();
    Assertions.assertTrue(
        executed > 0 && executed <= budget,
        () -> "Expected 1 to " + budget + " queries, got " + executed + " " + statements);
    return result;
  }

  private record Statement(long calls, String sql) {}

  @AfterAll
  protected final void closeDatabase() {
    context.close();
    source.close();
    postgres.stop();
  }

  @BeforeEach
  protected final void seedAccounts() {
    db.execute(
        "TRUNCATE g_text,g_user,user_entities,g_super_group_type,g_image_removal,g_notification_outbox CASCADE");
    insertUser(user, "alice", false);
    insertUser(hidden, "bruno", true);
  }

  protected final GammaUser seededAccount() {
    return new GammaUser(
        user,
        new Cid("alice"),
        new Nick("alice"),
        new FirstName("Test"),
        new LastName("Person"),
        new AcceptanceYear(2020),
        Language.EN,
        null);
  }

  protected void insertUser(UserId id, String cid, boolean locked) {
    db.update(
        """
        INSERT INTO g_user(user_id,cid,nick,first_name,last_name,email,language,acceptance_year,version,locked,created_at,updated_at)
        VALUES(?,?,?,'Test','Person',?,'EN',2020,1,?,now(),now())
        """,
        id.value(),
        cid,
        cid,
        cid + "@example.org",
        locked);
  }

  protected ClientUid client(String name, UserId owner) {
    var id = ClientUid.generate();
    db.update(
        "INSERT INTO g_text(text_id,sv,en) VALUES(?,?,?)",
        id.value(),
        "Beskrivning",
        "Description");
    db.update(
        """
        INSERT INTO g_client(client_uid,client_id,client_secret,redirect_uri,pretty_name,created_at,description,official,created_by)
        VALUES(?,?,?,?,?,now(),?,?,?)
        """,
        id.value(),
        id.value().toString().replace("-", "").substring(0, 30).toUpperCase(Locale.ROOT),
        "{bcrypt}$unused",
        "https://example.org/callback",
        name,
        id.value(),
        owner == null,
        owner == null ? null : owner.value());
    return id;
  }
}
