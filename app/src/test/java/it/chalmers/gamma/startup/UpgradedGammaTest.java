package it.chalmers.gamma.startup;

import static it.chalmers.gamma.startup.OldDatabase.ALICE;
import static it.chalmers.gamma.startup.OldDatabase.CLIENT;
import static it.chalmers.gamma.startup.OldDatabase.GROUP;
import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.rpc.v1.AcceptedClientsServiceRpc;
import it.chalmers.gamma.rpc.v1.ActivateCidRequest;
import it.chalmers.gamma.rpc.v1.GetAcceptedClientsRequest;
import it.chalmers.gamma.rpc.v1.GetMeRequest;
import it.chalmers.gamma.rpc.v1.GetPasswordResetRequest;
import it.chalmers.gamma.rpc.v1.MeServiceRpc;
import it.chalmers.gamma.rpc.v1.PasswordResetServiceRpc;
import it.chalmers.gamma.rpc.v1.RegistrationServiceRpc;
import it.chalmers.gamma.testing.Browser;
import it.chalmers.gamma.testing.GammaTest;
import it.chalmers.gamma.testing.Given;
import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;

/** A Gamma that starts on the database of version 18 and upgrades it. It starts once. */
class UpgradedGammaTest extends GammaTest {

  private static final String RESET = "resetlinkfromversion18";

  private static JdbcTemplate old;
  private static AnotherGamma gamma;

  @BeforeEach
  void upgrade() throws IOException {
    if (gamma != null) return;
    old = OldDatabase.with("upgrade-v18.sql");
    old.update(
        "UPDATE g_user SET password=? WHERE cid='alice'",
        PasswordEncoderFactories.createDelegatingPasswordEncoder().encode(Given.PASSWORD));
    old.update("UPDATE g_user SET cid='admin' WHERE cid='bruno'");
    OldDatabase.resetLink(old, RESET, "alice");
    gamma =
        new AnotherGamma(
            old,
            redis.getConnectionFactory(),
            "application.production=false",
            "application.admin-setup=true",
            "application.data-deletion.digest-cron=* * * * * *");
  }

  @AfterAll
  static void stop() {
    if (gamma != null) gamma.close();
    gamma = null;
  }

  @Test
  void aLockedAccountThatIsCalledAdminDoesNotBecomeAdministratorAndNoOtherIsMade() {
    assertThat(gamma.browser().get("/login").status()).isEqualTo(200);

    assertThat(old.queryForList("SELECT cid FROM g_user ORDER BY cid", String.class))
        .containsExactly("admin", "alice");
    assertThat(old.queryForList("SELECT user_id FROM g_admin_user")).isEmpty();
  }

  @Test
  void aMemberSignsInAndFindsTheirGroupAndClient() {
    var alice = signInWithTheOldPassword();

    var me = alice.rpc(MeServiceRpc.class).getMe(GetMeRequest.getDefaultInstance());
    var clients =
        alice
            .rpc(AcceptedClientsServiceRpc.class)
            .getAcceptedClients(GetAcceptedClientsRequest.getDefaultInstance());

    assertThat(me.getId()).isEqualTo(ALICE.toString());
    assertThat(me.getMembershipsList())
        .extracting(membership -> membership.getGroupId())
        .containsExactly(GROUP.toString());
    assertThat(clients.getAcceptedClientsList())
        .extracting(client -> client.getClientUid() + " " + client.getName())
        .containsExactly(CLIENT + " Demo");
    assertThat(clients.getClientOwnersList())
        .extracting(owner -> owner.getEmail())
        .containsExactly("bruno@example.org");
  }

  @Test
  void aClientStillSignsInItsUsersWithoutAskingAgain() {
    var alice = signInWithTheOldPassword();

    var answer =
        alice.get(
            "/oauth2/authorize?response_type=code&client_id=GAMMALEGACYCLIENT1234567890123"
                + "&redirect_uri=https://example.org/callback&scope=openid%20profile%20email&state=s");

    assertThat(answer.status()).isEqualTo(302);
    assertThat(answer.location()).startsWith("https://example.org/callback?code=");
  }

  @Test
  void aLinkToChooseANewPasswordStillWorks() {
    var link =
        gamma
            .browser()
            .rpc(PasswordResetServiceRpc.class)
            .getPasswordReset(GetPasswordResetRequest.newBuilder().setToken(RESET).build());

    assertThat(link.getValid()).isTrue();
  }

  /** Other tests set the time much shorter, so this is the only one that sees the default. */
  @Test
  void whetherACidMayRegisterIsHiddenForThreeSeconds() {
    var registration = gamma.browser().rpc(RegistrationServiceRpc.class);
    var start = Instant.now();

    registration.activateCid(ActivateCidRequest.newBuilder().setCid("nobody").build());

    assertThat(Duration.between(start, Instant.now())).isGreaterThan(Duration.ofSeconds(3));
  }

  @Test
  void theDailyEmailIsMadeAndSentByItself() {
    var received = new CompletableFuture<Void>();
    gamma.onMailTo("daily@example.org", mail -> received.complete(null));

    recipient("daily@example.org");

    assertThat(received).succeedsWithin(Duration.ofSeconds(20));
  }

  @Test
  void aSlowMailServerDoesNotHoldUpOtherJobs() {
    var asked = new CompletableFuture<Void>();
    var answer = new CompletableFuture<Void>();
    gamma.onMailTo(
        "slow@example.org",
        mail -> {
          asked.complete(null);
          answer.join();
        });
    recipient("slow@example.org");
    assertThat(asked).succeedsWithin(Duration.ofSeconds(20));

    old.update("INSERT INTO g_session_cleanup(user_id) VALUES(gen_random_uuid())");

    try {
      var deadline = Instant.now().plusSeconds(10);
      while (cleanups() > 0 && Instant.now().isBefore(deadline)) {
        old.execute("SELECT pg_sleep(0.05)");
      }
      assertThat(cleanups()).isZero();
    } finally {
      answer.complete(null);
    }
  }

  private static int cleanups() {
    return old.queryForObject("SELECT count(*) FROM g_session_cleanup", Integer.class);
  }

  private static void recipient(String email) {
    old.update("INSERT INTO g_data_deletion_recipient(email,created_at) VALUES(?,now())", email);
  }

  private static Browser signInWithTheOldPassword() {
    var code = new CompletableFuture<String>();
    gamma.onMailTo(
        "alice@example.org", mail -> code.complete(mail.replaceAll("(?s).*?(\\d{6}).*", "$1")));
    var browser = gamma.browser();
    browser.post("/login", "username", "alice", "password", Given.PASSWORD);
    browser.get("/login/email");
    browser.post("/login/email", "code", code.orTimeout(20, TimeUnit.SECONDS).join());
    return browser;
  }
}
