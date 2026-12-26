package it.chalmers.gamma.signin;

import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.rpc.v1.GetSearchIndexRequest;
import it.chalmers.gamma.rpc.v1.SearchServiceRpc;
import it.chalmers.gamma.testing.Given;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class PasswordTest extends SignInTest {

  @Test
  void aPasswordAloneDoesNotSignIn() {
    given.member("alice");
    var browser = browser();

    var answer = browser.post("/login", "username", "alice", "password", Given.PASSWORD);

    assertThat(answer.status()).isEqualTo(302);
    assertThat(answer.path()).isEqualTo("/");
    assertThat(browser.get("/").path()).isEqualTo("/login/email");
    assertThat(browser.isSignedIn()).isFalse();
  }

  @ParameterizedTest
  @ValueSource(strings = {"alice", "ALICE", "alice@example.org", "Alice@Example.ORG"})
  void theCidOrTheEmailNamesTheAccountInAnyCase(String username) {
    given.member("alice");
    var browser = browser();

    var answer = browser.post("/login", "username", username, "password", Given.PASSWORD);

    assertThat(answer.path()).isEqualTo("/");
    assertThat(browser.get("/").path()).isEqualTo("/login/email");
  }

  @Test
  void everyFailureLooksTheSame() {
    given.member("alice");
    given.lockedMember("bruno");
    passwordless(given.member("cecil"));
    var browser = browser();

    var wrongPassword = browser.post("/login", "username", "alice", "password", "wrong");
    var unknown = browser.post("/login", "username", "nobody", "password", Given.PASSWORD);
    var locked = browser.post("/login", "username", "bruno", "password", Given.PASSWORD);
    var passwordless = browser.post("/login", "username", "cecil", "password", Given.PASSWORD);
    var strange = browser.post("/login", "username", "räksmörgås 🐟", "password", "");

    assertThat(
            new String[] {
              wrongPassword.path(),
              unknown.path(),
              locked.path(),
              passwordless.path(),
              strange.path()
            })
        .containsOnly("/login?error");
    assertThat(browser.get("/").path()).isEqualTo("/login");
  }

  @Test
  void aWrongPasswordKeepsTheSessionThatWasThere() {
    var alice = given.member("alice");
    var browser = signIn(alice);

    var answer = browser.post("/login", "username", "alice", "password", "wrong", "confirming", "");

    assertThat(answer.path()).isEqualTo("/login/confirm?error");
    assertThat(browser.isSignedIn()).isTrue();
  }

  @Test
  void aNameThatCanNotBeStoredIsABadRequest() {
    var answer = browser().post("/login", "username", "ali\0ce", "password", Given.PASSWORD);

    assertThat(answer.status()).isEqualTo(400);
  }

  @Test
  void signingInGivesTheSessionANewId() {
    var alice = given.member("alice");
    var browser = browser();
    browser.csrf();
    var before = stored(browser);
    String planted = browser.sessionId();

    enterPassword(browser, alice);

    assertThat(browser.sessionId()).isNotEqualTo(planted);
    assertThat(before.isOpen()).isFalse();
  }

  @Test
  void theSignInPageIsOnlyForThoseWhoAreNotSigningIn() {
    var alice = given.member("alice");

    assertThat(browser().get("/login").status()).isEqualTo(200);
    assertThat(withPassword(alice).get("/login").path()).isEqualTo("/");
    assertThat(signIn(alice).get("/login").path()).isEqualTo("/");
  }

  @Test
  void signingInAsSomeoneElseReplacesTheSession() {
    var alice = given.member("alice");
    var bruno = given.member("bruno");
    var browser = signIn(alice);

    enterPassword(browser, bruno);

    assertThat(browser.isSignedIn()).isFalse();
    assertThat(stored(browser).text()).contains(bruno.id()).doesNotContain(alice.id());
  }

  @Test
  void someoneWhoIsSigningInSeesNobodyElse() {
    var alice = given.member("alice");
    given.member("bruno");
    var search = withPassword(alice).rpc(SearchServiceRpc.class);

    var refused = refused(() -> search.getSearchIndex(GetSearchIndexRequest.getDefaultInstance()));

    assertThat(refused.code()).isEqualTo("unauthenticated");
    assertThat(step(refused)).isEqualTo("/login/email");
  }

  @Test
  void anAccountIsFoundThroughAnIndexAmongThousands() {
    var alice = given.member("alice");
    db.update(
        """
        INSERT INTO g_user(user_id,cid,nick,first_name,last_name,email,language,acceptance_year,version,created_at,updated_at)
        SELECT gen_random_uuid(),'x'||n,'Nick','First','Last','x'||n||'@example.org','EN',2020,1,now(),now()
        FROM generate_series(1,10000) n
        """);
    db.execute("ANALYZE g_user");
    var browser = browser();
    browser.csrf();

    withinQueries(
        3,
        () -> browser.post("/login", "username", "ALICE@example.org", "password", Given.PASSWORD));

    assertThat(
            db.queryForObject(
                """
                SELECT max((shared_blks_hit+shared_blks_read)/calls) FROM measurements.pg_stat_statements
                WHERE query LIKE '%g_user%' AND query NOT LIKE '%pg_stat%'
                """,
                Long.class))
        .isLessThan(100);
    assertThat(stored(browser).text()).contains(alice.id());
  }
}
