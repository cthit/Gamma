package it.chalmers.gamma.startup;

import static it.chalmers.gamma.startup.OldDatabase.ALICE;
import static it.chalmers.gamma.startup.OldGrants.accessToken;
import static it.chalmers.gamma.startup.OldGrants.codeOf;
import static it.chalmers.gamma.startup.OldGrants.idToken;
import static it.chalmers.gamma.startup.OldGrants.state;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import it.chalmers.gamma.testing.Browser;
import it.chalmers.gamma.testing.Given;
import it.chalmers.gamma.testing.Page;
import java.net.http.HttpRequest.BodyPublishers;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.stream.IntStream;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.oauth2.server.authorization.OAuth2Authorization;
import org.testcontainers.containers.GenericContainer;

/**
 * Version 18 kept what clients had been given in Redis. The first start after the upgrade moves it
 * to the database, so that people do not notice the upgrade.
 */
class OldGrantsTest {

  private static final OldGrants.Client DEMO =
      new OldGrants.Client(OldDatabase.CLIENT, "GAMMALEGACYCLIENT1234567890123");

  private static final OldGrants.Client NOT_APPROVED =
      new OldGrants.Client(UUID.randomUUID(), "GAMMALEGACYCLIENT4567890123456");

  private static final String SECRET = "secret-of-the-app";

  /** Not the shared one, because a test makes it fail. */
  private static final GenericContainer<?> REDIS =
      new GenericContainer<>("redis:5.0").withExposedPorts(6379);

  private static LettuceConnectionFactory connections;

  private StringRedisTemplate redis;
  private OldGrants grants;
  private JdbcTemplate db;

  @BeforeAll
  static void startRedis() {
    REDIS.start();
    var address = new RedisStandaloneConfiguration(REDIS.getHost(), REDIS.getMappedPort(6379));
    address.setDatabase(1);
    connections = new LettuceConnectionFactory(address);
    connections.afterPropertiesSet();
    connections.start();
  }

  @AfterAll
  static void stopRedis() {
    connections.destroy();
    REDIS.stop();
  }

  @BeforeEach
  void version18() {
    this.redis = new StringRedisTemplate(connections);
    this.redis.execute(
        (RedisCallback<Void>)
            connection -> {
              connection.serverCommands().flushDb();
              return null;
            });
    this.grants = new OldGrants(this.redis);
    this.db = OldDatabase.with("upgrade-v18.sql");
    var bcrypt = new BCryptPasswordEncoder();
    this.db.update("UPDATE g_user SET locked=false");
    this.db.update(
        "UPDATE g_user SET password=? WHERE user_id=?",
        "{bcrypt}" + bcrypt.encode(Given.PASSWORD),
        ALICE);
    this.db.update("UPDATE g_client SET client_secret=?", "{bcrypt}" + bcrypt.encode(SECRET));
    this.db.update(
        """
        INSERT INTO g_client(client_uid,client_id,client_secret,redirect_uri,pretty_name,created_at,description,official,created_by)
        SELECT ?,?,client_secret,redirect_uri,'Not approved',now(),description,official,created_by FROM g_client
        """,
        NOT_APPROVED.uid(),
        NOT_APPROVED.clientId());
    this.db.update(
        "INSERT INTO g_client_scope(client_uid,scope,created_at) SELECT ?,scope,now() FROM g_client_scope",
        NOT_APPROVED.uid());
  }

  @Test
  void aClientKeepsItsAccessUntilItWouldHaveEnded() throws Exception {
    var grant = OldGrants.tokens(ALICE, DEMO);
    this.grants.put(grant);

    try (var gamma = start()) {
      var info = userInfo(gamma, grant);

      assertThat(info.status()).as(info.body()).isEqualTo(200);
      assertThat(info.body())
          .contains("\"sub\":\"" + ALICE + "\"", "\"cid\":\"alice\"", "\"alice@example.org\"");
      assertThat(remaining()).isBetween(Duration.ofMinutes(3), OldGrants.LIFETIME);
      assertThat(isFoundBy("oidc:" + idToken(grant))).isTrue();
      assertThat(exchange(gamma, DEMO, codeOf(grant)).body()).contains("invalid_grant");
    }
  }

  @Test
  void aCodeCanStillBeExchanged() throws Exception {
    var grant = OldGrants.code(ALICE, DEMO);
    this.grants.put(grant);

    try (var gamma = start()) {
      var answer = exchange(gamma, DEMO, codeOf(grant));

      assertThat(answer.status()).as(answer.body()).isEqualTo(200);
    }
  }

