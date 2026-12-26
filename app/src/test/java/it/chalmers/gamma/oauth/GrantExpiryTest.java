package it.chalmers.gamma.oauth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import it.chalmers.gamma.testing.Given;
import it.chalmers.gamma.testing.Person;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

/** The job that removes expired grants, and Gamma with many grants. */
class GrantExpiryTest extends OAuthTest {

  private Person alice;
  private Given.Client wiki;

  @BeforeEach
  void aliceAndTheClient() {
    this.alice = given.member("alice");
    this.wiki = given.officialClient("Wiki");
  }

  @Test
  void expiredGrantsAreRemovedAndOthersKept() {
    var app = app(this.wiki);
    String code = app.codeFor(signIn(this.alice));
    grants(3, "now()-n*interval '1 second'");

    jobs.removeExpiredGrants();

    assertThat(storedGrants()).isOne();
    assertThat(app.exchange(code).status()).isEqualTo(200);
  }

  @Test
  void aLargeBacklogIsRemovedOldestFirstOverSeveralRuns() {
    grants(10_001, "now()-n*interval '1 second'");

    withinQueries(20, () -> jobs.removeExpiredGrants());

    assertThat(db.queryForList("SELECT authorization_id FROM g_oauth_authorization", String.class))
        .containsExactly("1");
    jobs.removeExpiredGrants();
    assertThat(storedGrants()).isZero();
  }

  @Test
  void whatIsRemovedStaysRemovedWhenTheJobFailsLater() {
    grants(501, "now()-n*interval '1 second'");

    try (var _ =
        failing("DELETE ON g_oauth_authorization FOR EACH ROW WHEN (OLD.authorization_id='1')")) {
      assertThatThrownBy(() -> jobs.removeExpiredGrants()).hasMessageContaining("broken by a test");
    }

    assertThat(storedGrants()).isOne();
  }

  @Test
  void aGrantThatIsBusyIsLeftForTheNextRun() {
    grants(3, "now()-interval '1 minute'");

    try (var _ =
        hold("SELECT 1 FROM g_oauth_authorization WHERE authorization_id='2' FOR UPDATE")) {
      inBackground(() -> jobs.removeExpiredGrants()).answer();
      assertThat(
              db.queryForList("SELECT authorization_id FROM g_oauth_authorization", String.class))
          .containsExactly("2");
    }

    jobs.removeExpiredGrants();
    assertThat(storedGrants()).isZero();
  }

  @Test
  void aTokenIsFoundWithoutReadingAllGrants() {
    grants(10_000, "now()+interval '30 minutes'");
    db.execute("VACUUM ANALYZE g_oauth_authorization");
    var app = app(this.wiki);
    String token = app.tokensFor(signIn(this.alice)).access();

    var info = withinQueries(6, () -> app.userInfo(token));

    assertThat(OAuthApp.json(info)).containsEntry("sub", this.alice.id());
    assertThat(pagesReadOf("%g_oauth_authorization%")).isBetween(1L, 40L);
  }

  private void grants(int count, String expiresAt) {
    db.update(
        """
        INSERT INTO g_oauth_authorization(authorization_id,revision,user_id,client_uid,token_hashes,payload,expires_at)
        SELECT n::text,gen_random_uuid(),?,?,ARRAY[encode(sha256(n::text::bytea),'hex')],''::bytea,%s
        FROM generate_series(1,%d) n
        """
            .formatted(expiresAt, count),
        this.alice.uuid(),
        this.wiki.uuid());
  }

  private long pagesReadOf(String statement) {
    return db.queryForObject(
        """
        SELECT sum(shared_blks_hit+shared_blks_read)::bigint FROM measurements.pg_stat_statements
        WHERE query LIKE ? AND query NOT LIKE '%measurements%' AND query ILIKE 'select%'
        """,
        Long.class, statement);
  }
}
