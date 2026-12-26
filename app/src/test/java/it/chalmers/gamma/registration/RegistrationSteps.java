package it.chalmers.gamma.registration;

import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.rpc.v1.ActivateCidRequest;
import it.chalmers.gamma.rpc.v1.ActivationCodeServiceRpc;
import it.chalmers.gamma.rpc.v1.ConfirmRegistrationEmailRequest;
import it.chalmers.gamma.rpc.v1.ConfirmRegistrationEmailResponse;
import it.chalmers.gamma.rpc.v1.CreateAccountRequest;
import it.chalmers.gamma.rpc.v1.CreateAccountResponse;
import it.chalmers.gamma.rpc.v1.DeleteActivationCodeRequest;
import it.chalmers.gamma.rpc.v1.FinishPasswordResetRequest;
import it.chalmers.gamma.rpc.v1.GetEmailConfirmationRequest;
import it.chalmers.gamma.rpc.v1.GetEmailConfirmationResponse;
import it.chalmers.gamma.rpc.v1.GetPasswordResetRequest;
import it.chalmers.gamma.rpc.v1.GetPasswordResetResponse;
import it.chalmers.gamma.rpc.v1.GetRegistrationRequest;
import it.chalmers.gamma.rpc.v1.GetRegistrationResponse;
import it.chalmers.gamma.rpc.v1.PasswordResetServiceRpc;
import it.chalmers.gamma.rpc.v1.RegistrationServiceRpc;
import it.chalmers.gamma.rpc.v1.RequestPasswordResetRequest;
import it.chalmers.gamma.rpc.v1.ResendRegistrationCodeRequest;
import it.chalmers.gamma.rpc.v1.ResendRegistrationCodeResponse;
import it.chalmers.gamma.rpc.v1.StartRegistrationRequest;
import it.chalmers.gamma.rpc.v1.StartRegistrationResponse;
import it.chalmers.gamma.testing.Browser;
import it.chalmers.gamma.testing.GammaTest;
import it.chalmers.gamma.testing.HeldLock;
import it.chalmers.gamma.testing.Person;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.locks.LockSupport;
import java.util.function.BooleanSupplier;
import org.junit.jupiter.api.AfterAll;
import org.springframework.data.redis.core.BoundHashOperations;

/** What someone does to register or to choose a new password, for the tests of this package. */
abstract class RegistrationSteps extends GammaTest {

  static final String PASSWORD = "a-good-password-1337";
  static final String EMAIL = "new.person@example.org";

  private static final List<Background<?>> SLOW_ANSWERS = new CopyOnWriteArrayList<>();

  /** They came from another test, so what they answer no longer matters. */
  @AfterAll
  static void waitForSlowAnswers() {
    SLOW_ANSWERS.forEach(call -> call.future().exceptionally(error -> null).join());
    SLOW_ANSWERS.clear();
  }

  /**
   * Asks for a registration link by mail. The answer is delayed for 3 to 4.5 seconds on purpose, so
   * most tests wait for the mail instead of the answer.
   */
  final Background<?> activate(String cid) {
    return slowly(() ->
        registration(browser()).activateCid(ActivateCidRequest.newBuilder().setCid(cid).build()));
  }

  /** Asks for a link that sets a new password. Its answer is as slow as that of activation. */
  final Background<?> forgotPassword(String cidOrEmail) {
    return slowly(() ->
        browser()
            .rpc(PasswordResetServiceRpc.class)
            .requestPasswordReset(
                RequestPasswordResetRequest.newBuilder().setCidOrEmail(cidOrEmail).build()));
  }

  private static Background<?> slowly(Callable<?> call) {
    var answer = inBackground(call);
    SLOW_ANSWERS.add(answer);
    return answer;
  }

  static void eventually(BooleanSupplier condition) {
    var deadline = Instant.now().plus(Duration.ofSeconds(20));
    while (!condition.getAsBoolean()) {
      if (Instant.now().isAfter(deadline)) throw new AssertionError("It never happened");
      LockSupport.parkNanos(5_000_000);
    }
  }

  /** The token of the link in the newest mail, once this many mails were sent to the address. */
  final String mailedToken(String email, int count) {
    eventually(() -> mailTo(email).size() >= count);
    return lastMailTo(email).find("token=(\\w+)");
  }

