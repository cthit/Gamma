package it.chalmers.gamma.accounts;

import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.testing.Browser;
import it.chalmers.gamma.testing.GammaTest;
import it.chalmers.gamma.testing.Given;
import it.chalmers.gamma.testing.Person;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** The sessions of a deleted account are useless at once, and removed from Redis a little later. */
class SessionCleanupTest extends GammaTest {

  private static final String SESSIONS_OF =
      "spring:session:index:org.springframework.session.FindByIndexNameSessionRepository"
          + ".PRINCIPAL_NAME_INDEX_NAME:";

  private Person bob;
  private Browser phone;
  private Users admin;

  @BeforeEach
  void someoneIsSignedIn() {
    this.bob = given.member("bobby");
    this.phone = signIn(bob);
    this.admin = Users.of(signIn(given.admin("alice")));
  }

  @Test
  void theSessionsOfADeletedAccountAreRemovedFromRedis() {
    var laptop = signIn(bob);
    var carol = signIn(given.member("carol"));

    admin.delete(bob);

    assertThat(isStored(phone)).isTrue();
    jobs.removeSessionsOfDeletedAccounts();
    assertThat(isStored(phone)).isFalse();
    assertThat(isStored(laptop)).isFalse();
    assertThat(isStored(carol)).isTrue();
    assertThat(redis.keys(SESSIONS_OF + bob.id())).isEmpty();
    assertThat(db.queryForList("SELECT 1 FROM g_session_cleanup")).isEmpty();
  }

  @Test
  void whoeverDeletesTheirOwnAccountHasTheirOtherSessionsRemovedToo() {
    var laptop = signIn(bob);

    new OwnAccountDeletion(phone).delete(Given.PASSWORD);
    jobs.removeSessionsOfDeletedAccounts();

    assertThat(isStored(laptop)).isFalse();
  }

  @Test
  void anAccountIsDeletedWhileRedisIsBrokenAndItsSessionsAreRemovedOnceItWorks() {
    breakRedisFor(bob);

    admin.delete(bob);
    jobs.removeSessionsOfDeletedAccounts();

    assertThat(db.queryForList("SELECT cid FROM g_user", String.class)).containsExactly("alice");
    assertThat(isStored(phone)).isTrue();
    assertThat(secondsUntilRetry()).isBetween(3, 5);

    redis.rename("spare", SESSIONS_OF + bob.id());
    jobs.removeSessionsOfDeletedAccounts();
    assertThat(isStored(phone)).isTrue();

    db.update("UPDATE g_session_cleanup SET retry_after=now()");
    jobs.removeSessionsOfDeletedAccounts();
    assertThat(isStored(phone)).isFalse();
    assertThat(db.queryForList("SELECT 1 FROM g_session_cleanup")).isEmpty();
  }

  @Test
  void everyFailureDoublesTheTimeToTheNextAttemptUpToAQuarterOfAnHour() {
    breakRedisFor(bob);
    admin.delete(bob);

    jobs.removeSessionsOfDeletedAccounts();
    assertThat(secondsUntilRetry()).isBetween(3, 5);
    db.update("UPDATE g_session_cleanup SET retry_after=now()");
    jobs.removeSessionsOfDeletedAccounts();
    assertThat(secondsUntilRetry()).isBetween(8, 10);
    db.update("UPDATE g_session_cleanup SET retry_after=now(),attempts=30");
    jobs.removeSessionsOfDeletedAccounts();
    assertThat(secondsUntilRetry()).isBetween(890, 900);
  }

  @Test
  void aWorkerThatWasOvertakenDoesNotCrossOutTheWork() {
    admin.delete(bob);
    db.execute(
        """
        CREATE FUNCTION overtake() RETURNS trigger LANGUAGE plpgsql AS '
        BEGIN UPDATE g_session_cleanup SET attempts=attempts+1; RETURN NULL; END'
        """);
    db.execute(
        """
        CREATE TRIGGER overtake AFTER UPDATE ON g_session_cleanup FOR EACH ROW
        WHEN (pg_trigger_depth()=0) EXECUTE FUNCTION overtake()
        """);
    try {
      jobs.removeSessionsOfDeletedAccounts();
    } finally {
      db.execute("DROP FUNCTION overtake() CASCADE");
    }

    assertThat(db.queryForObject("SELECT attempts FROM g_session_cleanup", Integer.class))
        .isEqualTo(2);
    assertThat(secondsUntilRetry()).isBetween(110, 120);
    db.update("UPDATE g_session_cleanup SET retry_after=now()");
    jobs.removeSessionsOfDeletedAccounts();
    assertThat(db.queryForList("SELECT 1 FROM g_session_cleanup")).isEmpty();
  }

  @Test
  void oneAccountWhoseSessionsCannotBeRemovedDoesNotHoldUpTheOthers() {
    var carol = given.member("carol");
    var ofCarol = signIn(carol);
    breakRedisFor(bob);
    admin.delete(bob);
    admin.delete(carol);

    jobs.removeSessionsOfDeletedAccounts();

    assertThat(isStored(ofCarol)).isFalse();
    assertThat(db.queryForList("SELECT user_id::text FROM g_session_cleanup", String.class))
        .containsExactly(bob.id());
  }

  /** Redis then answers with an error when it is asked for the sessions of the person. */
  private void breakRedisFor(Person person) {
    redis.rename(SESSIONS_OF + person.id(), "spare");
    redis.opsForValue().set(SESSIONS_OF + person.id(), "not a set of sessions");
  }

  /** Redis itself forgets an ended session minutes later, so its content has to be gone. */
  private boolean isStored(Browser browser) {
    var content = redis.opsForHash().values("spring:session:sessions:" + browser.sessionId());
    return content.stream().anyMatch(value -> value.toString().contains("SecurityContext"));
  }

  private int secondsUntilRetry() {
    return db.queryForObject(
        "SELECT extract(epoch FROM retry_after-now())::int FROM g_session_cleanup", Integer.class);
  }
}