  @Test
  void someoneOnTheConsentPageCanStillAnswer() throws Exception {
    var grant = OldGrants.question(ALICE, NOT_APPROVED);
    this.grants.put(grant);

    try (var gamma = start()) {
      var alice = signIn(gamma);

      var answer =
          alice.send(
              alice
                  .request("/oauth2/authorize")
                  .header("Content-Type", "application/x-www-form-urlencoded")
                  .POST(
                      BodyPublishers.ofString(
                          "client_id=%s&state=%s&scope=openid&scope=profile&scope=email"
                              .formatted(NOT_APPROVED.clientId(), state(grant))))
                  .build());

      assertThat(answer.location()).startsWith("https://example.org/callback?code=");
    }
  }

  @Test
  void whatNoLongerCountsOrCannotBeReadIsThrownAway() throws Exception {
    this.grants.put(OldGrants.code(ALICE, NOT_APPROVED));
    this.grants.put(OldGrants.tokens(ALICE, NOT_APPROVED));
    this.grants.put(
        OldGrants.question(
            ALICE, new OldGrants.Client(UUID.randomUUID(), "GAMMALEGACYCLIENT7890123456789")));
    this.grants.put(OldGrants.question(UUID.randomUUID(), DEMO));
    this.grants.put(OldGrants.question(bruno(), DEMO));
    this.db.update("UPDATE g_user SET locked=true WHERE user_id=?", bruno());
    this.grants.put("another-id", OldGrants.question(ALICE, DEMO));
    var withoutEnd = OldGrants.question(ALICE, DEMO);
    this.grants.put(withoutEnd);
    this.redis.persist("gamma-authorization:" + withoutEnd.getId());
    this.redis
        .opsForHash()
        .put("gamma-authorization:" + withoutEnd.getId() + ":phantom", "id", withoutEnd.getId());
    this.redis
        .opsForHash()
        .put("rawToken:state:" + state(withoutEnd) + ":phantom", "authorizationKey", "any");
    this.redis.opsForSet().add("gamma-authorization", "already-expired", "unreadable", "empty");
    this.redis.opsForHash().put("gamma-authorization:unreadable", "authorization", "rubbish");
    this.redis.expire("gamma-authorization:unreadable", OldGrants.LIFETIME);
    this.redis.opsForHash().put("gamma-authorization:empty", "id", "empty");
    this.redis.expire("gamma-authorization:empty", OldGrants.LIFETIME);
    this.redis.opsForValue().set("other:state", "unrelated");

    try (var gamma = start()) {
      assertThat(movedGrants()).isZero();
      assertRedisHasNoGrants();
      assertThat(this.redis.opsForValue().get("other:state")).isEqualTo("unrelated");
    }
  }

  @Test
  void thousandsOfExpiredOnesAreRemovedInSmallStepsAndTheLiveOnesMoved() throws Exception {
    this.grants.put(OldGrants.question(ALICE, DEMO));
    var expired = IntStream.range(0, 1200).mapToObj(i -> "expired-" + i).toArray(String[]::new);
    this.redis.opsForSet().add("gamma-authorization", expired);
    this.redis.opsForSet().add("rawToken", expired);
    this.redis.opsForHash().put("rawToken:expired-776", "authorizationKey", "missing");
    this.grants.put(OldGrants.question(ALICE, DEMO));
    this.redis.execute(
        (RedisCallback<Void>)
            connection -> {
              connection.serverCommands().resetConfigStats();
              return null;
            });

    try (var gamma = start()) {
      assertThat(movedGrants()).isEqualTo(2);
      assertRedisHasNoGrants();
      int keysPerId = 2;
      int maxKeysPerBatch = 512;
      int grantAndTokenIds = 2 * (expired.length + 2);
      int minimumBatches = Math.ceilDiv(grantAndTokenIds * keysPerId, maxKeysPerBatch);
      assertThat(unlinkCalls()).isBetween(minimumBatches, 30);
    }
  }

  @Test
  void aStartThatFailedHalfwayIsContinuedByTheNextWithoutChangingWhatWasMoved() throws Exception {
    var grant = OldGrants.tokens(ALICE, DEMO);
    this.grants.put(grant);

    refuseWrites(true);
    try {
      assertThatThrownBy(this::start).hasStackTraceContaining("NOREPLICAS");
    } finally {
      refuseWrites(false);
    }
    var moved = stored();
    assertThat(this.redis.hasKey("gamma-authorization:" + grant.getId())).isTrue();
    assertThat(upgradeIsPending()).isTrue();

    try (var gamma = start()) {
      assertThat(stored()).isEqualTo(moved);
      assertThat(upgradeIsPending()).isFalse();
      assertRedisHasNoGrants();
      assertThat(userInfo(gamma, grant).status()).isEqualTo(200);
    }
  }

