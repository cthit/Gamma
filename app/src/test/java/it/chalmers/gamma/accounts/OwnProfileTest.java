package it.chalmers.gamma.accounts;

import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.rpc.v1.MyMembership;
import it.chalmers.gamma.rpc.v1.UpdateMeRequest;
import it.chalmers.gamma.testing.Browser;
import it.chalmers.gamma.testing.GammaTest;
import it.chalmers.gamma.testing.Given;
import it.chalmers.gamma.testing.Person;
import it.chalmers.gamma.testing.Refused;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class OwnProfileTest extends GammaTest {

  private Person bob;
  private Browser browser;
  private OwnAccount own;

  @BeforeEach
  void someoneIsSignedIn() {
    this.bob = given.member("bobby");
    this.browser = signIn(bob);
    this.own = new OwnAccount(browser);
  }

  @Test
  void peopleSeeTheirOwnAccount() {
    var me = own.show();

    assertThat(me.getId()).isEqualTo(bob.id());
    assertThat(me.getNick()).isEqualTo("bobby");
    assertThat(me.getFirstName()).isEqualTo("Test");
    assertThat(me.getLastName()).isEqualTo("Person");
    assertThat(me.getCid()).isEqualTo("bobby");
    assertThat(me.getEmail()).isEqualTo("bobby@example.org");
    assertThat(me.getAcceptanceYear()).isEqualTo(2020);
    assertThat(me.getLanguage()).isEqualTo("EN");
    assertThat(me.getAdmin()).isFalse();
    assertThat(me.getGdprTrained()).isFalse();
    assertThat(me.getRecoveryEmailUnverified()).isFalse();
    assertThat(me.getHasAvatar()).isFalse();
    assertThat(me.getMembershipsList()).isEmpty();
  }

  @Test
  void adminRightsAndTrainingAreShown() {
    var alice = given.admin("alice");
    db.update("INSERT INTO g_gdpr_trained(user_id,created_at) VALUES(?,now())", alice.uuid());

    var me = new OwnAccount(signIn(alice)).show();

    assertThat(me.getAdmin()).isTrue();
    assertThat(me.getGdprTrained()).isTrue();
  }

  @Test
  void theNewestGroupComesFirst() {
    var digit = given.superGroup("digit", "committee");
    var retired = given.superGroup("didit", "alumni");
    var chairman = given.post("Chairman");
    var member = given.post("Member");
    var old = given.group("digit-20", digit, 2020, 2021);
    var newest = given.group("digit-24", digit, 2024, null);
    var middle = given.group("didit-22", retired, 2022, null);
    given.membership(bob, old, member);
    given.membership(bob, newest, chairman, "Kingpin");
    given.membership(bob, middle, member);
    given.membership(given.member("carol"), newest, member);

    var memberships = own.show().getMembershipsList();

    assertThat(memberships)
        .extracting(MyMembership::getGroupName)
        .containsExactly("digit-24 24", "didit-22 22", "digit-20 20/21");
    assertThat(memberships).extracting(MyMembership::getAlumni).containsExactly(false, true, false);
    var first = memberships.getFirst();
    assertThat(first.getGroupId()).isEqualTo(newest.toString());
    assertThat(first.getSuperGroupId()).isEqualTo(digit.toString());
    assertThat(first.getPostId()).isEqualTo(chairman.toString());
    assertThat(first.getPostName()).isEqualTo("Chairman");
    assertThat(first.getOwnPostName()).isEqualTo("Kingpin");
    assertThat(first.getGroupVersion()).isEqualTo(1);
    assertThat(first.getBannerVersion())
        .isEqualTo(browser.session().getDefaultGroupBannerVersion());
    assertThat(memberships.getLast().getOwnPostName()).isEmpty();
  }

  @Test
  void peopleChangeTheirNamesAndLanguage() {
    own.save(own.open().setNick("Bobban").setFirstName("Bo").setLastName("Berg").setLanguage("SV"));

    var me = own.show();
    assertThat(me.getNick()).isEqualTo("Bobban");
    assertThat(me.getFirstName()).isEqualTo("Bo");
    assertThat(me.getLastName()).isEqualTo("Berg");
    assertThat(me.getLanguage()).isEqualTo("SV");
    assertThat(me.getEmail()).isEqualTo("bobby@example.org");
    assertThat(me.getAcceptanceYear()).isEqualTo(2020);
    assertThat(browser.session().getUser().getNick()).isEqualTo("Bobban");
  }

  @Test
  void everyFieldThatIsWrongIsReportedAtOnce() {
    var refused =
        refused(() ->
            own.save(
                UpdateMeRequest.newBuilder()
                    .setFirstName("n".repeat(51))
                    .setLastName("O'Neill")
                    .setLanguage("DE")));

    assertThat(refused.code()).isEqualTo("invalid_argument");
    assertThat(refused.fields())
        .isEqualTo(
            Map.of(
                "nick", "Cannot be empty",
                "firstName", "Must be between 1 and 50",
                "lastName", "Cannot have illegal html characters",
                "language", "Choose Swedish or English"));
    assertThat(own.show().getFirstName()).isEqualTo("Test");
  }

  @Test
  void aCorrectionByAnAdminIsNotOverwrittenByAFormOpenedBefore() {
    var form = own.open().setNick("Bobban");
    var admin = Users.of(signIn(given.admin("alice")));
    admin.save(admin.open(bob).setLastName("Corrected"));

    var refused = refused(() -> own.save(form));

    assertThat(refused.code()).isEqualTo("aborted");
    assertThat(refused.text()).startsWith("This item was modified by someone else");
    assertThat(own.show().getNick()).isEqualTo("bobby");
    assertThat(own.show().getLastName()).isEqualTo("Corrected");
    own.save(form.clearLoaded());
    assertThat(own.show().getNick()).isEqualTo("Bobban");
    assertThat(own.show().getLastName()).isEqualTo("Person");
  }

  @Test
  void aFormStaysCurrentWhenWhatItDoesNotShowChanges() {
    var form = own.open().setNick("Bobban");
    var admin = Users.of(signIn(given.admin("alice")));
    admin.save(admin.open(bob).setEmail("right@example.org").setAcceptanceYear(2018));
    own.setAvatar(Pictures.png());

    own.save(form);

    var me = own.show();
    assertThat(me.getNick()).isEqualTo("Bobban");
    assertThat(me.getHasAvatar()).isTrue();
    assertThat(me.getEmail()).isEqualTo("right@example.org");
    assertThat(me.getAcceptanceYear()).isEqualTo(2018);
  }

  @Test
  void aFormStaysCurrentWhenThePasswordChanges() {
    var form = own.open().setNick("Bobban");
    new OwnAccount(signIn(bob)).changePassword(Given.PASSWORD, "another long password");

    new OwnAccount(signIn(bob)).save(form);

    assertThat(Passwords.accepted(browser(), "bobby", "another long password")).isTrue();
    assertThat(new OwnAccount(signIn(bob)).show().getNick()).isEqualTo("Bobban");
  }

  @Test
  void ofTwoFormsOpenedTogetherAndSavedTogetherOneIsRefused() throws Exception {
    var forms = Stream.of(own.open().setNick("First"), own.open().setNick("Second")).toList();
    try (var lock = hold("SELECT 1 FROM g_user WHERE user_id=? FOR UPDATE", bob.uuid())) {
      var saves =
          forms.stream()
              .map(form ->
                  inBackground(() -> {
                    own.save(form);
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
    var form = own.open();

    own.save(form.setNick("First"));

    assertThat(refused(() -> own.save(form.setNick("Second"))).code()).isEqualTo("aborted");
    assertThat(own.show().getNick()).isEqualTo("First");
  }

  @Test
  void anAccountDeletedWhileItsProfileIsSavedDoesNotComeBack() throws Exception {
    var form = own.open().setNick("Bobban");
    try (var lock = hold("SELECT 1 FROM g_user WHERE user_id=? FOR UPDATE", bob.uuid())) {
      var saving =
          inBackground(() -> {
            own.save(form);
            return null;
          });
      lock.awaitWaiter().db().update("DELETE FROM g_user WHERE user_id=?", bob.uuid());
      lock.commit();
      assertThat(refused(saving::answer).code()).isEqualTo("not_found");
    }

    assertThat(Stored.tablesWith(db, bob.id())).isEmpty();
  }
}
