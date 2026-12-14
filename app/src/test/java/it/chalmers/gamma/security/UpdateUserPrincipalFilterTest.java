package it.chalmers.gamma.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import it.chalmers.gamma.app.authentication.AccessGuard;
import it.chalmers.gamma.app.signin.SignInRequirements.UserSignInMethods;
import it.chalmers.gamma.app.user.domain.SessionState;
import it.chalmers.gamma.app.user.domain.UserId;
import it.chalmers.gamma.security.authentication.AuthenticationExtractor;
import it.chalmers.gamma.security.authentication.GammaAuthentication;
import it.chalmers.gamma.security.authentication.SignInSetupAuthentication;
import it.chalmers.gamma.security.authentication.SigningInAuthentication;
import it.chalmers.gamma.security.authentication.UserAuthentication;
import it.chalmers.gamma.security.signin.AdminOnly;
import it.chalmers.gamma.security.signin.SignInAuthorizationManagers;
import it.chalmers.gamma.security.signin.SignInFactors;
import it.chalmers.gamma.security.signin.SignInSetupAuthenticationToken;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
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
import org.springframework.security.web.access.intercept.RequestAuthorizationContext;
import org.springframework.security.web.authentication.AbstractAuthenticationProcessingFilter;
import org.springframework.security.web.context.NullSecurityContextRepository;

class UpdateUserPrincipalFilterTest {

  private final UserId userId = new UserId(UUID.randomUUID());

  @AfterEach
  void clearContext() {
    SecurityContextHolder.clearContext();
  }

