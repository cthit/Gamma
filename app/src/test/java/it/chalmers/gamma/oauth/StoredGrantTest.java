package it.chalmers.gamma.oauth;

import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.testing.Browser;
import it.chalmers.gamma.testing.Given;
import it.chalmers.gamma.testing.Person;
import java.nio.charset.StandardCharsets;
import java.security.Principal;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.postgresql.util.PGobject;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.oauth2.server.authorization.OAuth2Authorization;
import org.springframework.security.oauth2.server.authorization.OAuth2AuthorizationCode;

/** Codes and tokens in the database: what a thief of it could read, and what a forger could do. */
class StoredGrantTest extends OAuthTest {

  private Person alice;
  private Browser browser;
  private Given.Client wiki;
  private OAuthApp app;

  @BeforeEach
  void aliceApprovedTheClient() {
    this.alice = given.member("alice");
    this.browser = signIn(this.alice);
    this.wiki = given.officialClient("Wiki");
    this.app = appWithEmail(this.wiki);
  }

  @Test
  void neitherTokensNorThePersonCanBeReadFromTheDatabase() {
    String state = this.app.askForConsent(this.browser).get("state");
    assertDatabaseDoesNotContain(state, OAuthApp.STATE);
    String code = this.app.code(this.app.approve(this.browser, state));
    assertDatabaseDoesNotContain(code, state);
    var tokens = this.app.tokens(this.app.exchange(code));

    assertDatabaseDoesNotContain(
        tokens.access(), tokens.id(), code, state, this.alice.email(), "OAuth2Authorization");
  }

  @Test
  void aGrantLastsAnHourFromItsLastUse() {
    String code = this.app.codeFor(this.browser);
    assertThat(lifetime()).isBetween(Duration.ofMinutes(59), Duration.ofMinutes(60));
    db.update("UPDATE g_oauth_authorization SET expires_at=now()+interval '1 minute'");

    this.app.tokens(this.app.exchange(code));

    assertThat(lifetime()).isBetween(Duration.ofMinutes(59), Duration.ofMinutes(60));
  }

  @Test
  void anExpiredGrantIsWorthNothing() {
    String token = this.app.tokensFor(this.browser).access();
    String code = this.app.codeFor(this.browser);
    db.update("UPDATE g_oauth_authorization SET expires_at=now()");

    assertThat(this.app.userInfo(token).status()).isEqualTo(401);
    assertRefusedGrant(this.app.exchange(code));
  }

  @Test
  void anExpiredQuestionCannotBeAnswered() {
    String state = this.app.askForConsent(this.browser).get("state");
    db.update("UPDATE g_oauth_authorization SET expires_at=now()");

    assertRefusedWithoutRedirect(this.app.approve(this.browser, state));
    assertThat(approved(this.alice, this.wiki)).isFalse();
  }

  @Test
  void aDamagedGrantCountsAsMissingAndLeavesTheOthersAlone() {
    String code = this.app.codeFor(this.browser);
    db.update("UPDATE g_oauth_authorization SET payload='damaged'");
    String other = this.app.codeFor(this.browser);

    assertRefusedGrant(this.app.exchange(code));
    assertThat(this.app.exchange(other).status()).isEqualTo(200);
  }

  @Test
  void aShortenedGrantCountsAsMissing() {
    String code = this.app.codeFor(this.browser);
    db.update("UPDATE g_oauth_authorization SET payload=substring(payload FROM 1 FOR 5)");

    assertRefusedGrant(this.app.exchange(code));
  }

  @Test
  void aGrantCannotBeGivenToAnotherAccount() {
    String token = this.app.tokensFor(this.browser).access();
    var eve = given.member("evelyn");
    given.approval(eve, this.wiki);

    db.update("UPDATE g_oauth_authorization SET user_id=?", eve.uuid());

    assertThat(this.app.userInfo(token).status()).isEqualTo(401);
  }

