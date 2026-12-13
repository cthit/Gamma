package it.chalmers.gamma.bootstrap;

import static org.junit.jupiter.api.Assertions.*;

import it.chalmers.gamma.adapter.secondary.jdbc.PostgresTest;
import it.chalmers.gamma.adapter.secondary.jdbc.user.AccountQueries;
import it.chalmers.gamma.adapter.secondary.jdbc.user.JdbcAccountSecurity;
import it.chalmers.gamma.adapter.secondary.jdbc.user.UserRepositoryAdapter;
import it.chalmers.gamma.adapter.secondary.jdbc.user.admin.AdminRepositoryAdapter;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;

class BootstrapAccountsTest extends PostgresTest {
  @Test
  void aLockedAdminCidPreventsCreationWithoutLoadingAnyProfiles() {
    db.update("UPDATE g_user SET cid='admin' WHERE user_id=?", hidden.value());
    var passwords = PasswordEncoderFactories.createDelegatingPasswordEncoder();
    var security = new JdbcAccountSecurity(db, passwords);
    var accounts = new UserRepositoryAdapter(db, new AccountQueries(db), security, passwords);
    var settings = new BootstrapSettings(true, true);
    var admin =
        new EnsureAnAdminUserBootstrap(
            accounts, new AdminRepositoryAdapter(db, security), null, settings, false);
    withinQueries(
        2,
        () -> {
          admin.ensureAnAdminUser();
          return true;
        });
    new UserBootstrap(null, accounts, settings).createUsers();
    assertEquals(0, db.queryForObject("SELECT count(*) FROM g_admin_user", Integer.class));
    assertEquals(2, db.queryForObject("SELECT count(*) FROM g_user", Integer.class));
  }
}
