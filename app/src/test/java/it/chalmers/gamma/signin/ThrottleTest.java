package it.chalmers.gamma.signin;

import static java.util.stream.Collectors.toMap;
import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.rpc.v1.ActivateCidRequest;
import it.chalmers.gamma.rpc.v1.DeleteThrottlingKeyRequest;
import it.chalmers.gamma.rpc.v1.ListThrottlingKeysRequest;
import it.chalmers.gamma.rpc.v1.ListThrottlingKeysResponse;
import it.chalmers.gamma.rpc.v1.MeServiceRpc;
import it.chalmers.gamma.rpc.v1.PasswordResetServiceRpc;
import it.chalmers.gamma.rpc.v1.RegistrationServiceRpc;
import it.chalmers.gamma.rpc.v1.RequestEmailChangeRequest;
import it.chalmers.gamma.rpc.v1.RequestPasswordResetRequest;
import it.chalmers.gamma.rpc.v1.ThrottlingKey;
import it.chalmers.gamma.rpc.v1.ThrottlingServiceRpc;
import it.chalmers.gamma.testing.Given;
import it.chalmers.gamma.testing.Page;
import it.chalmers.gamma.testing.Person;
import java.time.Duration;
import org.junit.jupiter.api.Test;

class ThrottleTest extends SignInTest {

  private static final String ADDRESS = "203.0.113.7";
  private static final String KEY = "login:" + ADDRESS;
  private static final Duration DAY = Duration.ofDays(1);

  @Test
  void anAddressSignsInFiftyTimesADay() {
    var alice = given.member("alice");
    throttle(KEY, 49);

    var last = enterPassword(browser().at(ADDRESS), alice);
    var tooMany = enterPassword(browser().at(ADDRESS), alice);
    var elsewhere = enterPassword(browser().at("203.0.113.8"), alice);

    assertThat(last.path()).isEqualTo("/");
    assertThat(tooMany.path()).isEqualTo("/login?throttle=true");
    assertThat(elsewhere.path()).isEqualTo("/");
  }

  @Test
  void overTheLimitNothingIsChecked() {
    var alice = memberWithTotp("alice");
    given.recoveryKey(alice);
    var phone = given.passkey(given.member("bruno"));
    var nobody = browser().at(ADDRESS);
    var signingIn = browser().at(ADDRESS);
    enterPassword(signingIn, alice);
    throttle(KEY, 50);

    var password = enterPassword(nobody, alice);
    var encoded = nobody.post("/%6Cogin", "username", alice.cid(), "password", Given.PASSWORD);
    var passkey = phone.signIn(nobody);
    var recovery =
        nobody.post("/login/recovery", "username", "alice", "recoveryKey", Given.RECOVERY_KEY);
    var app = enterTotp(signingIn, totp(Given.TOTP_SECRET));
    var email = enterEmailCode(signingIn, "482913");

    assertThat(password.path()).isEqualTo("/login?throttle=true");
    assertThat(encoded.path()).isEqualTo("/login?throttle=true");
    assertThat(passkey.path()).isEqualTo("/login?throttle=true");
    assertThat(recovery.path()).isEqualTo("/login/recovery?throttle");
    assertThat(app.path()).isEqualTo("/login/totp?throttle");
    assertThat(email.path()).isEqualTo("/login/email?throttle");
    assertThat(nobody.isSignedIn()).isFalse();
    assertThat(signingIn.isSignedIn()).isFalse();
    assertThat(enterPassword(browser(), alice).path()).isEqualTo("/");
    assertThat(nobody.get("/login?throttle=true").status()).isEqualTo(200);
  }

  @Test
  void someoneWhoConfirmsGoesBackToTheConfirmPage() {
    var alice = given.member("alice");
    var phone = given.passkey(alice);
    var browser = signedInEarlier(alice).at(ADDRESS);
    throttle(KEY, 50);

    var password = enterPassword(browser, alice);
    var passkey = phone.signIn(browser);
    var withoutSession =
        browser()
            .at(ADDRESS)
            .post("/login", "username", "alice", "password", Given.PASSWORD, "confirming", "");

    assertThat(password.path()).isEqualTo("/login/confirm?throttle");
    assertThat(passkey.path()).isEqualTo("/login/confirm?throttle");
    assertThat(withoutSession.path()).isEqualTo("/login/confirm?throttle");
    assertThat(browser.isSignedIn()).isTrue();
  }

  @Test
  void theRightCodeDoesNotCount() {
    var alice = memberWithTotp("alice");
    var bruno = given.member("bruno");
    var app = browser().at(ADDRESS);
    var email = browser().at(ADDRESS);
    enterPassword(app, alice);
    enterPassword(email, bruno);
    nextEmailCode(email, bruno, "482913", Duration.ZERO);
    email.get("/login/email");
    assertThat(throttle(KEY)).isEqualTo("2");

    enterTotp(app, "wrong");
    enterEmailCode(email, "wrong");
    assertThat(throttle(KEY)).isEqualTo("4");

    enterTotp(app, totp(Given.TOTP_SECRET));
    enterEmailCode(email, "482913");
    assertThat(throttle(KEY)).isEqualTo("4");
    assertThat(app.isSignedIn()).isTrue();
    assertThat(email.isSignedIn()).isTrue();
  }

