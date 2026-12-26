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
import it.chalmers.gamma.testing.Browser;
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

    var last = enterPassword(from(ADDRESS), alice);
    var tooMany = enterPassword(from(ADDRESS), alice);
    var elsewhere = enterPassword(from("203.0.113.8"), alice);

    assertThat(path(last)).isEqualTo("/");
    assertThat(path(tooMany)).isEqualTo("/login?throttle=true");
    assertThat(path(elsewhere)).isEqualTo("/");
  }

  @Test
  void overTheLimitNothingIsChecked() {
    var alice = memberWithTotp("alice");
    recoveryKey(alice);
    var phone = given.passkey(given.member("bruno"));
    var nobody = from(ADDRESS);
    var signingIn = from(ADDRESS);
    enterPassword(signingIn, alice);
    throttle(KEY, 50);

    var password = enterPassword(nobody, alice);
    var encoded = nobody.post("/%6Cogin", "username", alice.cid(), "password", Given.PASSWORD);
    var passkey = phone.signIn(nobody);
    var recovery = nobody.post("/login/recovery", "username", "alice", "recoveryKey", RECOVERY_KEY);
    var app = enterTotp(signingIn, totp(TOTP_SECRET));
    var email = enterEmailCode(signingIn, "482913");

    assertThat(path(password)).isEqualTo("/login?throttle=true");
    assertThat(path(encoded)).isEqualTo("/login?throttle=true");
    assertThat(path(passkey)).isEqualTo("/login?throttle=true");
    assertThat(path(recovery)).isEqualTo("/login/recovery?throttle");
    assertThat(path(app)).isEqualTo("/login/totp?throttle");
    assertThat(path(email)).isEqualTo("/login/email?throttle");
    assertThat(isSignedIn(nobody)).isFalse();
    assertThat(isSignedIn(signingIn)).isFalse();
    assertThat(path(enterPassword(browser(), alice))).isEqualTo("/");
    assertThat(nobody.get("/login?throttle=true").status()).isEqualTo(200);
  }

  @Test
  void someoneWhoConfirmsGoesBackToTheConfirmPage() {
    var alice = given.member("alice");
    var phone = given.passkey(alice);
    var browser = signedInEarlier(alice).with("X-Forwarded-For", ADDRESS);
    throttle(KEY, 50);

    var password = enterPassword(browser, alice);
    var passkey = phone.signIn(browser);
    var withoutSession =
        from(ADDRESS)
            .post("/login", "username", "alice", "password", Given.PASSWORD, "confirming", "");

    assertThat(path(password)).isEqualTo("/login/confirm?throttle");
    assertThat(path(passkey)).isEqualTo("/login/confirm?throttle");
    assertThat(path(withoutSession)).isEqualTo("/login/confirm?throttle");
    assertThat(isSignedIn(browser)).isTrue();
  }

  @Test
  void theRightCodeDoesNotCount() {
    var alice = memberWithTotp("alice");
    var bruno = given.member("bruno");
    var app = from(ADDRESS);
    var email = from(ADDRESS);
    enterPassword(app, alice);
    enterPassword(email, bruno);
    nextEmailCode(email, bruno, "482913", Duration.ZERO);
    email.get("/login/email");
    assertThat(throttle(KEY)).isEqualTo("2");

    enterTotp(app, "wrong");
    enterEmailCode(email, "wrong");
    assertThat(throttle(KEY)).isEqualTo("4");

    enterTotp(app, totp(TOTP_SECRET));
    enterEmailCode(email, "482913");
    assertThat(throttle(KEY)).isEqualTo("4");
    assertThat(isSignedIn(app)).isTrue();
    assertThat(isSignedIn(email)).isTrue();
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

    enterTotp(withPassword(alice), totp(TOTP_SECRET));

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

    assertThat(path(enterPassword(from(ADDRESS), alice))).isEqualTo("/");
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
    db.update("INSERT INTO g_allow_list(cid,created_at) VALUES('newcid',now())");
    throttle("email:" + ADDRESS, 5);

    var reset =
        inBackground(() ->
            from(ADDRESS)
                .rpc(PasswordResetServiceRpc.class)
                .requestPasswordReset(
                    RequestPasswordResetRequest.newBuilder().setCidOrEmail("alice").build()));
    var activation =
        inBackground(() ->
            from(ADDRESS)
                .rpc(RegistrationServiceRpc.class)
                .activateCid(ActivateCidRequest.newBuilder().setCid("newcid").build()));
    reset.answer();
    activation.answer();

    assertThat(throttle("email:" + ADDRESS)).isEqualTo("7");
    assertThat(mailTo(alice.email())).isEmpty();
    assertThat(mailTo("newcid@chalmers.se")).isEmpty();
    assertThat(db.queryForObject("SELECT count(*) FROM g_password_reset", Integer.class)).isZero();
  }

  private void changeEmail(Person person, String email) {
    signIn(person)
        .with("X-Forwarded-For", ADDRESS)
        .rpc(MeServiceRpc.class)
        .requestEmailChange(
            RequestEmailChangeRequest.newBuilder()
                .setNewEmail(email)
                .setCurrentPassword(Given.PASSWORD)
                .build());
  }

  private Browser from(String address) {
    return browser().with("X-Forwarded-For", address);
  }

  private Page wrongPassword() {
    return from(ADDRESS).post("/login", "username", "nobody", "password", "wrong");
  }

  private Duration ttl() {
    return Duration.ofSeconds(redis.getExpire("throttle:" + KEY));
  }
}
