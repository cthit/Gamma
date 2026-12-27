package it.chalmers.gamma.signin;

import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.testing.Browser;
import it.chalmers.gamma.testing.Given;
import it.chalmers.gamma.testing.Person;
import java.time.Duration;
import java.util.HashSet;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class SessionTest extends SignInTest {

  @Test
  void nobodyIsToldWhatThePagesNeed() {
    var session = browser().session();

    assertThat(session.hasUser()).isFalse();
    assertThat(session.hasDataDeletionActionRequired()).isFalse();
    assertThat(session.getCsrfToken()).isNotEmpty();
    assertThat(session.getImageUploadLimitBytes()).isEqualTo(2 * 1024 * 1024);
    assertThat(session.getImageUploadLimitText()).isEqualTo("2MB");
    assertThat(session.getDefaultUserAvatarVersion()).isNotEmpty();
    assertThat(session.getDefaultGroupAvatarVersion()).isNotEmpty();
    assertThat(session.getDefaultGroupBannerVersion()).isNotEmpty();
  }

  @Test
  void aMemberSeesWhoIsSignedIn() {
    var alice = given.member("alice");

    var user = signIn(alice).session().getUser();

    assertThat(user.getId()).isEqualTo(alice.id());
    assertThat(user.getCid()).isEqualTo("alice");
    assertThat(user.getNick()).isEqualTo("alice");
    assertThat(user.getAdmin()).isFalse();
    assertThat(user.getHasPassword()).isTrue();
    assertThat(user.getAvatarVersion())
        .isEqualTo(browser().session().getDefaultUserAvatarVersion());
  }

  @Test
  void onlyAnAdminIsToldAboutDataThatMustBeDeleted() {
    db.update(
        """
        INSERT INTO g_data_deletion_request(data_deletion_request_id,user_id,client_uid,cid,client_name,reason,created_at)
        VALUES(gen_random_uuid(),gen_random_uuid(),gen_random_uuid(),'gone','Client','ACCOUNT_DELETED',now()-interval '40 days')
        """);
    var admin = given.admin("adam");

    var required = signIn(admin).session();

    assertThat(required.getDataDeletionActionRequired().getOpen()).isEqualTo(1);
    assertThat(required.getDataDeletionActionRequired().getOverdue()).isEqualTo(1);
    assertThat(required.getDataDeletionActionRequired().getNoRecipients()).isTrue();
    assertThat(signIn(given.member("alice")).session().hasDataDeletionActionRequired()).isFalse();
    assertThat(signIn(admin, Duration.ZERO, Factor.PASSWORD, Factor.EMAIL).session())
        .returns(false, session -> session.hasUser())
        .returns(false, session -> session.hasDataDeletionActionRequired());
  }

  @Test
  void aSessionReadsSignInMethodsAndTheMembersProfile() {
    var browser = signIn(given.member("alice"));
    browser.session();

    withinQueries(2, browser::session);
  }

  @Test
  void theSessionCookieIsOnlyForGamma() {
    var browser = browser();

    var answer =
        browser.send(
            browser
                .rpcRequest(
                    "gamma.web.v1.SessionService/GetSession", new byte[0], "application/proto")
                .build());

    assertThat(answer.header("Set-Cookie"))
        .startsWith("gamma=")
        .contains("; Max-Age=2628000;")
        .contains("; Path=/;")
        .contains("; Secure")
        .contains("; HttpOnly")
        .containsIgnoringCase("; SameSite=Lax");
  }

  @Test
  void everyStepGivesTheSessionANewId() {
    var alice = memberWithTotp("alice");
    given.recoveryKey(alice);
    var phone = given.passkey(given.member("bruno"));
    var browser = withPassword(alice);
    var ids = new HashSet<String>();
    ids.add(browser.sessionId());

    enterTotp(browser, totp(Given.TOTP_SECRET));
    ids.add(browser.sessionId());
    phone.signIn(browser);
    ids.add(browser.sessionId());
    browser.post("/login/recovery", "username", "alice", "recoveryKey", Given.RECOVERY_KEY);
    ids.add(browser.sessionId());

    assertThat(ids).hasSize(4);
  }

  @Test
  void aStoredSessionHasTheIdOfThePersonAndNothingElseAboutThem() {
    var alice = given.member("alice");
    var phone = given.passkey(given.admin("bruno"));
    var password = withPassword(alice);
    enterEmailCodeOf(password, alice);
    var passkey = browser();
    phone.signIn(passkey);

    assertThat(password.isSignedIn()).isTrue();
    assertThat(passkey.isSignedIn()).isTrue();
    assertThat(stored(password).text())
        .contains(alice.id())
        .doesNotContain(alice.email())
        .doesNotContain("{bcrypt}")
        .doesNotContain("127.0.0.1");
    assertThat(stored(passkey).text())
        .doesNotContain("bruno@example.org")
        .doesNotContain("WebAuthenticationDetails");
  }

  @ParameterizedTest
  @ValueSource(strings = {"creationTime", "lastAccessedTime", "maxInactiveInterval"})
  void aStoredSessionThatIsIncompleteIsNoSession(String field) {
    var alice = given.member("alice");
    var browser = signIn(alice);
    stored(browser).remove(field);
    var stored = stored(browser);

    assertThat(browser.get("/").path()).isEqualTo("/login");

    assertThat(stored.fields()).isEmpty();
    enterPassword(browser, alice);
    assertThat(browser.get("/").path()).isEqualTo("/login/email");
  }

  @Test
  void aSessionEndsTwelveHoursAfterItsLastUse() {
    var browser = signIn(given.member("alice"));
    browser.session();

    assertThat(stored(browser).endsIn())
        .isBetween(Duration.ofHours(12).minusMinutes(1), Duration.ofHours(12));
  }

  @Test
  void signingOutEndsOnlyThisSession() {
    var alice = given.member("alice");
    var elsewhere = signIn(alice);
    var browser = signIn(alice).with("X-Forwarded-Proto", "https");
    String cookie = browser.cookie("gamma");

    var answer = browser.post("/logout");

    assertThat(answer.path()).isEqualTo("/login?logout");
    assertThat(answer.header("Clear-Site-Data")).isEqualTo("\"cache\"");
    assertThat(answer.headers().allValues("Set-Cookie"))
        .anyMatch(set -> set.startsWith("gamma=;") && set.contains("Max-Age=0"));
    assertThat(browser.isSignedIn()).isFalse();
    assertThat(browser().setCookie("gamma", cookie).isSignedIn()).isFalse();
    assertThat(elsewhere.isSignedIn()).isTrue();
  }

  @Test
  void aLinkDoesNotSignOut() {
    Browser browser = signIn(given.member("alice"));

    browser.get("/logout");

    assertThat(browser.isSignedIn()).isTrue();
  }

  @Test
  void aSignInCanBeGivenUp() {
    var browser = withPassword(given.member("alice"));

    assertThat(browser.post("/logout").path()).isEqualTo("/login?logout");

    assertThat(browser.get("/login/email").path()).isEqualTo("/login");
  }

  private void enterEmailCodeOf(Browser browser, Person person) {
    nextEmailCode(browser, person, "482913", Duration.ZERO);
    browser.get("/login/email");
    enterEmailCode(browser, "482913");
  }
}