  @Test
  void theDayBeginsWithTheFirstAttempt() {
    wrongPassword();
    assertThat(ttl()).isBetween(DAY.minusMinutes(1), DAY);

    redis.expire("throttle:" + KEY, Duration.ofMinutes(5));
    wrongPassword();

    assertThat(throttle(KEY)).isEqualTo("2");
    assertThat(ttl()).isLessThanOrEqualTo(Duration.ofMinutes(5));
  }

  @Test
  void aCounterThatWouldNeverEndGetsADay() {
    redis.opsForValue().set("throttle:" + KEY, "3");

    wrongPassword();

    assertThat(throttle(KEY)).isEqualTo("4");
    assertThat(ttl()).isBetween(DAY.minusMinutes(1), DAY);
  }

  @Test
  void aCounterThatIsBackAtNothingIsGone() {
    var alice = memberWithTotp("alice");

    enterTotp(withPassword(alice), totp(Given.TOTP_SECRET));

    assertThat(redis.hasKey("throttle:totp:" + alice.id())).isFalse();
  }

  @Test
  void adminsSeeEveryCounterOnceAndNothingElse() {
    var throttling = signIn(given.admin("adam")).rpc(ThrottlingServiceRpc.class);
    redis.delete(redis.keys("throttle:*"));
    assertThat(throttling.listThrottlingKeys(ListThrottlingKeysRequest.getDefaultInstance()))
        .isEqualTo(ListThrottlingKeysResponse.getDefaultInstance());
    redis.opsForValue().set("something:else", "1");
    for (int i = 0; i < 600; i++) throttle("login:" + i, i + 1);

    var keys =
        throttling.listThrottlingKeys(ListThrottlingKeysRequest.getDefaultInstance()).getKeysList();

    assertThat(keys).hasSize(600);
    assertThat(keys.stream().collect(toMap(ThrottlingKey::getKey, ThrottlingKey::getValue)))
        .containsEntry("login:0", "1")
        .containsEntry("login:599", "600")
        .hasSize(600);
  }

  @Test
  void anAdminLiftsALimit() {
    var alice = given.member("alice");
    throttle(KEY, 50);
    var throttling = signIn(given.admin("adam")).rpc(ThrottlingServiceRpc.class);

    throttling.deleteThrottlingKey(DeleteThrottlingKeyRequest.newBuilder().setKey(KEY).build());

    assertThat(enterPassword(browser().at(ADDRESS), alice).path()).isEqualTo("/");
  }

  @Test
  void anAddressHasFiveLinksMailedADay() {
    var alice = given.member("alice");
    var bruno = given.member("bruno");
    throttle("email:" + ADDRESS, 4);

    changeEmail(alice, "alice.new@example.org");
    var tooMany = refused(() -> changeEmail(bruno, "bruno.new@example.org"));

    assertThat(mailTo("alice.new@example.org")).hasSize(1);
    assertThat(tooMany.text())
        .isEqualTo("Too many email change requests, please try again tomorrow");
    assertThat(mailTo("bruno.new@example.org")).isEmpty();
    assertThat(throttle("email:" + ADDRESS)).isEqualTo("6");
  }

  @Test
  void everyKindOfMailedLinkCountsForTheAddress() {
    var alice = given.member("alice");
    given.allowed("newcid");
    throttle("email:" + ADDRESS, 5);

    browser()
        .at(ADDRESS)
        .rpc(PasswordResetServiceRpc.class)
        .requestPasswordReset(
            RequestPasswordResetRequest.newBuilder().setCidOrEmail("alice").build());
    browser()
        .at(ADDRESS)
        .rpc(RegistrationServiceRpc.class)
        .activateCid(ActivateCidRequest.newBuilder().setCid("newcid").build());

    assertThat(throttle("email:" + ADDRESS)).isEqualTo("7");
    assertThat(mailTo(alice.email())).isEmpty();
    assertThat(mailTo("newcid@chalmers.se")).isEmpty();
    assertThat(count("g_password_reset")).isZero();
  }

  private void changeEmail(Person person, String email) {
    signIn(person)
        .at(ADDRESS)
        .rpc(MeServiceRpc.class)
        .requestEmailChange(
            RequestEmailChangeRequest.newBuilder()
                .setNewEmail(email)
                .setCurrentPassword(Given.PASSWORD)
                .build());
  }

  private Page wrongPassword() {
    return browser().at(ADDRESS).post("/login", "username", "nobody", "password", "wrong");
  }

  private Duration ttl() {
    return Duration.ofSeconds(redis.getExpire("throttle:" + KEY));
  }
}
