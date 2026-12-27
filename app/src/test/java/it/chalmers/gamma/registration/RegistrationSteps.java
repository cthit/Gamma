package it.chalmers.gamma.registration;

import static it.chalmers.gamma.rpc.v1.ConfirmRegistrationEmailResponse.Result.RESULT_CONFIRMED;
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
import it.chalmers.gamma.testing.Person;
import java.time.Duration;
import java.time.Instant;
import org.springframework.data.redis.core.BoundHashOperations;

abstract class RegistrationSteps extends GammaTest {

  static final String PASSWORD = "a-good-password-1337";
  static final String EMAIL = "new.person@example.org";

  final void activate(String cid) {
    registration(browser()).activateCid(ActivateCidRequest.newBuilder().setCid(cid).build());
  }

  final void forgotPassword(String cidOrEmail) {
    browser()
        .rpc(PasswordResetServiceRpc.class)
        .requestPasswordReset(
            RequestPasswordResetRequest.newBuilder().setCidOrEmail(cidOrEmail).build());
  }

  final String mailedToken(String email) {
    return lastMailTo(email).find("token=(\\w+)");
  }

  final String inviteWithUndeliveredMail(String cid) {
    given.allowed(cid);
    activate(cid);
    String token = "activation" + cid;
    db.update(
        "UPDATE g_user_activation SET token=encode(sha256(?::bytea),'hex') WHERE cid=?",
        token,
        cid);
    return token;
  }

  static Duration timeOf(Runnable call) {
    var start = Instant.now();
    call.run();
    return Duration.between(start, Instant.now());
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

  final Browser confirmed(String token, String email) {
    var browser = browser();
    confirmEmail(browser, token, email);
    return browser;
  }

  final void confirmEmail(Browser browser, String token, String email) {
    assertThat(giveEmail(browser, token, email).getBadLink()).isFalse();
    assertThat(confirm(browser, pendingCode(token, email)).getResult()).isEqualTo(RESULT_CONFIRMED);
  }

  private String pendingCode(String token, String email) {
    for (String key : redis.keys("pending-registration:*")) {
      var fields = redis.<String, String>opsForHash().entries(key);
      if (token.equals(fields.get("token")) && email.equals(fields.get("email"))) {
        return fields.get("code");
      }
    }
    throw new AssertionError("No pending registration for this link and address");
  }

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

  final BoundHashOperations<String, String, String> pending() {
    var keys = redis.keys("pending-registration:*");
    if (keys.size() != 1) throw new AssertionError("Not one pending registration: " + keys);
    return redis.boundHashOps(keys.iterator().next());
  }

  final int pendingRegistrations() {
    return redis.keys("pending-registration:*").size();
  }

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

  final String resetLinkWithUndeliveredMail(Person person) {
    forgotPassword(person.cid());
    String token = "reset" + person.cid();
    db.update(
        "UPDATE g_password_reset SET token=encode(sha256(?::bytea),'hex') WHERE user_id=?",
        token,
        person.uuid());
    return token;
  }

  final void clientAccess(Person person) {
    given.grant(person, given.officialClient("client-of-" + person.cid()));
  }

  final boolean clientsHaveAccess(Person person) {
    return count("g_oauth_authorization WHERE user_id=?", person.uuid()) > 0;
  }
}