  @Test
  void aGrantCannotBeGivenToAnotherClient() {
    String token = this.app.tokensFor(this.browser).access();
    var other = given.officialClient("Calendar");
    given.approval(this.alice, other);

    db.update("UPDATE g_oauth_authorization SET client_uid=?", other.uuid());

    assertThat(this.app.userInfo(token).status()).isEqualTo(401);
  }

  @Test
  void theContentOfAGrantCannotBePutIntoAnother() {
    String token = this.app.tokensFor(signIn(given.member("evelyn"))).access();
    String code = this.app.codeFor(this.browser);

    db.update(
        """
        UPDATE g_oauth_authorization target SET payload=source.payload, revision=source.revision
        FROM g_oauth_authorization source
        WHERE target.user_id<>? AND source.user_id=?
        """,
        this.alice.uuid(),
        this.alice.uuid());

    assertThat(this.app.userInfo(token).status()).isEqualTo(401);
    assertThat(this.app.exchange(code).status()).isEqualTo(200);
  }

  @Test
  void theContentOfAnOlderWriteCannotBePutBack() {
    String code = this.app.codeFor(this.browser);
    var beforeUse = db.queryForObject("SELECT payload FROM g_oauth_authorization", byte[].class);
    this.app.tokens(this.app.exchange(code));

    db.update("UPDATE g_oauth_authorization SET payload=?", (Object) beforeUse);

    assertRefusedGrant(this.app.exchange(code));
  }

  @Test
  void aTokenIsOnlyFoundInTheGrantItBelongsTo() {
    String code = this.app.codeFor(this.browser);
    this.app.codeFor(signIn(given.member("evelyn")));
    db.update(
        """
        UPDATE g_oauth_authorization SET token_hashes=(
          SELECT token_hashes FROM g_oauth_authorization WHERE user_id=?)
        """,
        this.alice.uuid());

    assertRefusedGrant(this.app.exchange(code));

    db.update("DELETE FROM g_oauth_authorization WHERE user_id=?", this.alice.uuid());
    assertRefusedGrant(this.app.exchange(code));
    assertThat(storedGrants()).isOne();
  }

  @Test
  void aRunningUpgradeKeepsTheGrantsThatWereStoredBefore() throws Exception {
    String code = this.app.codeFor(this.browser);
    String token = this.app.tokens(this.app.exchange(code)).access();
    var grant = stored();
    db.update("DELETE FROM g_oauth_authorization");

    assertThat(this.app.userInfo(token).status()).isEqualTo(401);
    store(
        grant,
        grant.getId(),
        GrantPayload.hash("code", code),
        GrantPayload.hash("access_token", token));

    assertThat(this.app.userInfo(token).status()).isEqualTo(200);
    assertRefusedGrant(this.app.exchange(code));
  }

  @Test
  void aGrantIsFoundByItsStateCodeAndTokens() throws Exception {
    String state = this.app.askForConsent(this.browser).get("state");
    assertThat(hashes()).containsExactly(GrantPayload.hash("state", state));
    String code = this.app.code(this.app.approve(this.browser, state));
    assertThat(hashes()).containsExactly(GrantPayload.hash("code", code));

    var tokens = this.app.tokens(this.app.exchange(code));

    assertThat(hashes())
        .containsExactlyInAnyOrder(
            GrantPayload.hash("code", code),
            GrantPayload.hash("access_token", tokens.access()),
            GrantPayload.hash("oidc", tokens.id()));
  }

  @Test
  void aGrantRemembersHowAliceSignedInButNoPassword() throws Exception {
    this.app.codeFor(this.browser);

    Authentication signIn = stored().getAttribute(Principal.class.getName());

    assertThat(signIn.getName()).isEqualTo(this.alice.id());
    assertThat(signIn.getCredentials()).isNull();
    assertThat(((UserDetails) signIn.getPrincipal()).getPassword()).isEmpty();
    assertThat(signIn.getAuthorities())
        .extracting("authority")
        .containsExactlyInAnyOrder("FACTOR_PASSWORD", "FACTOR_EMAIL", "SESSION_GENERATION_0");
  }

