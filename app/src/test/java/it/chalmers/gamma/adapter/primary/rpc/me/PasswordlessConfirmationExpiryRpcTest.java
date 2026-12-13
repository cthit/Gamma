package it.chalmers.gamma.adapter.primary.rpc.me;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import it.chalmers.gamma.adapter.primary.rpc.RpcCode;
import it.chalmers.gamma.adapter.primary.rpc.RpcException;
import it.chalmers.gamma.app.admin.UsableAdminGuard;
import it.chalmers.gamma.app.authentication.AccessGuard;
import it.chalmers.gamma.app.common.Email;
import it.chalmers.gamma.app.signin.SignInRequirements;
import it.chalmers.gamma.app.throttling.ThrottlingService;
import it.chalmers.gamma.app.user.DeleteAccount;
import it.chalmers.gamma.app.user.domain.AcceptanceYear;
import it.chalmers.gamma.app.user.domain.Cid;
import it.chalmers.gamma.app.user.domain.CredentialRepository;
import it.chalmers.gamma.app.user.domain.FirstName;
import it.chalmers.gamma.app.user.domain.GammaUser;
import it.chalmers.gamma.app.user.domain.Language;
import it.chalmers.gamma.app.user.domain.LastName;
import it.chalmers.gamma.app.user.domain.Nick;
import it.chalmers.gamma.app.user.domain.SessionState;
import it.chalmers.gamma.app.user.domain.UserExtended;
import it.chalmers.gamma.app.user.domain.UserId;
import it.chalmers.gamma.app.user.domain.UserRepository;
import it.chalmers.gamma.app.user.emailchange.UserEmailChangeFacade;
import it.chalmers.gamma.rpc.v1.DeleteAccountRequest;
import it.chalmers.gamma.rpc.v1.Redirect;
import it.chalmers.gamma.rpc.v1.RequestEmailChangeRequest;
import it.chalmers.gamma.security.authentication.AuthenticationExtractor;
import it.chalmers.gamma.security.authentication.UserAuthentication;
import it.chalmers.gamma.security.signin.RecentSignInCheck;
import it.chalmers.gamma.security.signin.SignInAuthorizationManagers;
import java.lang.reflect.Proxy;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.FactorGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

class PasswordlessConfirmationExpiryRpcTest {

  @AfterEach
  void clearContext() {
    SecurityContextHolder.clearContext();
    RequestContextHolder.resetRequestAttributes();
  }

  @Test
  void passwordlessEmailChangeRedirectsToConfirmWithoutBurningThrottle() throws Exception {
    GammaUser user = sampleUser();
    signIn(user);

    CredentialRepository userRepository =
        proxy(
            CredentialRepository.class,
            (method, args) ->
                switch (method.getName()) {
                  case "lockSignInMethods" -> null;
                  case "isLocked", "hasPassword" -> false;
                  case "sessions" -> new SessionState(0, null);
                  default -> throw new UnsupportedOperationException(method.getName());
                });
    ThrottlingService throttlingService =
        new ThrottlingService(null) {
          @Override
          public boolean canProceed(String key, int maxAttemptsPerDay) {
            return fail("Throttle should not be consumed when confirmation expired");
          }
        };
    var expired = passwordlessSignIn();

    var facade =
        new UserEmailChangeFacade(
            new AccessGuard(new AuthenticationExtractor(), null),
            proxy(
                UserRepository.class,
                (method, args) ->
                    switch (method.getName()) {
                      case "get" -> Optional.of(user);
                      default -> throw new UnsupportedOperationException(method.getName());
                    }),
            userRepository,
            null,
            null,
            null,
            throttlingService,
            expired,
            org.springframework.transaction.support.TransactionOperations.withoutTransaction(),
            () -> true,
            "http://localhost");

    assertThrows(
        UserEmailChangeFacade.ConfirmationExpiredException.class,
        () -> facade.requestEmailChange("new@example.com", ""));

    var rpc = new MeRpc(null, null, facade, null, null, null, null);
    call();
    assertTrue(
        redirectOf(() ->
                rpc.requestEmailChange(
                    RequestEmailChangeRequest.newBuilder().setNewEmail("new@example.com").build()))
            .startsWith("/login/confirm?return-to="));
  }

