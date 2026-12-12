package it.chalmers.gamma.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import it.chalmers.gamma.adapter.secondary.jpa.user.TrustedUserDetailsRepository;
import it.chalmers.gamma.app.admin.domain.AdminRepository;
import it.chalmers.gamma.app.authentication.AccessGuard;
import it.chalmers.gamma.app.user.domain.AcceptanceYear;
import it.chalmers.gamma.app.user.domain.Cid;
import it.chalmers.gamma.app.user.domain.FirstName;
import it.chalmers.gamma.app.user.domain.GammaUser;
import it.chalmers.gamma.app.user.domain.LastName;
import it.chalmers.gamma.app.user.domain.Nick;
import it.chalmers.gamma.app.user.domain.UserId;
import it.chalmers.gamma.security.authentication.AuthenticationExtractor;
import it.chalmers.gamma.security.authentication.GammaAuthentication;
import it.chalmers.gamma.security.authentication.SignInSetupAuthentication;
import it.chalmers.gamma.security.authentication.SigningInAuthentication;
import it.chalmers.gamma.security.authentication.UserAuthentication;
import it.chalmers.gamma.security.signin.AdminOnly;
import it.chalmers.gamma.security.signin.SignInAuthorizationManagers;
import it.chalmers.gamma.security.signin.SignInFactors;
import it.chalmers.gamma.security.signin.SignInRequirements;
import it.chalmers.gamma.security.signin.SignInRequirements.UserSignInMethods;
import it.chalmers.gamma.security.signin.SignInSetupAuthenticationToken;
import java.lang.reflect.Proxy;
import java.time.Instant;
import java.util.Arrays;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.authorization.AuthorizationManager;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.FactorGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;

class UpdateUserPrincipalFilterTest {

  private final UserId userId = new UserId(UUID.randomUUID());

  @AfterEach
  void clearContext() {
    SecurityContextHolder.clearContext();
  }

  @Test
  void clearsExpiredSetupSessionOnRecoveryLinkRequest() throws Exception {
    var filter = new UpdateUserPrincipalFilter(null, null, setupAllowed(false));
    var setup = setupToken();
    SecurityContextHolder.getContext().setAuthentication(setup);

    var request = new MockHttpServletRequest("GET", "/admin-recovery");
    request.setServletPath("/admin-recovery");
    var session = new MockHttpSession();
    request.setSession(session);

    filter.doFilter(request, new MockHttpServletResponse(), new MockFilterChain());

    assertNull(SecurityContextHolder.getContext().getAuthentication());
    assertTrue(session.isInvalid());
  }

  @Test
  void preservesExpiredSetupSessionOnSetupRouteSoExpiryBannerShows() throws Exception {
    var filter = new UpdateUserPrincipalFilter(null, null, setupAllowed(false));
    var setup = setupToken();
    SecurityContextHolder.getContext().setAuthentication(setup);

    var request = new MockHttpServletRequest("GET", "/sign-in-setup");
    request.setServletPath("/sign-in-setup");
    var session = new MockHttpSession();
    request.setSession(session);

    filter.doFilter(request, new MockHttpServletResponse(), new MockFilterChain());

    assertNotNull(SecurityContextHolder.getContext().getAuthentication());
    assertFalse(session.isInvalid());
  }

  @Test
  void preservesExpiredSetupSessionOnSetupCallsSoTheyEndWithTheExpiryNotice() throws Exception {
    var filter = new UpdateUserPrincipalFilter(null, null, setupAllowed(false));
    var setup = setupToken();
    SecurityContextHolder.getContext().setAuthentication(setup);

    var path = "/rpc/gamma.web.v1.SignInSetupService/SetSignInSetupPassword";
    var request = new MockHttpServletRequest("POST", path);
    request.setServletPath(path);
    var session = new MockHttpSession();
    request.setSession(session);

    filter.doFilter(request, new MockHttpServletResponse(), new MockFilterChain());

    assertNotNull(SecurityContextHolder.getContext().getAuthentication());
    assertFalse(session.isInvalid());
  }

  @Test
  void keepsActiveSetupSessionIntact() throws Exception {
    var filter = new UpdateUserPrincipalFilter(null, null, setupAllowed(true));
    var setup = setupToken();
    SecurityContextHolder.getContext().setAuthentication(setup);

    var request = new MockHttpServletRequest("GET", "/admin-recovery");
    request.setServletPath("/admin-recovery");
    var session = new MockHttpSession();
    request.setSession(session);

    filter.doFilter(request, new MockHttpServletResponse(), new MockFilterChain());

    assertNotNull(SecurityContextHolder.getContext().getAuthentication());
    assertFalse(session.isInvalid());
  }

  @Test
  void aSessionWithOnlyThePasswordIsStillSigningInUntilTheEmailCode() throws Exception {
    UserSignInMethods user = methods(false, true, false, false);

    assertSigningIn(user, SignInFactors.PASSWORD);
    assertSignedIn(user, false, SignInFactors.PASSWORD, SignInFactors.EMAIL);
  }

  @Test
  void aSessionWithOnlyThePasswordIsStillSigningInUntilTheAuthenticatorCode() throws Exception {
    UserSignInMethods user = methods(false, true, false, true);

    assertSigningIn(user, SignInFactors.PASSWORD);
    // The email code is not the step of an account with an authenticator app.
    assertSigningIn(user, SignInFactors.PASSWORD, SignInFactors.EMAIL);
    assertSignedIn(user, false, SignInFactors.PASSWORD, SignInFactors.TOTP);
  }

