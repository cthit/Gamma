package it.chalmers.gamma.accounts;

import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.rpc.v1.GetPasswordResetRequest;
import it.chalmers.gamma.rpc.v1.PasswordResetServiceRpc;
import it.chalmers.gamma.testing.Background;
import it.chalmers.gamma.testing.Browser;
import it.chalmers.gamma.testing.GammaTest;
import it.chalmers.gamma.testing.Given;
import it.chalmers.gamma.testing.Person;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.security.crypto.bcrypt.BCrypt;

class ChangingPasswordTest extends GammaTest {

  private static final String NEXT = "another long password";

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
  void theNewPasswordReplacesTheOldOne() {
    own.changePassword(Given.PASSWORD, NEXT);

    assertThat(passwordWorks("bobby", NEXT)).isTrue();
    assertThat(passwordWorks("bobby", Given.PASSWORD)).isFalse();
  }

  @Test
  void aNewPasswordSignsThePersonOutEverywhere() {
    var other = signIn(bob);
    var alice = signIn(given.member("alice"));

    own.changePassword(Given.PASSWORD, NEXT);

    assertThat(browser.session().hasUser()).isFalse();
    assertThat(other.session().hasUser()).isFalse();
    assertThat(alice.session().hasUser()).isTrue();
  }

  enum FirstRequest {
    PASSWORD_CHANGE,
    OWNER_DELETION
  }

  @ParameterizedTest
  @EnumSource
  void revokingGrantsAndDeletingTheClientOwnerCanFinishInEitherOrder(FirstRequest first) {
    var users = Users.of(signIn(given.admin("admin")));
    var owner = given.member("alice");
    var higherId = given.client(new UUID(2, 0), "Calendar", owner);
    var lowerId = given.client(new UUID(1, 0), "Wiki", owner);
    given.grant(bob, lowerId);
    given.grant(bob, higherId);

    Runnable changePassword = () -> own.changePassword(Given.PASSWORD, NEXT);
    Runnable deleteOwner = () -> users.delete(owner);
    var changes =
        switch (first) {
          case PASSWORD_CHANGE ->
              hold(
                      "SELECT 1 FROM g_oauth_authorization WHERE client_uid=? FOR UPDATE",
                      lowerId.uuid())
                  .inOrder(changePassword, deleteOwner);
          case OWNER_DELETION ->
              hold("SELECT 1 FROM g_client WHERE client_uid=? FOR UPDATE", higherId.uuid())
                  .inOrder(deleteOwner, changePassword);
        };

    assertThat(changes).extracting(Background::outcome).containsExactly("done", "done");
    assertThat(passwordWorks("bobby", NEXT)).isTrue();
    assertThat(count("g_client")).isZero();
    assertThat(count("g_oauth_authorization")).isZero();
  }

  @Test
  void aPasswordChangeWaitsForItsClientsBeforeRemovingAnyGrant() {
    var calendar = given.officialClient("Calendar");
    var wiki = given.officialClient("Wiki");
    given.grant(bob, calendar);
    given.grant(bob, wiki);

    hold("SELECT 1 FROM g_client WHERE client_uid=? FOR UPDATE", wiki.uuid())
        .during(
            () -> own.changePassword(Given.PASSWORD, NEXT),
            other -> {
              assertThat(
                      other.queryForList("SELECT 1 FROM g_oauth_authorization FOR UPDATE NOWAIT"))
                  .hasSize(2);
              other.update("DELETE FROM g_client WHERE client_uid=?", wiki.uuid());
            });

    assertThat(count("g_oauth_authorization")).isZero();
    assertThat(count("g_client")).isOne();
  }

  @Test
  void twoPeopleUsingTheSameClientsCanChangeTheirPasswordsIndependently() {
    var alice = given.member("alice");
    var other = new OwnAccount(signIn(alice));
    for (var client : List.of(given.officialClient("Calendar"), given.officialClient("Wiki"))) {
      given.grant(bob, client);
      given.grant(alice, client);
    }

    try (var grants =
        hold("SELECT 1 FROM g_oauth_authorization WHERE user_id=? FOR UPDATE", bob.uuid())) {
      var waiting = grants.next(() -> own.changePassword(Given.PASSWORD, NEXT));
      inBackground(() -> other.changePassword(Given.PASSWORD, NEXT)).answer();
      assertThat(count("g_oauth_authorization WHERE user_id=?", alice.uuid())).isZero();
      grants.commit();
      waiting.answer();
    }

    assertThat(count("g_oauth_authorization")).isZero();
  }

  @Test
  void thePersonIsToldOfTheNewPassword() {
    own.changePassword(Given.PASSWORD, NEXT);

    assertThat(mailTo("bobby@example.org"))
        .singleElement()
        .satisfies(mail -> {
          assertThat(mail.subject())
              .isEqualTo("Your sign-in security at the IT division of Chalmers changed");
          assertThat(mail.body())
              .isEqualTo(
                  """
                  The sign-in security of account bobby changed.

                  Your password was changed and your previous sessions were revoked.

                  If you did not do this, contact ita@chalmers.it immediately.\
                  """);
        });
  }

  @Test
  void aWrongCurrentPasswordChangesNothingHoweverShortItIs() {
    var before = everythingStored();

    for (String wrong : List.of("", "short", "wrong horse battery", Given.PASSWORD + " ")) {
      var refused = refused(() -> own.changePassword(wrong, NEXT));

      assertThat(refused.code()).isEqualTo("invalid_argument");
      assertThat(refused.fields()).isEqualTo(Map.of("currentPassword", "Passwords not correct"));
    }
    assertThat(everythingStored()).isEqualTo(before);
    assertThat(browser.session().hasUser()).isTrue();
  }