  /** Lets someone register. Returns the token in the link, which is not mailed. */
  final String invite(String cid) {
    String token = "activation" + UUID.randomUUID().toString().replace("-", "");
    db.update("INSERT INTO g_allow_list(cid,created_at) VALUES(?,now())", cid);
    db.update(
        """
        INSERT INTO g_user_activation(cid,token,created_at)
        VALUES(?,encode(sha256(?::bytea),'hex'),now())
        """,
        cid,
        token);
    return token;
  }

  /** Like {@link #invite}, but the mail with the link is still waiting to be delivered. */
  final String inviteWithUndeliveredMail(String cid) {
    db.update("INSERT INTO g_allow_list(cid,created_at) VALUES(?,now())", cid);
    int before = undelivered();
    activate(cid);
    eventually(() -> undelivered() > before);
    String token = "activation" + UUID.randomUUID().toString().replace("-", "");
    db.update(
        "UPDATE g_user_activation SET token=encode(sha256(?::bytea),'hex') WHERE cid=?",
        token,
        cid);
    return token;
  }

  /** A link that sets a new password. Returns the token in the link, which is not mailed. */
  final String resetLink(Person person) {
    String token = given.adminRecoveryLink(person);
    db.update("UPDATE g_password_reset SET admin_recovery=false WHERE user_id=?", person.uuid());
    return token;
  }

  /** Mail that is queued, but was not sent yet. */
  final int undelivered() {
    return count("g_notification_outbox WHERE payload IS NOT NULL");
  }

  final int count(String tableAndCondition, Object... parameters) {
    return db.queryForObject(
        "SELECT count(*) FROM " + tableAndCondition, Integer.class, parameters);
  }

  static RegistrationServiceRpc registration(Browser browser) {
    return browser.rpc(RegistrationServiceRpc.class);
  }

  static GetRegistrationResponse open(Browser browser, String token) {
    return registration(browser)
        .getRegistration(GetRegistrationRequest.newBuilder().setToken(token).build());
  }

  static StartRegistrationResponse giveEmail(Browser browser, String token, String email) {
    return registration(browser)
        .startRegistration(
            StartRegistrationRequest.newBuilder().setToken(token).setEmail(email).build());
  }

  static GetEmailConfirmationResponse confirmationStep(Browser browser) {
    return registration(browser)
        .getEmailConfirmation(GetEmailConfirmationRequest.getDefaultInstance());
  }

  static ConfirmRegistrationEmailResponse confirm(Browser browser, String code) {
    return registration(browser)
        .confirmRegistrationEmail(
            ConfirmRegistrationEmailRequest.newBuilder().setCode(code).build());
  }

  static ResendRegistrationCodeResponse.Result resend(Browser browser) {
    return registration(browser)
        .resendRegistrationCode(ResendRegistrationCodeRequest.getDefaultInstance())
        .getResult();
  }

  /** A browser that has confirmed the address and only has to fill in the last form. */
  final Browser confirmed(String token, String email) {
    var browser = browser();
    confirmEmail(browser, token, email);
    return browser;
  }

  final void confirmEmail(Browser browser, String token, String email) {
    giveEmail(browser, token, email);
    for (String key : redis.keys("pending-registration:*")) {
      if (email.equals(redis.opsForHash().get(key, "email"))) {
        confirm(browser, (String) redis.opsForHash().get(key, "code"));
      }
    }
  }

  /** The last form, filled in the right way. */
  static CreateAccountRequest.Builder details(String token) {
    return CreateAccountRequest.newBuilder()
        .setToken(token)
        .setSignInMethod("password")
        .setPassword(PASSWORD)
        .setConfirmPassword(PASSWORD)
        .setNick("Newbie")
        .setFirstName("New")
        .setLastName("Person")
        .setAcceptanceYear(2020)
        .setLanguage("SV")
        .setAcceptUserAgreement(true);
  }

  static CreateAccountResponse create(Browser browser, CreateAccountRequest.Builder details) {
    return registration(browser).createAccount(details.build());
  }

  /** What is kept in Redis for the only registration that waits to be finished. */
  final BoundHashOperations<String, String, String> pending() {
    var keys = redis.keys("pending-registration:*");
    if (keys.size() != 1) throw new AssertionError("Not one pending registration: " + keys);
    return redis.boundHashOps(keys.iterator().next());
  }

