package it.chalmers.gamma.registration;

import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.testing.GammaTest;
import java.util.List;
import org.junit.jupiter.api.Test;

class ExpiredLinksTest extends GammaTest {

  @Test
  void onlyLinksThatNoLongerWorkAreForgotten() {
    given.activationLink("tooold");
    given.passwordResetLink(given.member("oldreset"));
    given.emailChangeLink(given.member("oldemail"), "old@example.org");
    age(2, "g_user_activation", "g_password_reset", "g_email_change");
    given.activationLink("fresh");
    given.passwordResetLink(given.member("freshreset"));
    given.emailChangeLink(given.member("freshemail"), "fresh@example.org");
    age(14, "g_user_activation", "g_password_reset");
    age(59, "g_email_change");

    jobs.removeExpiredLinks();

    assertThat(db.queryForList("SELECT cid FROM g_user_activation", String.class))
        .containsExactly("fresh");
    assertThat(cidsIn("g_password_reset")).containsExactly("freshreset");
    assertThat(cidsIn("g_email_change")).containsExactly("freshemail");
  }

  @Test
  void busyLinksAreLeftForTheNextRunWithoutHoldingUpOtherExpiredLinks() {
    given.activationLink("pending");
    given.activationLink("another");
    var alice = given.member("alice");
    for (var person : List.of(alice, given.member("bruno"))) {
      given.passwordResetLink(person);
      given.emailChangeLink(person, person.cid() + "-new@example.org");
    }
    age(61, "g_user_activation", "g_password_reset", "g_email_change");

    try (var _ = hold("SELECT 1 FROM g_user_activation WHERE cid='pending' FOR UPDATE");
        var _ = hold("SELECT 1 FROM g_password_reset WHERE user_id=? FOR UPDATE", alice.uuid());
        var _ = hold("SELECT 1 FROM g_email_change WHERE user_id=? FOR UPDATE", alice.uuid())) {
      inBackground(jobs::removeExpiredLinks).answer();

      assertThat(db.queryForList("SELECT cid FROM g_user_activation", String.class))
          .containsExactly("pending");
      assertThat(cidsIn("g_password_reset")).containsExactly("alice");
      assertThat(cidsIn("g_email_change")).containsExactly("alice");
    }

    jobs.removeExpiredLinks();

    assertThat(count("g_user_activation")).isZero();
    assertThat(count("g_password_reset")).isZero();
    assertThat(count("g_email_change")).isZero();
  }

  @Test
  void aResetLinkThatNoLongerWorksForAnotherReasonIsForgottenToo() {
    given.passwordResetLink(given.member("revoked"));
    db.update("UPDATE g_password_reset SET session_generation=session_generation+1");
    given.passwordResetLink(given.lockedMember("locked"));
    given.passwordResetLink(given.member("bobby"));

    jobs.removeExpiredLinks();

    assertThat(cidsIn("g_password_reset")).containsExactly("bobby");
  }

  private void age(int minutes, String... tables) {
    for (String table : tables) {
      db.update("UPDATE " + table + " SET created_at=created_at-? * INTERVAL '1 minute'", minutes);
    }
  }

  private List<String> cidsIn(String table) {
    return db.queryForList(
        "SELECT cid FROM g_user JOIN " + table + " USING(user_id)", String.class);
  }
}