  @Test
  void aNewPasswordHasToBeLongEnoughAndRepeated() {
    var tooShort = refused(() -> own.changePassword(Given.PASSWORD, "eleven char", ""));
    var tooLong = refused(() -> own.changePassword(Given.PASSWORD, "å".repeat(37)));
    var notRepeated = refused(() -> own.changePassword(Given.PASSWORD, NEXT, NEXT + "!"));

    assertThat(tooShort.fields())
        .isEqualTo(
            Map.of("newPassword", "Must be at least 12", "confirmNewPassword", "Cannot be empty"));
    assertThat(tooLong.fields()).containsEntry("newPassword", "Must be at most 72 bytes");
    assertThat(notRepeated.fields())
        .isEqualTo(Map.of("confirmNewPassword", "Passwords were not the same"));
    assertThat(passwordWorks("bobby", Given.PASSWORD)).isTrue();
  }

  @Test
  void twelveCharactersAreEnough() {
    own.changePassword(Given.PASSWORD, "twelve chars");

    assertThat(passwordWorks("bobby", "twelve chars")).isTrue();
  }

  @Test
  void aCurrentPasswordFromBeforeTheLimitIsAcceptedAsItIsTyped() {
    String old = "å".repeat(40);
    db.update(
        "UPDATE g_user SET password=? WHERE user_id=?",
        "{bcrypt}" + BCrypt.hashpw("å".repeat(36), BCrypt.gensalt(4)),
        bob.uuid());

    own.changePassword(old, NEXT);

    assertThat(passwordWorks("bobby", NEXT)).isTrue();
  }

  @Test
  void someoneWithoutAPasswordCannotGetOneHere() {
    given.passkey(bob);
    given.noPassword(bob);
    var withPasskey = new OwnAccount(signIn(bob));

    for (String current : List.of("", Given.PASSWORD)) {
      var refused = refused(() -> withPasskey.changePassword(current, NEXT));

      assertThat(refused.fields()).isEqualTo(Map.of("currentPassword", "Passwords not correct"));
    }
    assertThat(db.queryForObject("SELECT password FROM g_user", String.class)).isNull();
  }

  @Test
  void anAccountWithoutAPasswordAcceptsNone() {
    given.noPassword(bob);

    assertThat(passwordWorks("bobby", Given.PASSWORD)).isFalse();
    assertThat(passwordWorks("bobby", "")).isFalse();
  }

  @Test
  void aPasswordChangeThatWaitedForAccountDeletionReportsTheMissingAccount() {
    var answer =
        hold(bob)
            .during(
                () -> refused(() -> own.changePassword(Given.PASSWORD, NEXT)),
                other -> other.update("DELETE FROM g_user WHERE user_id=?", bob.uuid()));

    assertThat(answer.code()).isEqualTo("not_found");
    assertThat(mailTo(bob.email())).isEmpty();
  }

  @Test
  void aSessionThatIsRevokedMeanwhileDoesNotChangeThePassword() {
    var refused =
        refused(() ->
            hold(bob)
                .during(
                    () -> own.changePassword(Given.PASSWORD, NEXT),
                    other ->
                        other.update(
                            "UPDATE g_user SET sessions_revoked_at=now() WHERE user_id=?",
                            bob.uuid())));

    assertThat(refused.code()).isEqualTo("permission_denied");
    assertThat(passwordWorks("bobby", Given.PASSWORD)).isTrue();
  }

  @Test
  void aNewPasswordEndsAMailedResetLink() {
    var token = passwordResetLink();
    assertThat(resetLinkWorks(token)).isTrue();

    own.changePassword(Given.PASSWORD, NEXT);

    assertThat(resetLinkWorks(token)).isFalse();
  }

  @Test
  void aNewPasswordGivesFreshAttemptsAtCodes() {
    useUpCodes();

    own.changePassword(Given.PASSWORD, NEXT);

    assertThat(redis.keys("throttle:*" + bob.id())).isEmpty();
  }

  @Test
  void aNewPasswordThatIsNotSavedGivesNoFreshAttempts() {
    useUpCodes();
    var before = everythingStored();

    try (var _ = failing("INSERT ON g_notification_outbox")) {
      assertThat(refused(() -> own.changePassword(Given.PASSWORD, NEXT)).code())
          .isEqualTo("internal");
    }

    assertThat(everythingStored()).isEqualTo(before);
    assertThat(browser.session().hasUser()).isTrue();
    assertThat(redis.keys("throttle:*" + bob.id())).hasSize(3);
  }

  @Test
  void settingUpAPasskeyFromTheResetLinkGivesFreshAttemptsAtCodes() {
    useUpCodes();
    var forgetful = browser();

    var answer = forgetful.post("/forgot-password/finalize/passkey", "token", passwordResetLink());

    assertThat(answer.location()).isEqualTo("/sign-in-setup");
    assertThat(redis.keys("throttle:*" + bob.id())).isEmpty();
  }

  private void useUpCodes() {
    for (String limit : List.of("totp:", "sign-in-email-code:", "sign-in-email-mail:")) {
      redis.opsForValue().set("throttle:" + limit + bob.id(), "10");
    }
  }

  private String passwordResetLink() {
    db.update(
        """
        INSERT INTO g_password_reset(token,user_id,created_at)
        VALUES(encode(sha256('resettoken'),'hex'),?,now())
        """,
        bob.uuid());
    return "resettoken";
  }

  private boolean resetLinkWorks(String token) {
    return browser()
        .rpc(PasswordResetServiceRpc.class)
        .getPasswordReset(GetPasswordResetRequest.newBuilder().setToken(token).build())
        .getValid();
  }
}
