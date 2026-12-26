package it.chalmers.gamma.signin;

import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.rpc.v1.AdminServiceRpc;
import it.chalmers.gamma.rpc.v1.GetMeRequest;
import it.chalmers.gamma.rpc.v1.ListAdminsRequest;
import it.chalmers.gamma.rpc.v1.MeServiceRpc;
import it.chalmers.gamma.testing.Browser;
import it.chalmers.gamma.testing.Person;
import java.time.Duration;
import java.util.Collection;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

class RevokedSessionTest extends SignInTest {

  /** Everything that ends a session at its next request. */
  enum End {
    REVOKED((test, person) -> test.revokeSessions(person)),
    LOCKED((test, person) -> test.given.locked(person)),
    DELETED((test, person) -> test.db.update("DELETE FROM g_user WHERE user_id=?", person.uuid()));

    private final BiConsumer<RevokedSessionTest, Person> happen;

    End(BiConsumer<RevokedSessionTest, Person> happen) {
      this.happen = happen;
    }
  }

  @ParameterizedTest
  @EnumSource
  void theNextRequestIsOfNobody(End end) {
    var alice = given.member("alice");
    var browser = signIn(alice);
    var stored = stored(browser);
    var me = browser.rpc(MeServiceRpc.class);
    assertThat(me.getMe(GetMeRequest.getDefaultInstance()).getEmail()).isEqualTo(alice.email());

    end.happen.accept(this, alice);

    var refused = refused(() -> me.getMe(GetMeRequest.getDefaultInstance()));
    assertThat(step(refused)).isEqualTo("/login");
    assertThat(stored.isOpen()).isFalse();
    assertThat(browser.get("/").path()).isEqualTo("/login");
    assertThat(browser.isSignedIn()).isFalse();
  }

  @Test
  void theSessionOfALockedAccountIsGoneBeforeItsPasswordIsChecked() {
    var alice = memberWithTotp("alice");
    var browser = signIn(alice);
    browser.csrf();
    var stored = stored(browser);
    given.locked(alice);

    assertThat(enterPassword(browser, alice).path()).isEqualTo("/login?error");

    assertThat(stored.isOpen()).isFalse();
    db.update("UPDATE g_user SET locked=false WHERE user_id=?", alice.uuid());
    assertThat(browser.isSignedIn()).isFalse();
  }

  @Test
  void aPasswordIsNotAddedToTheCodeOfARevokedSession() {
    var alice = memberWithTotp("alice");
    var browser = signIn(alice);
    browser.csrf();
    revokeSessions(alice);

    assertThat(enterPassword(browser, alice).path()).isEqualTo("/");

    assertThat(stored(browser).authorities())
        .contains("FACTOR_PASSWORD", "SESSION_GENERATION_1")
        .doesNotContain("FACTOR_TOTP", "SESSION_GENERATION_0");
    assertThat(browser.get("/").path()).isEqualTo("/login/totp");
  }

  @Test
  void aSessionWithFactorsFromBeforeAndAfterARevocationIsRevoked() {
    var alice = given.member("alice");
    revokeSessions(alice);
    var browser = signIn(alice);
    assertThat(browser.isSignedIn()).isTrue();

    stored(browser).alsoOfGeneration(0);

    assertThat(browser.isSignedIn()).isFalse();
  }

  @Test
  void onlyTheSessionsOfThatAccountAreRevoked() {
    var alice = given.member("alice");
    var bruno = signIn(given.member("bruno"));

    revokeSessions(alice);

    assertThat(bruno.isSignedIn()).isTrue();
    assertThat(signIn(alice).isSignedIn()).isTrue();
  }

  @Test
  void aSessionFromBeforeGenerationsIsBoundToTheFirst() {
    var alice = given.member("alice");
    var browser = signIn(alice);
    stored(browser).withoutGeneration();
    assertThat(browser.isSignedIn()).isTrue();

    revokeSessions(alice);

    assertThat(browser.isSignedIn()).isFalse();
  }

  @Test
  void aSessionFromBeforeGenerationsWithAnEarlierFactorIsRevoked() {
    var alice = given.member("alice");
    var earlier = signIn(alice, Duration.ofMinutes(1));
    var mixed = signIn(alice, Duration.ofMinutes(1), Factor.PASSWORD);
    var withoutTimes = signIn(alice);
    for (var browser : new Browser[] {earlier, mixed, withoutTimes}) {
      stored(browser).withoutGeneration();
    }
    stored(withoutTimes).change(withoutTimes());
    revokedBeforeGenerations(db, alice);
    addFreshEmailCode(mixed, alice);
    var later = signIn(alice);
    stored(later).withoutGeneration();

    assertThat(earlier.isSignedIn()).isFalse();
    assertThat(mixed.isSignedIn()).isFalse();
    assertThat(withoutTimes.isSignedIn()).isFalse();
    assertThat(later.isSignedIn()).isTrue();
  }

  @Test
  void adminRightsAreGoneAtTheNextRequest() {
    var alice = given.admin("alice");
    given.admin("bruno");
    var browser = signIn(alice);
    var admins = browser.rpc(AdminServiceRpc.class);
    admins.listAdmins(ListAdminsRequest.getDefaultInstance());

    db.update("DELETE FROM g_admin_user WHERE user_id=?", alice.uuid());

    var refused = refused(() -> admins.listAdmins(ListAdminsRequest.getDefaultInstance()));
    assertThat(refused.code()).isEqualTo("permission_denied");
    assertThat(browser.session().getUser().getAdmin()).isFalse();
  }

  @Test
  void aNewAdminHasToShowAPasskey() {
    var alice = given.member("alice");
    var browser = signIn(alice);

    given.adminRights(alice);

    assertThat(browser.isSignedIn()).isFalse();
    assertThat(browser.get("/").path()).isEqualTo("/login/confirm");
  }

  private void addFreshEmailCode(Browser browser, Person person) {
    var fresh = signIn(person, Duration.ZERO, Factor.EMAIL);
    var code =
        stored(fresh).authentication().getAuthorities().stream()
            .filter(authority -> "FACTOR_EMAIL".equals(authority.getAuthority()))
            .findFirst()
            .orElseThrow();
    stored(browser).change(authorities -> authorities.add(code));
  }

  private static Consumer<Collection<GrantedAuthority>> withoutTimes() {
    return authorities -> {
      var names = authorities.stream().map(authority -> authority.getAuthority()).toList();
      authorities.clear();
      names.forEach(name -> authorities.add(new SimpleGrantedAuthority(name)));
    };
  }
}
