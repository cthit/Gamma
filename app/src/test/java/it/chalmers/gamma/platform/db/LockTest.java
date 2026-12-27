package it.chalmers.gamma.platform.db;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class LockTest {
  @ParameterizedTest
  @ValueSource(strings = {"recover-admin.sql", "restore-admin.sql"})
  void recoveryScriptsTakeGammasAdminLockBeforeLockingAnyAccount(String script) throws IOException {
    try (var input = getClass().getResourceAsStream("/" + script)) {
      assertThat(input).as(script).isNotNull();
      String sql = new String(input.readAllBytes(), StandardCharsets.UTF_8);
      assertThat(sql)
          .containsSubsequence("pg_advisory_xact_lock(" + Lock.ADMINS.number() + ")", "FOR UPDATE");
    }
  }
}
