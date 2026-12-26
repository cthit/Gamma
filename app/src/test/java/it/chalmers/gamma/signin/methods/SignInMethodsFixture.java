package it.chalmers.gamma.signin.methods;

import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.rpc.v1.ConfirmRegistrationEmailRequest;
import it.chalmers.gamma.rpc.v1.CreateAccountRequest;
import it.chalmers.gamma.rpc.v1.GetPasswordResetRequest;
import it.chalmers.gamma.rpc.v1.PasswordResetServiceRpc;
import it.chalmers.gamma.rpc.v1.RegistrationServiceRpc;
import it.chalmers.gamma.rpc.v1.StartRegistrationRequest;
import it.chalmers.gamma.testing.Browser;
import it.chalmers.gamma.testing.GammaTest;
import it.chalmers.gamma.testing.Given;
import it.chalmers.gamma.testing.Page;
import it.chalmers.gamma.testing.Person;
import it.chalmers.gamma.testing.Refused;
import java.util.List;
import java.util.UUID;

abstract class SignInMethodsFixture extends GammaTest {

  static final String SIGNED_OUT = "/login?security-changed";

  static void assertRegistrationRefused(Page answer) {
    assertThat(answer.status()).isBetween(400, 599);
    assertThat(answer.body()).doesNotContain("\"success\":true");
  }

  record Stored(
      String password,
      List<String> passkeys,
      String app,
      String recoveryKey,
      boolean emailRecovery,
      boolean emailUnverified,
      long generation) {}

  final Stored stored(Person person) {
    return db.queryForObject(
        """
        SELECT password,
          ARRAY(SELECT c.credential_id FROM user_credentials c JOIN user_entities e ON e.id=c.user_entity_user_id
                WHERE e.name=u.user_id::text ORDER BY c.credential_id) AS passkeys,
          (SELECT secret FROM g_user_totp t WHERE t.user_id=u.user_id) AS app,
          (SELECT key_hash FROM g_user_recovery_key k WHERE k.user_id=u.user_id) AS recovery_key,
          email_recovery, email_recovery_requires_verification, session_generation
        FROM g_user u WHERE user_id=?
        """,
        (row, n) ->
            new Stored(
                row.getString("password"),
                List.of((String[]) row.getArray("passkeys").getArray()),
                row.getString("app"),
                row.getString("recovery_key"),
                row.getBoolean("email_recovery"),
                row.getBoolean("email_recovery_requires_verification"),
                row.getLong("session_generation")),
        person.uuid());
  }

  final SecurityPage securityPage(Person person) {
    return new SecurityPage(signIn(person));
  }

  final Person passwordless(String cid) {
    var person = given.member(cid);
    given.noPassword(person);
    return person;
  }

  final void givenEmailRecoveryOff(Person person) {
    db.update("UPDATE g_user SET email_recovery=false WHERE user_id=?", person.uuid());
  }

  final boolean isValidMailedLink(String token) {
    return browser()
        .rpc(PasswordResetServiceRpc.class)
        .getPasswordReset(GetPasswordResetRequest.newBuilder().setToken(token).build())
        .getValid();
  }

  final void givenGrant(Person person) {
    given.grant(person, given.officialClient("client of " + person.cid()));
  }

  final boolean hasGrant(Person person) {
    return count("g_oauth_authorization WHERE user_id=?", person.uuid()) > 0;
  }

  final void endSessions(Person person) {
    db.update("UPDATE g_user SET sessions_revoked_at=now() WHERE user_id=?", person.uuid());
  }

  final SetupPage setUpWithAdminLink(Person person) {
    var browser = browser();
    assertStarted(browser.post("/admin-recovery", "token", given.adminRecoveryLink(person)));
    return new SetupPage(browser);
  }

  final SetupPage setUpWithEmail(Person person) {
    var browser = browser();
    assertStarted(
        browser.post(
            "/forgot-password/finalize/passkey", "token", given.passwordResetLink(person)));
    return new SetupPage(browser);
  }

  final SetupPage setUpWithRecoveryKey(Person person) {
    var browser = browser();
    assertStarted(useRecoveryKey(browser, person.cid(), Given.RECOVERY_KEY));
    return new SetupPage(browser);
  }

  final SetupPage setUpNewAccount(String cid) {
    var browser = browser();
    var registration = browser.rpc(RegistrationServiceRpc.class);
    String token = given.activationLink(cid);
    String email = cid + "@example.org";
    registration.startRegistration(
        StartRegistrationRequest.newBuilder().setToken(token).setEmail(email).build());
    registration.confirmRegistrationEmail(
        ConfirmRegistrationEmailRequest.newBuilder().setCode(lastMailTo(email).code()).build());
    var created =
        registration.createAccount(
            CreateAccountRequest.newBuilder()
                .setToken(token)
                .setSignInMethod("passkey")
                .setNick(cid)
                .setFirstName("New")
                .setLastName("Person")
                .setAcceptanceYear(2020)
                .setLanguage("EN")
                .setAcceptUserAgreement(true)
                .build());
    assertThat(created.getLocation()).isEqualTo("/sign-in-setup");
    return new SetupPage(browser);
  }

  final Person person(String cid) {
    return db.queryForObject(
        "SELECT user_id,email FROM g_user WHERE cid=?",
        (row, n) -> new Person(row.getObject(1, UUID.class), cid, row.getString(2)),
        cid);
  }

  static Page useRecoveryKey(Browser browser, String username, String key) {
    return browser.post("/login/recovery", "username", username, "recoveryKey", key);
  }

  private static void assertStarted(Page page) {
    assertThat(page.location()).endsWith("/sign-in-setup");
  }

  final List<String> notices(Person person) {
    String start = "The sign-in security of account " + person.cid() + " changed.\n\n";
    return mailTo(person.email()).stream()
        .filter(mail -> mail.body().startsWith(start))
        .map(mail -> mail.body().substring(start.length()).split("\n\n")[0])
        .toList();
  }

  static void assertSignedOut(Refused refused, Browser browser) {
    assertThat(refused.code()).isEqualTo("unauthenticated");
    assertThat(refused.location()).isEqualTo(SIGNED_OUT);
    assertThat(refused.sessionEnded()).isTrue();
    assertThat(browser.isSignedIn()).isFalse();
  }
}
