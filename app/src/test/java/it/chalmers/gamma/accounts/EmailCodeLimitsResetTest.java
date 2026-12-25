package it.chalmers.gamma.accounts;

import static org.junit.jupiter.api.Assertions.assertEquals;

import it.chalmers.gamma.access.AccessGuard;
import it.chalmers.gamma.access.UserId;
import it.chalmers.gamma.mail.MailService;
import it.chalmers.gamma.people.AcceptanceYear;
import it.chalmers.gamma.people.AdminRepository;
import it.chalmers.gamma.people.Cid;
import it.chalmers.gamma.people.FirstName;
import it.chalmers.gamma.people.GammaUser;
import it.chalmers.gamma.people.Language;
import it.chalmers.gamma.people.LastName;
import it.chalmers.gamma.people.Nick;
import it.chalmers.gamma.people.UserExtended;
import it.chalmers.gamma.platform.Email;
import it.chalmers.gamma.platform.ThrottlingService;
import it.chalmers.gamma.registration.PasswordResetRepository;
import it.chalmers.gamma.registration.PasswordResetToken;
import it.chalmers.gamma.registration.UserResetPasswordFacade;
import it.chalmers.gamma.signin.AccountRevocations;
import it.chalmers.gamma.signin.AuthorizationRevocations;
import it.chalmers.gamma.signin.EmailSignInCodes;
import it.chalmers.gamma.signin.PasskeyRepository;
import it.chalmers.gamma.signin.RecentSignIn;
import it.chalmers.gamma.signin.SignInLimitReset;
import it.chalmers.gamma.signin.TotpCodeLimit;
import it.chalmers.gamma.signin.TotpRepository;
import it.chalmers.gamma.testing.AccountStub;
import it.chalmers.gamma.testing.TestActor;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class EmailCodeLimitsResetTest {
  private final TestActor actors = new TestActor();

  private final UserId userId = new UserId(UUID.randomUUID());
  private final List<String> resets = new ArrayList<>();
  private final ThrottlingService throttling =
      new ThrottlingService(null) {
        @Override
        public void reset(String key) {
          EmailCodeLimitsResetTest.this.resets.add(key);
        }
      };
  private final EmailSignInCodes emailCodes =
      new EmailSignInCodes(this.throttling, null, null, null, null);
  private final TotpCodeLimit totpCodes = new TotpCodeLimit(this.throttling, event -> {});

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
    actors.signIn(me.id(), false);

    AccountStub users =
        proxy(
            AccountStub.class,
            name ->
                switch (name) {
                  case "hasPassword", "checkPassword" -> true;
                  case "lockSignInMethods", "setPassword", "revokeSessions" -> null;
                  default -> throw new AssertionError(name);
                });

    new UserPasswords(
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
            new AccountRevocations(
                users,
                null,
                null,
                proxy(AuthorizationRevocations.class, name -> null),
                proxy(MailService.class, name -> null),
                event ->
                    new SignInLimitReset(totpCodes, emailCodes)
                        .reset((SignInLimitReset.Requested) event)))
        .updatePassword(
            new UserPasswords.UpdatePassword(
                "password1337", "New-password-1337", "New-password-1337"));

    assertEmailLimitsReset();
  }

  @Test
  void startingPasskeySetupFromTheResetLinkLiftsTheEmailCodeLimits() {
    AccountStub users =
        proxy(
            AccountStub.class,
            name ->
                switch (name) {
                  case "isEmailRecoveryEnabled" -> true;
                  case "lockSignInMethods", "removePassword", "revokeSessions" -> null;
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
            new AccessGuard(actors, null),
            users,
            users,
            tokens,
            proxy(AdminRepository.class, name -> false),
            proxy(TotpRepository.class, name -> false),
            proxy(PasskeyRepository.class, name -> null),
            event -> {},
            new AccountRevocations(
                users,
                null,
                null,
                proxy(AuthorizationRevocations.class, name -> null),
                proxy(MailService.class, name -> null),
                event ->
                    new SignInLimitReset(totpCodes, emailCodes)
                        .reset((SignInLimitReset.Requested) event)))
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