  @Test
  void clearsExpiredSetupSessionOnRecoveryLinkRequest() throws Exception {
    var filter = new UpdateUserPrincipalFilter(setupAllowed(false));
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
    var filter = new UpdateUserPrincipalFilter(setupAllowed(false));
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
    var filter = new UpdateUserPrincipalFilter(setupAllowed(false));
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
    var filter = new UpdateUserPrincipalFilter(setupAllowed(true));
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
  void aSessionThatIsLockedRevokedOrWithoutItsAccountIsClearedBeforeASignInStepCanBuildOnIt()
      throws Exception {
    var locked =
        new UserSignInMethods(
            this.userId, false, false, true, false, true, true, new SessionState(0, null));
    var laterGeneration =
        new UserSignInMethods(
            this.userId, false, true, false, true, true, false, new SessionState(1, null));
    var revokedBeforeGenerations =
        new UserSignInMethods(
            this.userId,
            false,
            true,
            false,
            true,
            true,
            false,
            new SessionState(0, Instant.now().plusSeconds(60)));
    for (Optional<UserSignInMethods> account :
        List.of(
            Optional.of(locked),
            Optional.of(laterGeneration),
            Optional.of(revokedBeforeGenerations),
            Optional.<UserSignInMethods>empty())) {
      SecurityContextHolder.getContext()
          .setAuthentication(session(SignInFactors.PASSWORD, SignInFactors.TOTP));
      var request = new MockHttpServletRequest("POST", "/login");
      request.setServletPath("/login");
      var session = new MockHttpSession();
      request.setSession(session);
      var chain = new MockFilterChain();

      new UpdateUserPrincipalFilter(new SignInAuthorizationManagers(id -> account, null))
          .doFilter(request, new MockHttpServletResponse(), chain);

      assertNull(SecurityContextHolder.getContext().getAuthentication());
      assertTrue(session.isInvalid());
      assertNotNull(chain.getRequest(), "the sign-in continues without the session");
    }
  }

  @Test
  void oneRequestReadsTheAccountOnceAndALaterSignInStepReadsItAgain() throws Exception {
    UserSignInMethods user = methods(true, true, true, false);
    var reads = new AtomicInteger();
    var signIn =
        new SignInAuthorizationManagers(
            id -> {
              reads.incrementAndGet();
              return Optional.of(user);
            },
            null);
    SecurityContextHolder.getContext().setAuthentication(session(SignInFactors.PASSKEY));
    var request = new MockHttpServletRequest("POST", "/rpc/gamma.web.v1.SessionService/GetSession");
    request.setServletPath("/rpc/gamma.web.v1.SessionService/GetSession");

    new UpdateUserPrincipalFilter(signIn)
        .doFilter(request, new MockHttpServletResponse(), new MockFilterChain());
    var session = SecurityContextHolder.getContext().getAuthentication();
    var call = new RequestAuthorizationContext(new HttpServletRequestWrapper(request));

    assertTrue(signIn.signedInUser().authorize(() -> session, call).isGranted());
    assertTrue(AdminOnly.of(signIn.signedIn()).authorize(() -> session, call).isGranted());
    assertTrue(signIn.recentlySignedIn().authorize(() -> session, call).isGranted());
    assertEquals(1, reads.get());

    var afterAnotherStep = session.toBuilder().build();
    assertTrue(signIn.signedIn().authorize(() -> afterAnotherStep, call).isGranted());
    assertEquals(2, reads.get());
    assertTrue(
        signIn
            .signedIn()
            .authorize(() -> session, new RequestAuthorizationContext(new MockHttpServletRequest()))
            .isGranted());
    assertEquals(3, reads.get());
  }

  @Test
  void aSessionFromBeforeGenerationsCannotLendItsFactorsToALaterGeneration() throws Exception {
    UserSignInMethods user = methods(false, true, false, true);
    assertSignedIn(user, false, SignInFactors.PASSWORD, SignInFactors.TOTP);
    var current = SecurityContextHolder.getContext().getAuthentication();
    assertTrue(current.getAuthorities().contains(SignInFactors.session(0)));
    assertFalse(SignInFactors.isRevoked(current, new SessionState(0, null)));

    var password =
        UsernamePasswordAuthenticationToken.authenticated(
            this.userId.value().toString(),
            null,
            List.of(
                SignInFactors.session(1),
                FactorGrantedAuthority.withAuthority(SignInFactors.PASSWORD)
                    .issuedAt(Instant.now())
                    .build()));
    var signIn =
        new AbstractAuthenticationProcessingFilter(request -> true) {
          @Override
          public Authentication attemptAuthentication(
              HttpServletRequest request, HttpServletResponse response) {
            return password;
          }
        };
    signIn.setMfaEnabled(true);
    signIn.setSecurityContextRepository(new NullSecurityContextRepository());
    signIn.setAuthenticationSuccessHandler((request, response, authentication) -> {});
    signIn.doFilter(
        new MockHttpServletRequest("POST", "/login"),
        new MockHttpServletResponse(),
        new MockFilterChain());

    var merged = SecurityContextHolder.getContext().getAuthentication();
    assertTrue(SignInFactors.has(merged, SignInFactors.TOTP));
    assertTrue(SignInFactors.isRevoked(merged, new SessionState(1, Instant.now())));
  }

  private Authentication session(String... factors) {
    return UsernamePasswordAuthenticationToken.authenticated(
        this.userId.value().toString(),
        null,
        Arrays.stream(factors)
            .map(factor ->
                (GrantedAuthority)
                    FactorGrantedAuthority.withAuthority(factor).issuedAt(Instant.now()).build())
            .toList());
  }

  private void assertSigningIn(UserSignInMethods user, String... factors) throws Exception {
    GammaAuthentication authentication = filter(user, factors);
    assertInstanceOf(SigningInAuthentication.class, authentication);
    assertEquals(this.userId, ((SigningInAuthentication) authentication).userId());

    assertFalse(
        AccessGuard.isSignedIn().validate(AuthenticationExtractor.getAuthentication(), null));
    assertFalse(AccessGuard.isAdmin().validate(AuthenticationExtractor.getAuthentication(), null));
    assertTrue(
        AccessGuard.isAtSignInStep().validate(AuthenticationExtractor.getAuthentication(), null));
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
    assertEquals(this.userId, signedIn.userId());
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
    SecurityContextHolder.getContext().setAuthentication(session(factors));

    var filter = new UpdateUserPrincipalFilter(requirements(user));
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
        this.userId,
        admin,
        hasPassword,
        hasPasskey,
        hasTotp,
        true,
        false,
        new SessionState(0, null));
  }

  private static SignInAuthorizationManagers requirements(UserSignInMethods user) {
    return new SignInAuthorizationManagers(id -> Optional.of(user), null);
  }

  private <T> AuthorizationManager<T> granted() {
    return (authentication, object) -> new AuthorizationDecision(true);
  }

  private static SignInSetupAuthenticationToken setupToken() {
    return new SignInSetupAuthenticationToken(
        new SignInSetupAuthentication(
            UUID.randomUUID(), SignInSetupAuthentication.Reason.ADMIN_RECOVERY, Instant.now(), 0));
  }

  private static SignInAuthorizationManagers setupAllowed(boolean allowed) {
    return new SignInAuthorizationManagers(null, null) {
      @Override
      public boolean isSetupStillAllowed(SignInSetupAuthenticationToken setup) {
        return allowed;
      }
    };
  }
}
