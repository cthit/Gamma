package it.chalmers.gamma.accounts;

import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.rpc.v1.GetMeRequest;
import it.chalmers.gamma.rpc.v1.MeServiceRpc;
import it.chalmers.gamma.rpc.v1.UpdateUserRequest;
import it.chalmers.gamma.testing.GammaTest;
import it.chalmers.gamma.testing.Given;
import it.chalmers.gamma.testing.Person;
import it.chalmers.gamma.testing.Refused;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class EditingUsersTest extends GammaTest {

  private static final String STALE =
      "This item was modified by someone else while you were editing it. Reload the page to get"
          + " the latest version, then apply your changes again.";

  private Users users;
  private Person bob;

  @BeforeEach
  void anAdminIsSignedIn() {
    this.users = Users.of(signIn(given.admin("alice")));
    this.bob = given.member("bobby");
  }

  @Test
  void theFormShowsTheAccountAndSavesEveryField() {
    var form = users.open(bob);
    assertThat(form.getNick()).isEqualTo("bobby");
    assertThat(form.getFirstName()).isEqualTo("Test");
    assertThat(form.getLastName()).isEqualTo("Person");
    assertThat(form.getEmail()).isEqualTo("bobby@example.org");
    assertThat(form.getAcceptanceYear()).isEqualTo(2020);
    assertThat(form.getLanguage()).isEqualTo("EN");

    users.save(
        form.setNick("Bobban")
            .setFirstName("Bo")
            .setLastName("Berg")
            .setEmail("bo@example.org")
            .setAcceptanceYear(2019)
            .setLanguage("SV"));

    var saved = users.editable(bob);
    assertThat(saved.getNick()).isEqualTo("Bobban");
    assertThat(saved.getFirstName()).isEqualTo("Bo");
    assertThat(saved.getLastName()).isEqualTo("Berg");
    assertThat(saved.getEmail()).isEqualTo("bo@example.org");
    assertThat(saved.getAcceptanceYear()).isEqualTo(2019);
    assertThat(saved.getLanguage()).isEqualTo("SV");
    assertThat(users.account(bob).getName()).isEqualTo("Bo 'Bobban' Berg");
  }

  @Test
  void everyFieldThatIsWrongIsReportedAtOnce() {
    var before = Stored.everything(db);

    var refused =
        refused(() ->
            users.save(
                UpdateUserRequest.newBuilder()
                    .setId(bob.id())
                    .setNick("\"")
                    .setLastName("n".repeat(51))
                    .setEmail("a".repeat(89) + "@example.org")
                    .setLanguage("en")));

    assertThat(refused.code()).isEqualTo("invalid_argument");
    assertThat(refused.fields())
        .isEqualTo(
            Map.of(
                "nick", "Cannot have illegal html characters",
                "firstName", "Cannot be empty",
                "lastName", "Must be between 1 and 50",
                "email", "Must be between 1 and 100",
                "acceptanceYear", "Acceptance year must be between 2001 and current year",
                "language", "Choose Swedish or English"));
    assertThat(Stored.everything(db)).isEqualTo(before);
  }

  @Test
  void someoneWhoDoesNotExistIsNotFound() {
    var form = users.open(bob);

    for (String id : new String[] {UUID.randomUUID().toString(), "bobby", ""}) {
      var refused = refused(() -> users.save(form.clone().setId(id)));

      assertThat(refused.code()).isEqualTo("not_found");
      assertThat(refused.text()).isEqualTo("The user was not found.");
      assertThat(refused(() -> users.account(id)).text()).isEqualTo("The user was not found.");
    }
  }

  @Test
  void aFormOpenedBeforeSomeoneElseSavedIsRefused() {
    var first = users.open(bob).setNick("First");
    var second = users.open(bob).setLastName("Second");
    users.save(first);
    var before = Stored.everything(db);

    var refused = refused(() -> users.save(second));

    assertThat(refused.code()).isEqualTo("aborted");
    assertThat(refused.status()).isEqualTo(409);
    assertThat(refused.text()).isEqualTo(STALE);
    assertThat(Stored.everything(db)).isEqualTo(before);
    users.save(users.open(bob).setLastName("Second"));
    assertThat(users.account(bob).getName()).isEqualTo("Test 'First' Second");
  }

  @Test
  void aFormOpenedBeforeThePersonChangedTheirEmailDoesNotBringTheOldOneBack() {
    var form = users.open(bob).setNick("Bobban");
    db.update("UPDATE g_user SET email='new@example.org' WHERE user_id=?", bob.uuid());

    var refused = refused(() -> users.save(form));

    assertThat(refused.code()).isEqualTo("aborted");
    assertThat(users.account(bob).getEmail()).isEqualTo("new@example.org");
    assertThat(mailTo("new@example.org")).isEmpty();
  }

  @Test
  void aFormThatDoesNotSayWhatItShowedOverwrites() {
    var form = users.open(bob).setNick("Bobban").clearLoaded();
    users.save(users.open(bob).setNick("Meanwhile").setLastName("Meanwhile"));

    users.save(form);

    assertThat(users.account(bob).getName()).isEqualTo("Test 'Bobban' Person");
  }

  @Test
  void aFormStaysCurrentWhenOnlyTheAvatarAndPasswordChange() {
    var form = users.open(bob).setNick("Bobban");
    var own = new OwnAccount(signIn(bob));
    own.setAvatar(Pictures.png());
    own.changePassword(Given.PASSWORD, "another long password");

    users.save(form);

    assertThat(users.account(bob).getName()).isEqualTo("Test 'Bobban' Person");
    assertThat(db.queryForList("SELECT 1 FROM g_user_avatar_uri WHERE user_id=?", bob.uuid()))
        .hasSize(1);
    assertThat(Passwords.accepted(browser(), "bobby", "another long password")).isTrue();
  }

  @Test
  void ofTwoFormsOpenedTogetherAndSavedTogetherOneIsRefused() throws Exception {
    var first = users.open(bob).setNick("First");
    var second = users.open(bob).setNick("Second");
    try (var lock = hold("SELECT 1 FROM g_user WHERE user_id=? FOR UPDATE", bob.uuid())) {
      var saves =
          Stream.of(first, second)
              .map(form ->
                  inBackground(() -> {
                    users.save(form);
                    return "saved";
                  }))
              .toList();
      lock.awaitWaiters(2).commit();

      assertThat(saves)
          .extracting(save -> {
            try {
              return save.answer();
            } catch (Refused refused) {
              return refused.code();
            }
          })
          .containsExactlyInAnyOrder("saved", "aborted");
    }
  }

  @Test
  void anAccountFromBeforeThereWereVersionsCanBeEdited() {
    db.update("UPDATE g_user SET version=NULL WHERE user_id=?", bob.uuid());
    var first = users.open(bob).setNick("First");
    var second = users.open(bob).setNick("Second");

    users.save(first);

    assertThat(refused(() -> users.save(second)).code()).isEqualTo("aborted");
    assertThat(users.account(bob).getName()).isEqualTo("Test 'First' Person");
  }

  @Test
  void someoneDeletedWhileTheFormIsSavedDoesNotComeBack() throws Exception {
    var form = users.open(bob).setNick("Bobban");
    try (var lock = hold("SELECT 1 FROM g_user WHERE user_id=? FOR UPDATE", bob.uuid())) {
      var saving =
          inBackground(() -> {
            users.save(form);
            return null;
          });
      lock.awaitWaiter().db().update("DELETE FROM g_user WHERE user_id=?", bob.uuid());
      lock.commit();

      assertThat(refused(saving::answer).code()).isEqualTo("not_found");
    }
    assertThat(Stored.tablesWith(db, bob.id())).isEmpty();
  }

  @Test
  void anotherAccountOwnsItsEmailInAnyCaseEvenWhenItIsLocked() {
    given.lockedMember("carol");
    var before = Stored.everything(db);

    var refused = refused(() -> users.save(users.open(bob).setEmail("Carol@EXAMPLE.org")));

    assertThat(refused.code()).isEqualTo("invalid_argument");
    assertThat(refused.fields()).isEqualTo(Map.of("email", "Email is already in use"));
    assertThat(Stored.everything(db)).isEqualTo(before);
  }

  @Test
  void anEmailTakenWhileTheFormIsSavedIsReportedAtTheEmail() throws Exception {
    var carol = given.member("carol");
    var form = users.open(bob).setEmail("shared@example.org").setNick("Bobban");
    try (var lock =
        hold(
            "UPDATE g_user SET email='SHARED@example.org' WHERE user_id=? RETURNING 1",
            carol.uuid())) {
      var saving =
          inBackground(() -> {
            users.save(form);
            return null;
          });
      lock.awaitWaiter().commit();

      assertThat(refused(saving::answer).fields())
          .isEqualTo(Map.of("email", "Email is already in use"));
    }
    assertThat(users.account(bob).getEmail()).isEqualTo("bobby@example.org");
    assertThat(users.account(bob).getName()).isEqualTo("Test 'bobby' Person");
  }

  @Test
  void aCorrectedEmailIsNotUsedForRecoveryUntilThePersonVerifiesIt() {
    users.save(users.open(bob).setEmail("right@example.org"));

    assertThat(users.account(bob).getSignInMethods().getEmailRecovery()).isFalse();
    var me = signIn(bob).rpc(MeServiceRpc.class).getMe(GetMeRequest.getDefaultInstance());
    assertThat(me.getEmail()).isEqualTo("right@example.org");
    assertThat(me.getRecoveryEmailUnverified()).isTrue();
  }

  @Test
  void theOldAndTheNewAddressAreToldOfACorrectedEmail() {
    users.save(users.open(bob).setEmail("right@example.org"));

    for (String address : new String[] {"bobby@example.org", "right@example.org"}) {
      assertThat(mailTo(address))
          .singleElement()
          .satisfies(mail -> {
            assertThat(mail.subject())
                .isEqualTo("The email of your account at the IT division of Chalmers was changed");
            assertThat(mail.body())
                .isEqualTo(
                    """
                    An admin changed the email address of the account bobby at the IT division of Chalmers.

                    Email recovery is off until the new address is verified through Change email in the profile.

                    If you did not ask for this, contact ita@chalmers.it immediately.
                    """);
          });
    }
  }

  @Test
  void anotherSpellingOfTheSameEmailIsNoNewEmail() {
    users.save(users.open(bob).setEmail("Bobby@Example.org"));

    var account = users.account(bob);
    assertThat(account.getEmail()).isEqualTo("Bobby@Example.org");
    assertThat(account.getSignInMethods().getEmailRecovery()).isTrue();
    assertThat(mailTo("Bobby@Example.org")).isEmpty();
    assertThat(mailTo("bobby@example.org")).isEmpty();
  }

  @Test
  void nothingIsSavedWhenThePersonCannotBeTold() {
    var form = users.open(bob).setEmail("right@example.org");
    var before = Stored.everything(db);

    try (var broken = new Broken(db, "INSERT", "g_notification_outbox")) {
      var refused = refused(() -> users.save(form));

      assertThat(refused.code()).isEqualTo("internal");
      assertThat(refused.text()).isEqualTo("Something went wrong. Try again.");
    }
    assertThat(Stored.everything(db)).isEqualTo(before);
  }

  @Test
  void aLockedPersonCanBeEditedAndStaysLocked() {
    users.lock(bob);

    users.save(users.open(bob).setNick("Bobban"));

    assertThat(users.account(bob).getName()).isEqualTo("Test 'Bobban' Person");
    assertThat(users.account(bob).getLocked()).isTrue();
  }

  @Test
  void adminsSeeHowSomeoneSignsInButNothingSecret() {
    given.passkey(bob);
    given.passkey(bob);
    db.update(
        "INSERT INTO g_user_totp(user_id,secret,last_used_time_step,created_at) VALUES(?,'x',0,now())",
        bob.uuid());
    db.update(
        "INSERT INTO g_user_recovery_key(user_id,key_hash,created_at) VALUES(?,'hash',now())",
        bob.uuid());
    db.update("INSERT INTO g_gdpr_trained(user_id,created_at) VALUES(?,now())", bob.uuid());

    var account = users.account(bob);

    assertThat(account.getGdprTrained()).isTrue();
    var signIn = account.getSignInMethods();
    assertThat(signIn.getPasskeys()).isEqualTo(2);
    assertThat(signIn.getHasPassword()).isTrue();
    assertThat(signIn.getAuthenticatorApp()).isTrue();
    assertThat(signIn.getRecoveryKey()).isTrue();
  }
}
