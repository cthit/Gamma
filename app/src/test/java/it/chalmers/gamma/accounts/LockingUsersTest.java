package it.chalmers.gamma.accounts;

import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.testing.GammaTest;
import it.chalmers.gamma.testing.Given;
import it.chalmers.gamma.testing.Person;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class LockingUsersTest extends GammaTest {

  private Person alice;
  private Person bob;
  private Users users;

  @BeforeEach
  void anAdminIsSignedIn() {
    this.alice = given.admin("alice");
    this.bob = given.member("bobby");
    this.users = Users.of(signIn(alice));
  }

  @Test
  void lockingSignsThePersonOutEverywhereAndKeepsThemOut() {
    var phone = signIn(bob);
    var laptop = signIn(bob);

    users.lock(bob);

    assertThat(users.account(bob).getLocked()).isTrue();
    assertThat(phone.session().hasUser()).isFalse();
    assertThat(laptop.session().hasUser()).isFalse();
    assertThat(Passwords.accepted(browser(), "bobby", Given.PASSWORD)).isFalse();
  }

  @Test
  void unlockingLetsThePersonSignInAgainButOpensNoOldSession() {
    var phone = signIn(bob);
    users.lock(bob);

    users.unlock(bob);

    assertThat(users.account(bob).getLocked()).isFalse();
    assertThat(phone.session().hasUser()).isFalse();
    assertThat(Passwords.accepted(browser(), "bobby", Given.PASSWORD)).isTrue();
  }

  @Test
  void unlockingSomeoneWhoIsNotLockedSignsNobodyOut() {
    var phone = signIn(bob);

    users.unlock(bob);

    assertThat(phone.session().hasUser()).isTrue();
  }

  @Test
  void lockingTakesAwayWhatClientsMaySee() {
    var client = given.officialClient("client");
    var carol = given.member("carol");
    for (Person person : new Person[] {bob, carol}) {
      db.update(
          """
          INSERT INTO g_oauth_authorization(authorization_id,revision,user_id,client_uid,token_hashes,payload,expires_at)
          VALUES(?,gen_random_uuid(),?,?,'{}','',now()+INTERVAL '1 hour')
          """,
          person.cid(),
          person.uuid(),
          client.uuid());
    }

    users.lock(bob);

    assertThat(db.queryForList("SELECT authorization_id FROM g_oauth_authorization", String.class))
        .containsExactly("carol");
  }

  @Test
  void adminsCannotLockThemselves() {
    given.admin("carol");
    var before = Stored.everything(db);

    var refused = refused(() -> users.lock(alice));

    assertThat(refused.code()).isEqualTo("failed_precondition");
    assertThat(refused.text()).isEqualTo("You cannot lock your own account");
    assertThat(Stored.everything(db)).isEqualTo(before);
  }

  @Test
  void anotherAdminCanBeLocked() {
    var carol = given.admin("carol");
    var signedIn = signIn(carol);

    users.lock(carol);

    assertThat(users.account(carol).getLocked()).isTrue();
    assertThat(users.account(carol).getSignInMethods().getAdmin()).isTrue();
    assertThat(signedIn.session().hasUser()).isFalse();
  }

  @Test
  void someoneWhoDoesNotExistIsNotFound() {
    var nobody = new Person(UUID.randomUUID(), "nobody", "nobody@example.org");

    var locking = refused(() -> users.lock(nobody));
    var unlocking = refused(() -> users.unlock(nobody));

    assertThat(locking.code()).isEqualTo("not_found");
    assertThat(locking.text()).isEqualTo("The user was not found.");
    assertThat(unlocking.code()).isEqualTo("not_found");
  }
}