  @Test
  void aCodeWorksForFiveMinutes() throws Exception {
    String code = this.app.codeFor(this.browser);
    var grant = stored();
    var issued = grant.getToken(OAuth2AuthorizationCode.class).getToken();
    assertThat(Duration.between(issued.getIssuedAt(), issued.getExpiresAt()))
        .isEqualTo(Duration.ofMinutes(5));
    var now = Instant.now();
    var expired =
        OAuth2Authorization.from(grant)
            .token(new OAuth2AuthorizationCode(code, now.minusSeconds(301), now.minusSeconds(1)))
            .build();
    db.update("DELETE FROM g_oauth_authorization");
    store(expired, grant.getId(), GrantPayload.hash("code", code));

    assertRefusedGrant(this.app.exchange(code));
  }

  @Test
  void aGrantWithRubbishInsideCountsAsMissing() throws Exception {
    String code = this.app.codeFor(this.browser);

    for (byte[] rubbish :
        new byte[][] {{1, 2, 3}, GrantPayload.serialize("text"), new byte[(1 << 20) + 1]}) {
      replaceContent(rubbish);
      assertRefusedGrant(this.app.exchange(code));
    }
  }

  @Test
  void aGrantWithClassesFromElsewhereInsideIsNotRead() throws Exception {
    String code = this.app.codeFor(this.browser);
    var grant = stored();

    replaceContent(
        GrantPayload.serialize(
            OAuth2Authorization.from(grant).attribute("extra", new PGobject()).build()));
    assertRefusedGrant(this.app.exchange(code));

    replaceContent(
        GrantPayload.serialize(OAuth2Authorization.from(grant).attribute("extra", "text").build()));
    assertThat(this.app.exchange(code).status()).isEqualTo(200);
  }

  private void assertDatabaseDoesNotContain(String... secrets) {
    String row =
        db.queryForObject("SELECT row_to_json(a)::text FROM g_oauth_authorization a", String.class);
    var payload = db.queryForObject("SELECT payload FROM g_oauth_authorization", byte[].class);
    assertThat(row).doesNotContain(secrets);
    assertThat(new String(payload, StandardCharsets.ISO_8859_1)).doesNotContain(secrets);
  }

  private Duration lifetime() {
    return Duration.ofSeconds(
        db.queryForObject(
            "SELECT ceil(extract(epoch FROM expires_at-now())) FROM g_oauth_authorization",
            Long.class));
  }

  private String[] hashes() {
    return db.queryForObject(
        "SELECT token_hashes FROM g_oauth_authorization",
        (row, n) -> (String[]) row.getArray(1).getArray());
  }

  private OAuth2Authorization stored() throws Exception {
    var row = db.queryForMap("SELECT revision,payload FROM g_oauth_authorization");
    byte[] content =
        new GrantPayload(db).decrypt((UUID) row.get("revision"), (byte[]) row.get("payload"));
    return (OAuth2Authorization) GrantPayload.deserialize(content);
  }

  private void store(OAuth2Authorization grant, String id, String... hashes) throws Exception {
    var revision = UUID.randomUUID();
    db.update(
        """
        INSERT INTO g_oauth_authorization(authorization_id,revision,user_id,client_uid,token_hashes,payload,expires_at)
        VALUES(?,?,?,?,?,?,now()+interval '1 hour')
        """,
        id,
        revision,
        this.alice.uuid(),
        this.wiki.uuid(),
        hashes,
        new GrantPayload(db).encrypt(revision, GrantPayload.serialize(grant)));
  }

  private void replaceContent(byte[] content) throws Exception {
    var revision = UUID.randomUUID();
    db.update(
        "UPDATE g_oauth_authorization SET revision=?,payload=?",
        revision,
        new GrantPayload(db).encrypt(revision, content));
  }
}
