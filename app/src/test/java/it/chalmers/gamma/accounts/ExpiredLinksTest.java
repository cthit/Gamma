package it.chalmers.gamma.accounts;

import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.rpc.v1.AdminRecoveryServiceRpc;
import it.chalmers.gamma.rpc.v1.GetAdminRecoveryRequest;
import it.chalmers.gamma.rpc.v1.GetPasswordResetRequest;
import it.chalmers.gamma.rpc.v1.GetRegistrationRequest;
import it.chalmers.gamma.rpc.v1.PasswordResetServiceRpc;
import it.chalmers.gamma.rpc.v1.RegistrationServiceRpc;
import it.chalmers.gamma.testing.GammaTest;
import it.chalmers.gamma.testing.Person;
import java.util.List;
import org.junit.jupiter.api.Test;

/** Links that are too old stop working at once and are forgotten a little later. */
class ExpiredLinksTest extends GammaTest {

  @Test
  void aPasswordResetWorksForAQuarterOfAnHour() {
    passwordReset(given.member("bobby"), 14);
    assertThat(passwordResetWorks("bobby")).isTrue();

    passwordReset(given.member("carol"), 16);
    assertThat(passwordResetWorks("carol")).isFalse();
  }

  @Test
  void anAdminRecoveryWorksForAQuarterOfAnHour() {
    var token = given.adminRecoveryLink(given.member("bobby"));

    age("g_password_reset", 14);
    assertThat(adminRecoveryWorks(token)).isTrue();

    age("g_password_reset", 16);
    assertThat(adminRecoveryWorks(token)).isFalse();
  }

  @Test
  void anActivationWorksForAQuarterOfAnHour() {
    activation("bobby", 14);
    assertThat(activationWorks("bobby")).isTrue();

    activation("carol", 16);
    assertThat(activationWorks("carol")).isFalse();
  }

  @Test
  void oneKindOfLinkIsNotTakenForAnother() {
    passwordReset(given.member("bobby"), 0);
    var recovery = given.adminRecoveryLink(given.member("carol"));

    assertThat(adminRecoveryWorks("bobby")).isFalse();
    assertThat(passwordResetWorks(recovery)).isFalse();
  }

  @Test
  void onlyLinksThatNoLongerWorkAreForgotten() {
    activation("fresh", 14);
    activation("tooold", 16);
    passwordReset(given.member("freshreset"), 14);
    passwordReset(given.member("oldreset"), 16);
    emailChange(given.member("freshemail"), 59);
    emailChange(given.member("oldemail"), 61);

    jobs.removeExpiredLinks();

    assertThat(db.queryForList("SELECT cid FROM g_user_activation", String.class))
        .containsExactly("fresh");
    assertThat(cidsIn("g_password_reset")).containsExactly("freshreset");
    assertThat(cidsIn("g_email_change")).containsExactly("freshemail");
  }

  @Test
  void aResetLinkThatNoLongerWorksForAnotherReasonIsForgottenToo() {
    passwordReset(given.lockedMember("locked"), 0);
    passwordReset(given.member("revoked"), 0);
    db.update(
        "UPDATE g_password_reset SET session_generation=1 WHERE user_id IN"
            + " (SELECT user_id FROM g_user WHERE cid='revoked')");
    passwordReset(given.member("bobby"), 0);

    jobs.removeExpiredLinks();

    assertThat(cidsIn("g_password_reset")).containsExactly("bobby");
  }

  private void activation(String token, int minutesAgo) {
    db.update("INSERT INTO g_allow_list(cid,created_at) VALUES(?,now())", token);
    db.update(
        """
        INSERT INTO g_user_activation(cid,token,created_at)
        VALUES(?,encode(sha256(?::bytea),'hex'),now()-? * INTERVAL '1 minute')
        """,
        token,
        token,
        minutesAgo);
  }

  private void passwordReset(Person person, int minutesAgo) {
    db.update(
        """
        INSERT INTO g_password_reset(token,user_id,created_at)
        VALUES(encode(sha256(?::bytea),'hex'),?,now()-? * INTERVAL '1 minute')
        """,
        person.cid(),
        person.uuid(),
        minutesAgo);
  }

  private void emailChange(Person person, int minutesAgo) {
    db.update(
        """
        INSERT INTO g_email_change(user_id,new_email,token_hash,created_at)
        VALUES(?,'new@example.org',?,now()-? * INTERVAL '1 minute')
        """,
        person.uuid(),
        person.cid(),
        minutesAgo);
  }

  private void age(String table, int minutes) {
    db.update("UPDATE " + table + " SET created_at=now()-? * INTERVAL '1 minute'", minutes);
  }

  private List<String> cidsIn(String table) {
    return db.queryForList(
        "SELECT cid FROM g_user JOIN " + table + " USING(user_id)", String.class);
  }

  private boolean passwordResetWorks(String token) {
    return browser()
        .rpc(PasswordResetServiceRpc.class)
        .getPasswordReset(GetPasswordResetRequest.newBuilder().setToken(token).build())
        .getValid();
  }

  private boolean adminRecoveryWorks(String token) {
    return browser()
        .rpc(AdminRecoveryServiceRpc.class)
        .getAdminRecovery(GetAdminRecoveryRequest.newBuilder().setToken(token).build())
        .getValid();
  }

  private boolean activationWorks(String token) {
    return !browser()
        .rpc(RegistrationServiceRpc.class)
        .getRegistration(GetRegistrationRequest.newBuilder().setToken(token).build())
        .hasBadLink();
  }
}