  final int pendingRegistrations() {
    return redis.keys("pending-registration:*").size();
  }

  /** The code of the only pending registration, without delivering its mail. */
  final String currentCode() {
    return pending().get("code");
  }

  static String not(String code) {
    return code.equals("000000") ? "111111" : "000000";
  }

  final void codeWasSentAgo(Duration ago) {
    pending().put("sentAt", Long.toString(Instant.now().minus(ago).toEpochMilli()));
  }

  final Browser adminBrowser() {
    return signIn(given.admin("boss"));
  }

  static void deleteActivation(Browser admin, String cid) {
    admin
        .rpc(ActivationCodeServiceRpc.class)
        .deleteActivationCode(DeleteActivationCodeRequest.newBuilder().setCid(cid).build());
  }

  static GetPasswordResetResponse openReset(String token, Browser browser) {
    return browser
        .rpc(PasswordResetServiceRpc.class)
        .getPasswordReset(GetPasswordResetRequest.newBuilder().setToken(token).build());
  }

  final boolean resetWorks(String token) {
    return openReset(token, browser()).getValid();
  }

  static FinishPasswordResetRequest.Builder newPassword(String token) {
    return FinishPasswordResetRequest.newBuilder()
        .setToken(token)
        .setPassword(PASSWORD)
        .setConfirmPassword(PASSWORD);
  }

  static void finish(Browser browser, FinishPasswordResetRequest.Builder request) {
    browser.rpc(PasswordResetServiceRpc.class).finishPasswordReset(request.build());
  }

  /** Enters the password. What is asked for after that depends on the account. */
  static boolean enterPassword(Browser browser, String cidOrEmail, String password) {
    var answer = browser.post("/login", "username", cidOrEmail, "password", password);
    if (answer.location().equals("/login?error")) return false;
    assertThat(answer.location()).isEqualTo("/");
    return true;
  }

  final boolean passwordWorks(String cidOrEmail, String password) {
    return enterPassword(browser(), cidOrEmail, password);
  }

  /** Asks for a link, whose mail is waiting to be delivered. Returns the token in the link. */
  final String resetLinkWithUndeliveredMail(Person person) {
    int before = undelivered();
    forgotPassword(person.cid());
    eventually(() -> undelivered() > before);
    String token = "reset" + UUID.randomUUID().toString().replace("-", "");
    db.update(
        "UPDATE g_password_reset SET token=encode(sha256(?::bytea),'hex') WHERE user_id=?",
        token,
        person.uuid());
    return token;
  }

  /** A client that may still fetch what it knows about the person. */
  final void clientAccess(Person person) {
    db.update(
        """
        INSERT INTO g_oauth_authorization(authorization_id,revision,user_id,client_uid,token_hashes,payload,expires_at)
        VALUES(?,gen_random_uuid(),?,?,'{}','',now()+interval '1 hour')
        """,
        person.cid(),
        person.uuid(),
        given.officialClient("client-of-" + person.cid()).uuid());
  }

  final boolean clientsHaveAccess(Person person) {
    return count("g_oauth_authorization WHERE user_id=?", person.uuid()) > 0;
  }

  /** Runs something while the database refuses this kind of change of a table. */
  final void whileRefusing(String change, String table, Runnable action) {
    db.execute(
        """
        CREATE OR REPLACE FUNCTION refuse_change() RETURNS trigger LANGUAGE plpgsql AS
        $$ BEGIN RAISE EXCEPTION 'Refused by the test'; END $$
        """);
    db.execute(
        "CREATE TRIGGER refuse_change BEFORE %s ON %s EXECUTE FUNCTION refuse_change()"
            .formatted(change, table));
    try {
      action.run();
    } finally {
      db.execute("DROP TRIGGER refuse_change ON " + table);
      db.execute("DROP FUNCTION refuse_change");
    }
  }

  /** Makes every reader of a table wait, unlike a lock of its rows. */
  final HeldLock holdTable(String table) {
    var lock = hold("SELECT 1");
    lock.db().execute("LOCK TABLE " + table + " IN ACCESS EXCLUSIVE MODE");
    return lock;
  }
}
