package it.chalmers.gamma.security.signin;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import it.chalmers.gamma.app.user.domain.AcceptanceYear;
import it.chalmers.gamma.app.user.domain.Cid;
import it.chalmers.gamma.app.user.domain.FirstName;
import it.chalmers.gamma.app.user.domain.GammaUser;
import it.chalmers.gamma.app.user.domain.LastName;
import it.chalmers.gamma.app.user.domain.Nick;
import it.chalmers.gamma.app.user.domain.UserId;
import it.chalmers.gamma.security.authentication.UserAuthentication;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.authorization.AuthorizationDeniedException;
import org.springframework.security.authorization.AuthorizationManager;
import org.springframework.security.authorization.AuthorizationResult;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;

class AdminOnlyTest {

  private static final AuthorizationManager<Object> SIGNED_IN =
      (authentication, object) -> new AuthorizationDecision(true);

  @AfterEach
  void clearAuthentication() {
    SecurityContextHolder.clearContext();
  }

  @Test
  void letsAnAdminIn() {
    assertTrue(authorize(SIGNED_IN, signedIn(true)).isGranted());
  }

  @Test
  void deniesASignedInUserWhoIsNotAnAdmin() {
    assertInstanceOf(AdminOnly.NotAdmin.class, authorize(SIGNED_IN, signedIn(false)));
  }

  @Test
  void sendsAUserWhoIsNotSignedInYetToTheSignInFirst() {
    AuthorizationDecision missingStep = new AuthorizationDecision(false);
    AuthorizationManager<Object> notYet = (authentication, object) -> missingStep;

    assertSame(missingStep, authorize(notYet, signedIn(true)));
    assertSame(missingStep, authorize(notYet, signedIn(false)));
  }

  @Test
  void anAbstainingSignInRuleDoesNotLetAnyoneIn() {
    AuthorizationManager<Object> abstains = (authentication, object) -> null;

    assertInstanceOf(AdminOnly.NotAdmin.class, authorize(abstains, signedIn(false)));
    assertInstanceOf(AdminOnly.NotAdmin.class, authorize(abstains, null));
  }

  @Test
  void deniesSessionsThatAreNotAUsersOwn() {
    Authentication other =
        UsernamePasswordAuthenticationToken.authenticated("client", null, List.of());
    assertInstanceOf(AdminOnly.NotAdmin.class, authorize(SIGNED_IN, other));
  }

  @Test
  void callsOfANonAdminAreAnsweredWithPermissionDenied() throws Exception {
    MockHttpServletRequest request = new MockHttpServletRequest("POST", "/rpc/x/y");
    request.setServletPath("/rpc/gamma.web.v1.AdminService/ListAdmins");
    MockHttpServletResponse response = new MockHttpServletResponse();

    new SignInAccessDeniedHandler(null).handle(request, response, denied(signedIn(false)));

    assertEquals(403, response.getStatus());
    assertTrue(response.getContentAsString().contains("\"code\":\"permission_denied\""));
    assertTrue(response.getContentAsString().contains("You are not authorized to view this page."));
  }

  @Test
  void onlyTheAdminDenialIsAnsweredWithPermissionDenied() throws Exception {
    MockHttpServletRequest request = new MockHttpServletRequest("POST", "/rpc/x/y");
    request.setServletPath("/rpc/gamma.web.v1.AdminService/ListAdmins");
    MockHttpServletResponse response = new MockHttpServletResponse();

    new SignInAccessDeniedHandler(null)
        .handle(request, response, new AccessDeniedException("Denied"));

    assertFalse(response.getContentAsString().contains("permission_denied"));
  }

  private static AuthorizationDeniedException denied(Authentication authentication) {
    return new AuthorizationDeniedException("Denied", authorize(SIGNED_IN, authentication));
  }

  private static AuthorizationResult authorize(
      AuthorizationManager<Object> signIn, Authentication authentication) {
    return AdminOnly.of(signIn).authorize(() -> authentication, new Object());
  }

  /** A session as UpdateUserPrincipalFilter leaves it, with the user in the details. */
  private static Authentication signedIn(boolean admin) {
    UsernamePasswordAuthenticationToken token =
        UsernamePasswordAuthenticationToken.authenticated(
            UUID.randomUUID().toString(), null, List.of());
    token.setDetails(
        new UserAuthentication(
            new GammaUser(
                new UserId(UUID.randomUUID()),
                new Cid("tester"),
                new Nick("Tester"),
                new FirstName("Test"),
                new LastName("User"),
                new AcceptanceYear(2026),
                null,
                null),
            admin));
    return token;
  }
}