  @Test
  void anAdminWithOnlyThePasswordIsNeitherSignedInNorAnAdminUntilThePasskey() throws Exception {
    UserSignInMethods admin = methods(true, true, true, false);

    assertSigningIn(admin, SignInFactors.PASSWORD);
    assertSigningIn(admin, SignInFactors.PASSWORD, SignInFactors.EMAIL);
    assertSignedIn(admin, true, SignInFactors.PASSKEY);
  }

  @Test
  void aLockedUserIsNeverSignedIn() throws Exception {
    UserSignInMethods locked =
        new UserSignInMethods(this.userId, false, false, true, false, true, true, null);
    assertSigningIn(locked, SignInFactors.PASSKEY);
  }

  private void assertSigningIn(UserSignInMethods user, String... factors) throws Exception {
    GammaAuthentication authentication = filter(user, factors);
    assertInstanceOf(SigningInAuthentication.class, authentication);
    assertEquals(this.userId, ((SigningInAuthentication) authentication).gammaUser().id());

    assertFalse(
        AccessGuard.isSignedIn().validate(AuthenticationExtractor.getAuthentication(), null));
    assertFalse(AccessGuard.isAdmin().validate(AuthenticationExtractor.getAuthentication(), null));
    assertTrue(
        AccessGuard.isAtSignInStep().validate(AuthenticationExtractor.getAuthentication(), null));
    // Still not anonymous: registering and the like are for those who haven't started signing in.
    assertFalse(
        AccessGuard.isNotSignedIn().validate(AuthenticationExtractor.getAuthentication(), null));
    assertFalse(
        AdminOnly.of(this.<Object>granted())
            .authorize(() -> SecurityContextHolder.getContext().getAuthentication(), null)
            .isGranted());
  }

  private void assertSignedIn(UserSignInMethods user, boolean admin, String... factors)
      throws Exception {
    GammaAuthentication authentication = filter(user, factors);
    UserAuthentication signedIn = assertInstanceOf(UserAuthentication.class, authentication);
    assertEquals(this.userId, signedIn.gammaUser().id());
    assertEquals(admin, signedIn.isAdmin());

    assertTrue(
        AccessGuard.isSignedIn().validate(AuthenticationExtractor.getAuthentication(), null));
    assertEquals(
        admin, AccessGuard.isAdmin().validate(AuthenticationExtractor.getAuthentication(), null));
    assertTrue(
        AccessGuard.isAtSignInStep().validate(AuthenticationExtractor.getAuthentication(), null));
  }

  private GammaAuthentication filter(UserSignInMethods user, String... factors) throws Exception {
    SecurityContextHolder.clearContext();
    var token =
        UsernamePasswordAuthenticationToken.authenticated(
            this.userId.value().toString(),
            null,
            Arrays.stream(factors)
                .map(factor ->
                    (GrantedAuthority)
                        FactorGrantedAuthority.withAuthority(factor)
                            .issuedAt(Instant.now())
                            .build())
                .toList());
    SecurityContextHolder.getContext().setAuthentication(token);

    var filter = new UpdateUserPrincipalFilter(users(), admins(user.admin()), requirements(user));
    var request = new MockHttpServletRequest("POST", "/rpc/gamma.web.v1.SessionService/GetSession");
    request.setServletPath("/rpc/gamma.web.v1.SessionService/GetSession");
    MockFilterChain chain = new MockFilterChain();
    filter.doFilter(request, new MockHttpServletResponse(), chain);
    assertNotNull(chain.getRequest(), "the request goes on");

    return AuthenticationExtractor.getAuthentication();
  }

  private UserSignInMethods methods(
      boolean admin, boolean hasPassword, boolean hasPasskey, boolean hasTotp) {
    return new UserSignInMethods(
        this.userId, admin, hasPassword, hasPasskey, hasTotp, true, false, null);
  }

  private TrustedUserDetailsRepository users() {
    GammaUser user =
        new GammaUser(
            this.userId,
            new Cid("jhalpert"),
            new Nick("Jim"),
            new FirstName("Jim"),
            new LastName("Halpert"),
            new AcceptanceYear(2020),
            null,
            null);
    return new TrustedUserDetailsRepository(null) {
      @Override
      public GammaUser getGammaUser(UUID userId, Authentication authentication) {
        return user;
      }
    };
  }

  private static AdminRepository admins(boolean admin) {
    return (AdminRepository)
        Proxy.newProxyInstance(
            AdminRepository.class.getClassLoader(),
            new Class<?>[] {AdminRepository.class},
            (proxy, method, args) -> {
              if (method.getName().equals("isAdmin")) {
                return admin;
              }
              throw new UnsupportedOperationException(method.getName());
            });
  }

  private static SignInAuthorizationManagers requirements(UserSignInMethods user) {
    return new SignInAuthorizationManagers(
        new SignInRequirements(null, null, null, null) {
          @Override
          public Optional<UserSignInMethods> of(String name) {
            return Optional.of(user);
          }
        },
        null,
        null);
  }

  private <T> AuthorizationManager<T> granted() {
    return (authentication, object) -> new AuthorizationDecision(true);
  }

  private static SignInSetupAuthenticationToken setupToken() {
    return new SignInSetupAuthenticationToken(
        new SignInSetupAuthentication(
            UUID.randomUUID(), SignInSetupAuthentication.Reason.ADMIN_RECOVERY, Instant.now()));
  }

  private static SignInAuthorizationManagers setupAllowed(boolean allowed) {
    return new SignInAuthorizationManagers(null, null, null) {
      @Override
      public boolean isSetupStillAllowed(SignInSetupAuthenticationToken setup) {
        return allowed;
      }
    };
  }
}