  @Test
  void passwordlessAccountDeletionRedirectsToConfirmWhenExpired() throws Exception {
    GammaUser user = sampleUser();
    signIn(user);

    CredentialRepository userRepository =
        proxy(
            CredentialRepository.class,
            (method, args) ->
                switch (method.getName()) {
                  case "lockSignInMethods" -> null;
                  case "hasPassword" -> false;
                  default -> throw new UnsupportedOperationException(method.getName());
                });
    UsableAdminGuard guard =
        new UsableAdminGuard(null, new AuthenticationExtractor()) {
          @Override
          public Check lock() {
            return null;
          }
        };
    var expired = passwordlessSignIn();

    var facade =
        new DeleteAccount(
            new AccessGuard(new AuthenticationExtractor(), null),
            userRepository,
            null,
            expired,
            guard,
            null);

    assertThrows(
        DeleteAccount.ConfirmationExpiredException.class, () -> facade.deleteMe("", false));

    var rpc = new AccountDeletionRpc(facade, null, null);
    call();
    assertTrue(
        redirectOf(() -> rpc.deleteAccount(DeleteAccountRequest.getDefaultInstance()))
            .startsWith("/login/confirm?return-to="));
  }

  private static RecentSignInCheck passwordlessSignIn() {
    SignInRequirements account =
        id ->
            Optional.of(
                new SignInRequirements.UserSignInMethods(
                    id, false, false, true, false, false, false, new SessionState(0, null)));
    return new RecentSignInCheck(new SignInAuthorizationManagers(account, null));
  }

  private static void call() {
    var request = new MockHttpServletRequest("POST", "/rpc/gamma.web.v1.MeService/Method");
    request.setServletPath("/rpc/gamma.web.v1.MeService/Method");
    request.addHeader("X-Gamma-Page", "/");
    RequestContextHolder.setRequestAttributes(
        new ServletRequestAttributes(request, new MockHttpServletResponse()));
  }

  private static String redirectOf(org.junit.jupiter.api.function.Executable call) {
    RpcException error = assertThrows(RpcException.class, call);
    assertEquals(RpcCode.UNAUTHENTICATED, error.code());
    return ((Redirect) error.details().getFirst()).getLocation();
  }

  private static GammaUser sampleUser() {
    return new GammaUser(
        new UserId(UUID.randomUUID()),
        new Cid("jhalpert"),
        new Nick("Jim"),
        new FirstName("Jim"),
        new LastName("Halpert"),
        new AcceptanceYear(2020),
        Language.EN,
        new UserExtended(new Email("jim@example.com"), 1, false, null));
  }

  private static void signIn(GammaUser user) {
    var token =
        UsernamePasswordAuthenticationToken.authenticated(
            user.id().value().toString(),
            null,
            List.of(
                FactorGrantedAuthority.withAuthority(FactorGrantedAuthority.WEBAUTHN_AUTHORITY)
                    .issuedAt(Instant.now().minusSeconds(900))
                    .build()));
    token.setDetails(new UserAuthentication(user.id(), false));
    SecurityContextHolder.getContext().setAuthentication(token);
  }

  @FunctionalInterface
  private interface Handler {
    Object handle(java.lang.reflect.Method method, Object[] args);
  }

  @SuppressWarnings("unchecked")
  private static <T> T proxy(Class<T> type, Handler handler) {
    return (T)
        Proxy.newProxyInstance(
            type.getClassLoader(),
            new Class<?>[] {type},
            (proxy, method, args) -> handler.handle(method, args));
  }
}