  @Test
  void itIsOnlyDoneOnce() throws Exception {
    start().close();
    var grant = OldGrants.tokens(ALICE, DEMO);
    this.grants.put(grant);

    try (var gamma = start()) {
      assertThat(userInfo(gamma, grant).status()).isEqualTo(401);
      assertThat(movedGrants()).isZero();
      assertThat(this.redis.hasKey("gamma-authorization:" + grant.getId())).isTrue();
    }
  }

  @Test
  void anHourAfterTheMigrationNothingIsMovedButAllIsRemoved() throws Exception {
    this.grants.put(OldGrants.question(ALICE, DEMO));
    OldDatabase.upgrade(this.db).migrate();
    this.db.update("UPDATE g_oauth_upgrade SET deadline=now()-INTERVAL '1 second'");

    try (var gamma = start()) {
      assertThat(movedGrants()).isZero();
      assertRedisHasNoGrants();
      assertThat(upgradeIsPending()).isFalse();
    }
  }

  private AnotherGamma start() throws Exception {
    return new AnotherGamma(
        this.db,
        connections,
        "application.production=false",
        "application.admin-setup=false",
        "application.oauth2.signing-key=" + OldGrants.signingKey());
  }

  private static Browser signIn(AnotherGamma gamma) {
    var code = new CompletableFuture<String>();
    gamma.onMailTo(
        "alice@example.org", mail -> code.complete(mail.replaceAll("(?s).*?(\\d{6}).*", "$1")));
    var browser = gamma.browser();
    browser.post("/login", "username", "alice", "password", Given.PASSWORD);
    browser.get("/login/email");
    browser.post("/login/email", "code", code.orTimeout(20, TimeUnit.SECONDS).join());
    return browser;
  }

  private static Page userInfo(AnotherGamma gamma, OAuth2Authorization grant) {
    return gamma
        .browser()
        .with("Authorization", "Bearer " + accessToken(grant))
        .getJson("/oauth2/userinfo");
  }

  private static Page exchange(AnotherGamma gamma, OldGrants.Client client, String code) {
    return gamma
        .browser()
        .post(
            "/oauth2/token",
            "grant_type",
            "authorization_code",
            "code",
            code,
            "redirect_uri",
            "https://example.org/callback",
            "client_id",
            client.clientId(),
            "client_secret",
            SECRET);
  }

  private UUID bruno() {
    return this.db.queryForObject("SELECT user_id FROM g_user WHERE cid='bruno'", UUID.class);
  }

  private int movedGrants() {
    return this.db.queryForObject("SELECT count(*) FROM g_oauth_authorization", Integer.class);
  }

  private Map<String, Object> stored() {
    return this.db.queryForMap("SELECT revision,expires_at FROM g_oauth_authorization");
  }

  private Duration remaining() {
    return Duration.ofSeconds(
        this.db.queryForObject(
            "SELECT extract(epoch FROM expires_at-now())::bigint FROM g_oauth_authorization",
            Long.class));
  }

  private boolean isFoundBy(String token) {
    return this.db.queryForObject(
        "SELECT encode(sha256(?::bytea),'hex')=ANY(token_hashes) FROM g_oauth_authorization",
        Boolean.class,
        token);
  }

  private boolean upgradeIsPending() {
    return this.db.queryForObject("SELECT EXISTS(SELECT 1 FROM g_oauth_upgrade)", Boolean.class);
  }

  private void assertRedisHasNoGrants() {
    assertThat(this.redis.keys("gamma-authorization*")).isEmpty();
    assertThat(this.redis.keys("rawToken*")).isEmpty();
  }

  private int unlinkCalls() {
    String statistics =
        this.redis.execute(
            (RedisCallback<String>)
                connection ->
                    connection.serverCommands().info("commandstats").getProperty("cmdstat_unlink"));
    return Integer.parseInt(statistics.replaceFirst("calls=(\\d+),.*", "$1"));
  }

  /** Redis still answers questions then. */
  private void refuseWrites(boolean refuse) {
    this.redis.execute(
        (RedisCallback<Void>)
            connection -> {
              connection.serverCommands().setConfig("min-replicas-to-write", refuse ? "1" : "0");
              return null;
            });
  }
}
