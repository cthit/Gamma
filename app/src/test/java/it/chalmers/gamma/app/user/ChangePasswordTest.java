package it.chalmers.gamma.app.user;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import it.chalmers.gamma.app.authentication.AccessGuard;
import it.chalmers.gamma.app.common.Email;
import it.chalmers.gamma.app.signin.domain.RecentSignIn;
import it.chalmers.gamma.app.user.domain.AcceptanceYear;
import it.chalmers.gamma.app.user.domain.Cid;
import it.chalmers.gamma.app.user.domain.FirstName;
import it.chalmers.gamma.app.user.domain.GammaUser;
import it.chalmers.gamma.app.user.domain.Language;
import it.chalmers.gamma.app.user.domain.LastName;
import it.chalmers.gamma.app.user.domain.Nick;
import it.chalmers.gamma.app.user.domain.UnencryptedPassword;
import it.chalmers.gamma.app.user.domain.UserExtended;
import it.chalmers.gamma.app.user.domain.UserId;
import it.chalmers.gamma.app.user.domain.UserRepository;
import it.chalmers.gamma.security.authentication.AuthenticationExtractor;
import it.chalmers.gamma.security.authentication.UserAuthentication;
import java.lang.reflect.Proxy;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.FactorGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

class ChangePasswordTest {

  private static final String LEGACY_PASSWORD = "å".repeat(40);

  private final UserId userId = new UserId(UUID.randomUUID());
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
    var token =
        UsernamePasswordAuthenticationToken.authenticated(
            this.userId.value().toString(),
            null,
            List.of(
                FactorGrantedAuthority.withAuthority(FactorGrantedAuthority.PASSWORD_AUTHORITY)
                    .issuedAt(Instant.now())
                    .build()));
    token.setDetails(new UserAuthentication(me, false));
    SecurityContextHolder.getContext().setAuthentication(token);
  }

  @AfterEach
  void clearContext() {
    SecurityContextHolder.clearContext();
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

  private static boolean isCheck(String call) {
    return List.of("lockSignInMethods", "hasPassword", "checkPassword").contains(call);
  }

  private UserRepository users() {
    return (UserRepository)
        Proxy.newProxyInstance(
            UserRepository.class.getClassLoader(),
            new Class<?>[] {UserRepository.class},
            (proxy, method, args) -> {
              this.calls.add(method.getName());
              return switch (method.getName()) {
                case "hasPassword" -> true;
                case "checkPassword" ->
                    args[1].equals("password1337") || args[1].equals(LEGACY_PASSWORD);
                case "lockSignInMethods", "setPassword", "revokeSessions" -> null;
                default -> throw new AssertionError(method.getName());
              };
            });
  }

  private UserPasswords facade() {
    UserRepository users = users();
    return new UserPasswords(
        new AccessGuard(new AuthenticationExtractor(), null),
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
        null,
        null);
  }
}
