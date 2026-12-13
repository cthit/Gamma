package it.chalmers.gamma.adapter.secondary.jdbc;

import static it.chalmers.gamma.adapter.secondary.jdbc.Benchmark.measure;
import static org.junit.jupiter.api.Assertions.*;

import it.chalmers.gamma.adapter.secondary.jdbc.user.AccountQueries;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

class AccountScaleTest extends PostgresTest {
  private AccountQueries accounts;

  @Override
  protected void configure() {
    context.register(AccountQueries.class);
  }

  @BeforeEach
  void populate() {
    new ResourceDatabasePopulator(new ClassPathResource("fixtures/students.sql"))
        .execute(db.getDataSource());
    db.execute("ANALYZE");
    accounts = context.getBean(AccountQueries.class);
  }

  @Test
  void signInFindsAnAccountByCidOrEmailThroughTheirIndexesAmongTenThousand() {
    db.execute("SELECT pg_stat_reset()");
    new TransactionTemplate(context.getBean(JdbcTransactionManager.class))
        .executeWithoutResult(status -> {
          assertTrue(withinQueries(1, () -> accounts.credentials("SAAB")).isPresent());
          assertTrue(withinQueries(3, () -> accounts.credentials("S42@Example.org")).isPresent());
          assertTrue(withinQueries(3, () -> accounts.credentials("nobody@example.org")).isEmpty());
          db.execute("SELECT pg_stat_force_next_flush()");
        });
    var used =
        db.queryForList(
            "SELECT indexrelname::text FROM pg_stat_user_indexes WHERE idx_scan > 0", String.class);
    assertTrue(used.containsAll(List.of("g_user_login_cid", "g_user_email_key")), used.toString());
  }

  @Test
  @Tag("benchmark")
  void measureSignInAndAccountLookups() {
    var ids = db.queryForList("SELECT user_id FROM g_user ORDER BY cid LIMIT 45", UUID.class);
    var cids = db.queryForList("SELECT cid FROM g_user ORDER BY cid LIMIT 45", String.class);
    measure("sign-in by cid", i -> accounts.credentials(cids.get(i)));
    measure("sign-in by email", i -> accounts.credentials("s" + (i * 193 + 1) + "@example.org"));
    measure("session account", i -> accounts.findById(ids.get(i)));
  }
}
