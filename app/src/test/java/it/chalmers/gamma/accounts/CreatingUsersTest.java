package it.chalmers.gamma.accounts;

import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.rpc.v1.CreateUserRequest;
import it.chalmers.gamma.testing.GammaTest;
import it.chalmers.gamma.testing.HeldLock;
import java.time.Year;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class CreatingUsersTest extends GammaTest {

  private Users users;

  @BeforeEach
  void anAdminIsSignedIn() {
    this.users = Users.of(signIn(given.admin("alice")));
  }

  @Test
  void aNewAccountHasWhatTheAdminFilledIn() {
    var id = users.create(Users.form("ninan").setEmail("Nina.Nyberg@Example.org"));

    var account = users.account(id);
    assertThat(account.getName()).isEqualTo("Nina 'Nick of ninan' Nyberg");
    assertThat(account.getCid()).isEqualTo("ninan");
    assertThat(account.getEmail()).isEqualTo("Nina.Nyberg@Example.org");
    assertThat(account.getAcceptanceYear()).isEqualTo(2021);
    assertThat(account.getLocked()).isFalse();
    assertThat(account.getGdprTrained()).isFalse();
    assertThat(account.getSelf()).isFalse();
    var signIn = account.getSignInMethods();
    assertThat(signIn.getHasPassword()).isTrue();
    assertThat(signIn.getEmailRecovery()).isTrue();
    assertThat(signIn.getAdmin()).isFalse();
    assertThat(signIn.getPasskeys()).isZero();
    assertThat(signIn.getAuthenticatorApp()).isFalse();
    assertThat(signIn.getRecoveryKey()).isFalse();
    assertThat(db.queryForObject("SELECT language FROM g_user WHERE cid='ninan'", String.class))
        .isEqualTo("SV");
    assertThat(mailTo("Nina.Nyberg@Example.org")).isEmpty();
  }

  @Test
  void aNewAccountSignsInWithItsPasswordAndItsEmailInAnyCase() {
    users.create(Users.form("ninan"));

    boolean accepted = passwordWorks("NINAN@example.ORG", "a long new password");

    assertThat(accepted).isTrue();
  }

  @Test
  void everyFieldThatIsWrongIsReportedAtOnce() {
    var form =
        CreateUserRequest.newBuilder()
            .setFirstName("<b>")
            .setNick("n".repeat(51))
            .setCid("Nina1")
            .setEmail("nina@example")
            .setPassword("eleven char")
            .setAcceptanceYear(2000)
            .setLanguage("DE");

    var refused = refused(() -> users.create(form));

    assertThat(refused.code()).isEqualTo("invalid_argument");
    assertThat(refused.text()).isEqualTo("Some fields are not valid");
    assertThat(refused.fields())
        .isEqualTo(
            Map.of(
                "firstName", "Cannot have illegal html characters",
                "lastName", "Cannot be empty",
                "nick", "Must be between 1 and 50",
                "cid", "Cid length must be between 4 and 12, and only have letters between a - z",
                "email", "Does not look like a valid email",
                "password", "Must be at least 12",
                "acceptanceYear", "Acceptance year must be between 2001 and current year",
                "language", "Choose Swedish or English"));
    assertThat(numberOfAccounts()).isEqualTo(1);
  }

  @Test
  void acceptanceYearsGoFrom2001ToThisYear() {
    int thisYear = Year.now().getValue();

    var first = users.create(Users.form("ninan").setAcceptanceYear(2001));
    var last = users.create(Users.form("nille").setAcceptanceYear(thisYear));
    var tooEarly = refused(() -> users.create(Users.form("olle").setAcceptanceYear(2000)));
    var tooLate = refused(() -> users.create(Users.form("olle").setAcceptanceYear(thisYear + 1)));

    assertThat(users.account(first).getAcceptanceYear()).isEqualTo(2001);
    assertThat(users.account(last).getAcceptanceYear()).isEqualTo(thisYear);
    assertThat(tooEarly.fields()).containsOnlyKeys("acceptanceYear");
    assertThat(tooLate.fields()).containsOnlyKeys("acceptanceYear");
  }

  @Test
  void aCidHasFourToTwelveLetters() {
    var shortest = users.create(Users.form("nina"));
    var longest = users.create(Users.form("ninaninanina"));

    for (String cid : new String[] {"nin", "ninaninaninan"}) {
      assertThat(refused(() -> users.create(Users.form(cid))).fields()).containsOnlyKeys("cid");
    }

    assertThat(users.account(shortest).getCid()).isEqualTo("nina");
    assertThat(users.account(longest).getCid()).isEqualTo("ninaninanina");
  }

  @Test
  void aTakenCidIsReportedAtTheCid() {
    given.lockedMember("bobby");

    var refused = refused(() -> users.create(Users.form("bobby").setEmail("new@example.org")));

    assertThat(refused.code()).isEqualTo("invalid_argument");
    assertThat(refused.fields()).isEqualTo(Map.of("cid", "Cid is already in use"));
    assertThat(numberOfAccounts()).isEqualTo(2);
  }

  @Test
  void theEmailOfALockedAccountIsTakenInAnyCase() {
    given.lockedMember("bobby");

    var refused = refused(() -> users.create(Users.form("ninan").setEmail("BOBBY@Example.org")));

    assertThat(refused.fields()).isEqualTo(Map.of("email", "Email is already in use"));
    assertThat(numberOfAccounts()).isEqualTo(2);
  }

  @Test
  void aCidTakenWhileTheAccountIsCreatedIsReportedAtTheCid() {
    var refused =
        refused(() ->
            holdNewAccount("ninan", "other@example.org")
                .during(() -> users.create(Users.form("ninan"))));

    assertThat(refused.fields()).isEqualTo(Map.of("cid", "Cid is already in use"));
    assertThat(numberOfAccounts()).isEqualTo(2);
  }

  @Test
  void anEmailTakenWhileTheAccountIsCreatedIsReportedAtTheEmail() {
    var refused =
        refused(() ->
            holdNewAccount("other", "NINAN@EXAMPLE.ORG")
                .during(() -> users.create(Users.form("ninan"))));

    assertThat(refused.fields()).isEqualTo(Map.of("email", "Email is already in use"));
    assertThat(numberOfAccounts()).isEqualTo(2);
  }

  private HeldLock holdNewAccount(String cid, String email) {
    return hold(
        """
        INSERT INTO g_user(user_id,cid,nick,first_name,last_name,email,language,acceptance_year,version,created_at,updated_at)
        VALUES(?,?,'x','x','x',?,'EN',2020,1,now(),now()) RETURNING cid
        """,
        UUID.randomUUID(),
        cid,
        email);
  }

  private int numberOfAccounts() {
    return count("g_user");
  }
}
