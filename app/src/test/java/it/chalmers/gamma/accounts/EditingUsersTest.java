package it.chalmers.gamma.accounts;

import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.rpc.v1.GetMeRequest;
import it.chalmers.gamma.rpc.v1.MeServiceRpc;
import it.chalmers.gamma.rpc.v1.UpdateUserRequest;
import it.chalmers.gamma.testing.Background;
import it.chalmers.gamma.testing.GammaTest;
import it.chalmers.gamma.testing.Given;
import it.chalmers.gamma.testing.Person;
import it.chalmers.gamma.testing.Picture;
import java.util.Map;
import java.util.UUID;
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

  /** Some were stored before the rules for a cid and an address. */
  @Test
  void anAccountThatBreaksTheRulesOfTodayIsShownAndCorrected() {
    db.update("UPDATE g_user SET cid='Bob.1',email='bobby' WHERE user_id=?", bob.uuid());

    var shown = users.account(bob);
    assertThat(shown.getCid()).isEqualTo("Bob.1");
    assertThat(shown.getEmail()).isEqualTo("bobby");
    users.save(users.open(bob).setNick("Bobban").setEmail("bobby@example.org"));

    assertThat(users.account(bob).getName()).isEqualTo("Test 'Bobban' Person");
    assertThat(users.account(bob).getEmail()).isEqualTo("bobby@example.org");
    assertThat(users.resetSignIn(bob)).contains("/admin-recovery?token=");
  }

  @Test
  void anAdminCanReadAnAccountWithAnOlderLanguageCode() {
    db.update("UPDATE g_user SET language='sv' WHERE user_id=?", bob.uuid());

    assertThat(users.account(bob).getCid()).isEqualTo("bobby");
  }

  @Test
  void anAdminCanCorrectAnOlderLanguageCode() {
    db.update("UPDATE g_user SET language='sv' WHERE user_id=?", bob.uuid());

    var form = users.open(bob);
    assertThat(form.getLanguage()).isEqualTo("sv");
    assertThat(refused(() -> users.save(form)).fields())
        .containsEntry("language", "Choose Swedish or English");

    users.save(form.setLanguage("SV"));
    assertThat(users.editable(bob).getLanguage()).isEqualTo("SV");
  }

  @Test
  void aMissingLanguageCanBeSet() {
    db.update("UPDATE g_user SET language=NULL WHERE user_id=?", bob.uuid());

    var form = users.open(bob);
    assertThat(form.getLanguage()).isEmpty();
    users.save(form.setLanguage("EN"));

    assertThat(users.editable(bob).getLanguage()).isEqualTo("EN");
  }

  @Test
  void everyFieldThatIsWrongIsReportedAtOnce() {
    var before = everythingStored();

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
    assertThat(everythingStored()).isEqualTo(before);
  }

  @Test
  void someoneWhoDoesNotExistIsNotFound() {
    var form = users.open(bob);

    for (String id : new String[] {UUID.randomUUID().toString(), "bobby", ""}) {
      var refused = refused(() -> users.save(form.clone().setId(id)));

      assertThat(refused.code()).isEqualTo("not_found");
      assertThat(refused.text()).isEqualTo("The user was not found.");
      assertThat(refused(() -> users.account(id)).text()).isEqualTo("The user was not found.");
      assertThat(refused(() -> users.editable(id)).text()).isEqualTo("The user was not found.");
    }
  }

  @Test
  void aFormOpenedBeforeSomeoneElseSavedIsRefused() {
    var first = users.open(bob).setNick("First");
    var second = users.open(bob).setLastName("Second");
    users.save(first);
    var before = everythingStored();

    var refused = refused(() -> users.save(second));

    assertThat(refused.code()).isEqualTo("aborted");
    assertThat(refused.status()).isEqualTo(409);
    assertThat(refused.text()).isEqualTo(STALE);
    assertThat(everythingStored()).isEqualTo(before);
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
    own.setAvatar(Picture.png(0));
    own.changePassword(Given.PASSWORD, "another long password");

    users.save(form);

    assertThat(users.account(bob).getName()).isEqualTo("Test 'Bobban' Person");
    assertThat(count("g_user_avatar_uri WHERE user_id=?", bob.uuid())).isOne();
    assertThat(passwordWorks("bobby", "another long password")).isTrue();
  }

  @Test
  void ofTwoFormsOpenedTogetherAndSavedTogetherOneIsRefused() {
    var first = users.open(bob).setNick("First");
    var second = users.open(bob).setNick("Second");

    var saves = hold(bob).inOrder(() -> users.save(first), () -> users.save(second));

    assertThat(saves).extracting(Background::outcome).containsExactly("done", "aborted");
    assertThat(users.account(bob).getName()).isEqualTo("Test 'First' Person");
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
  void someoneDeletedWhileTheFormIsSavedDoesNotComeBack() {
    var form = users.open(bob).setNick("Bobban");
    var refused =
        refused(() ->
            hold(bob)
                .during(
                    () -> users.save(form),
                    other -> other.update("DELETE FROM g_user WHERE user_id=?", bob.uuid())));

    assertThat(refused.code()).isEqualTo("not_found");
    assertThat(tablesWith(bob.id())).isEmpty();
  }

  @Test
  void anotherAccountOwnsItsEmailInAnyCaseEvenWhenItIsLocked() {
    given.lockedMember("carol");
    var before = everythingStored();

    var refused = refused(() -> users.save(users.open(bob).setEmail("Carol@EXAMPLE.org")));

    assertThat(refused.code()).isEqualTo("invalid_argument");
    assertThat(refused.fields()).isEqualTo(Map.of("email", "Email is already in use"));
    assertThat(everythingStored()).isEqualTo(before);
  }

  @Test
  void anEmailTakenWhileTheFormIsSavedIsReportedAtTheEmail() {
    var carol = given.member("carol");
    var form = users.open(bob).setEmail("shared@example.org").setNick("Bobban");
    var refused =
        refused(() ->
            hold(
                    "UPDATE g_user SET email='SHARED@example.org' WHERE user_id=? RETURNING 1",
                    carol.uuid())
                .during(() -> users.save(form)));

    assertThat(refused.fields()).isEqualTo(Map.of("email", "Email is already in use"));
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
    var before = everythingStored();

    try (var _ = failing("INSERT ON g_notification_outbox")) {
      var refused = refused(() -> users.save(form));

      assertThat(refused.code()).isEqualTo("internal");
      assertThat(refused.text()).isEqualTo("Something went wrong. Try again.");
    }
    assertThat(everythingStored()).isEqualTo(before);
  }

  @Test
  void aLockedPersonCanBeEditedAndStaysLocked() {
    users.lock(bob);

    users.save(users.open(bob).setNick("Bobban"));

    assertThat(users.account(bob).getName()).isEqualTo("Test 'Bobban' Person");
    assertThat(users.account(bob).getLocked()).isTrue();
  }
}
