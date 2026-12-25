package it.chalmers.gamma.accounts;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import it.chalmers.gamma.access.AccessGuard;
import it.chalmers.gamma.access.UserId;
import it.chalmers.gamma.people.AcceptanceYear;
import it.chalmers.gamma.people.Cid;
import it.chalmers.gamma.people.FirstName;
import it.chalmers.gamma.people.GammaUser;
import it.chalmers.gamma.people.Language;
import it.chalmers.gamma.people.LastName;
import it.chalmers.gamma.people.Nick;
import it.chalmers.gamma.people.UserExtended;
import it.chalmers.gamma.platform.Email;
import it.chalmers.gamma.signin.CredentialRepository;
import it.chalmers.gamma.signin.CurrentPassword;
import it.chalmers.gamma.signin.RecentSignIn;
import it.chalmers.gamma.signin.UnencryptedPassword;
import it.chalmers.gamma.testing.TestActor;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class ChangePasswordTest {
  private final TestActor actors = new TestActor();

  private static final String LEGACY_PASSWORD = "å".repeat(40);

  private final UserId userId = new UserId(UUID.randomUUID());
  private boolean hasPassword = true;
  private final List<String> calls = new ArrayList<>();

  @BeforeEach
  void signIn() {
    GammaUser me =
        new GammaUser(
            this.userId,
            new Cid("jhalpert"),
            new Nick("Jim"),
            new FirstName("Jim"),
            new LastName("Halpert"),
            new AcceptanceYear(2020),
            Language.EN,
            new UserExtended(new Email("jim@example.com"), 1, false, null));
    actors.signIn(me.id(), false);
  }

  @Test
  void aCurrentPasswordSetUnderOlderRulesIsCheckedAsTyped() {
    assertThrows(IllegalArgumentException.class, () -> new UnencryptedPassword(LEGACY_PASSWORD));

    assertTrue(CurrentPassword.matches(users(), this.userId, LEGACY_PASSWORD));
    assertFalse(CurrentPassword.matches(users(), this.userId, LEGACY_PASSWORD + "x"));
    assertFalse(CurrentPassword.matches(users(), this.userId, ""));
    assertFalse(CurrentPassword.matches(users(), this.userId, null));
  }

  @ParameterizedTest
  @ValueSource(strings = {"", "short", "wrong-password-1337"})
  void aWrongCurrentPasswordIsReportedAsWrong(String currentPassword) {
    UserPasswords facade = facade();
    assertThrows(
        UserPasswords.PasswordIncorrectException.class,
        () ->
            facade.updatePassword(
                new UserPasswords.UpdatePassword(
                    currentPassword, "New-password-1337", "New-password-1337")));
    assertEquals(List.of(), this.calls.stream().filter(call -> !isCheck(call)).toList());
  }

  @Test
  void aPasswordlessAccountCannotSetAPasswordUsingChangePassword() {
    hasPassword = false;
    assertThrows(
        UserPasswords.PasswordIncorrectException.class,
        () ->
            facade()
                .updatePassword(
                    new UserPasswords.UpdatePassword(
                        "password1337", "New-password-1337", "New-password-1337")));
    assertEquals(List.of("lockSignInMethods", "hasPassword"), calls);
  }

  private static boolean isCheck(String call) {
    return List.of("lockSignInMethods", "hasPassword", "checkPassword").contains(call);
  }

  private CredentialRepository users() {
    return (CredentialRepository)
        Proxy.newProxyInstance(
            CredentialRepository.class.getClassLoader(),
            new Class<?>[] {CredentialRepository.class},
            (proxy, method, args) -> {
              this.calls.add(method.getName());
              return switch (method.getName()) {
                case "hasPassword" -> hasPassword;
                case "checkPassword" ->
                    args[1].equals("password1337") || args[1].equals(LEGACY_PASSWORD);
                case "lockSignInMethods", "setPassword", "revokeSessions" -> null;
                default -> throw new AssertionError(method.getName());
              };
            });
  }

  private UserPasswords facade() {
    CredentialRepository users = users();
    return new UserPasswords(
        new AccessGuard(actors, null),
        users,
        new RecentSignIn() {
          @Override
          public boolean isRecent() {
            return true;
          }

          @Override
          public boolean isCurrent() {
            return true;
          }
        },
        event -> {},
        null);
  }
}
