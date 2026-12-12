package it.chalmers.gamma.app.user;

import static org.junit.jupiter.api.Assertions.assertEquals;

import it.chalmers.gamma.app.admin.domain.AdminRepository;
import it.chalmers.gamma.app.authentication.AccessGuard;
import it.chalmers.gamma.app.common.Email;
import it.chalmers.gamma.app.signin.EmailSignInCodes;
import it.chalmers.gamma.app.signin.TotpCodeLimit;
import it.chalmers.gamma.app.signin.domain.PasskeyRepository;
import it.chalmers.gamma.app.signin.domain.RecentSignIn;
import it.chalmers.gamma.app.signin.domain.TotpRepository;
import it.chalmers.gamma.app.throttling.ThrottlingService;
import it.chalmers.gamma.app.user.domain.AcceptanceYear;
import it.chalmers.gamma.app.user.domain.Cid;
import it.chalmers.gamma.app.user.domain.FirstName;
import it.chalmers.gamma.app.user.domain.GammaUser;
import it.chalmers.gamma.app.user.domain.Language;
import it.chalmers.gamma.app.user.domain.LastName;
import it.chalmers.gamma.app.user.domain.Nick;
import it.chalmers.gamma.app.user.domain.UserExtended;
import it.chalmers.gamma.app.user.domain.UserId;
import it.chalmers.gamma.app.user.domain.UserRepository;
import it.chalmers.gamma.app.user.passwordreset.UserResetPasswordFacade;
import it.chalmers.gamma.app.user.passwordreset.domain.PasswordResetRepository;
import it.chalmers.gamma.app.user.passwordreset.domain.PasswordResetToken;
import it.chalmers.gamma.security.authentication.AuthenticationExtractor;
import it.chalmers.gamma.security.authentication.UserAuthentication;
import java.lang.reflect.Proxy;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.FactorGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

/**
 * Someone who knows the password can use up the email code limits. Every way of getting a new
 * password must lift them, or the owner is locked out after doing what the code mail tells them.
 */
class EmailCodeLimitsResetTest {

  private final UserId userId = new UserId(UUID.randomUUID());
  private final List<String> resets = new ArrayList<>();
  private final ThrottlingService throttling =
      new ThrottlingService(null) {
        @Override
        public void reset(String key) {
          EmailCodeLimitsResetTest.this.resets.add(key);
        }
      };
  private final EmailSignInCodes emailCodes = new EmailSignInCodes(this.throttling, null, null);
  private final TotpCodeLimit totpCodes = new TotpCodeLimit(this.throttling, event -> {});

  @AfterEach
  void clearContext() {
    SecurityContextHolder.clearContext();
  }

  @Test
  void changingThePasswordLiftsTheEmailCodeLimits() throws Exception {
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

    UserRepository users =
        proxy(
            UserRepository.class,
            name ->
                switch (name) {
                  case "hasPassword", "checkPassword" -> true;
                  case "lockSignInMethods", "setPassword", "revokeSessions" -> null;
                  default -> throw new AssertionError(name);
                });

    new MeFacade(
            new AccessGuard(new AuthenticationExtractor(), null),
            users,
            null,
            null,
            null,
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
            null,
            null,
            null,
            this.totpCodes,
            this.emailCodes)
        .updatePassword(
            new MeFacade.UpdatePassword("password1337", "New-password-1337", "New-password-1337"));

    assertEmailLimitsReset();
  }

  @Test
  void startingPasskeySetupFromTheResetLinkLiftsTheEmailCodeLimits() {
    UserRepository users =
        proxy(
            UserRepository.class,
            name ->
                switch (name) {
                  case "isEmailRecoveryEnabled" -> true;
                  case "lockSignInMethods", "removePassword", "revokeSessions" -> null;
                  case "sessionsRevokedAt" -> Optional.of(Instant.now());
                  default -> throw new AssertionError(name);
                });
    PasswordResetRepository tokens =
        proxy(
            PasswordResetRepository.class,
            name ->
                switch (name) {
                  case "getUserOfValidToken" -> Optional.of(this.userId);
                  case "useToken" -> this.userId;
                  default -> throw new AssertionError(name);
                });

    new UserResetPasswordFacade(
            new AccessGuard(new AuthenticationExtractor(), null),
            null,
            users,
            tokens,
            this.throttling,
            proxy(AdminRepository.class, name -> false),
            proxy(TotpRepository.class, name -> false),
            proxy(PasskeyRepository.class, name -> null),
            event -> {},
            this.totpCodes,
            this.emailCodes,
            "https://gamma.example.org")
        .useTokenToSetUpPasskey(PasswordResetToken.generate().value());

    assertEmailLimitsReset();
  }

  private void assertEmailLimitsReset() {
    String id = this.userId.value().toString();
    assertEquals(
        List.of("totp:" + id, "sign-in-email-code:" + id, "sign-in-email-mail:" + id), this.resets);
  }

  @FunctionalInterface
  private interface Handler {
    Object handle(String method);
  }

  @SuppressWarnings("unchecked")
  private static <T> T proxy(Class<T> type, Handler handler) {
    return (T)
        Proxy.newProxyInstance(
            type.getClassLoader(),
            new Class<?>[] {type},
            (proxy, method, args) -> handler.handle(method.getName()));
  }
}
