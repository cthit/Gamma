package it.chalmers.gamma.adapter.primary.rpc.me;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import it.chalmers.gamma.adapter.primary.rpc.RpcCode;
import it.chalmers.gamma.adapter.primary.rpc.RpcException;
import it.chalmers.gamma.app.common.Email;
import it.chalmers.gamma.app.user.domain.AcceptanceYear;
import it.chalmers.gamma.app.user.domain.Cid;
import it.chalmers.gamma.app.user.domain.FirstName;
import it.chalmers.gamma.app.user.domain.GammaUser;
import it.chalmers.gamma.app.user.domain.Language;
import it.chalmers.gamma.app.user.domain.LastName;
import it.chalmers.gamma.app.user.domain.Nick;
import it.chalmers.gamma.app.user.domain.UserExtended;
import it.chalmers.gamma.app.user.domain.UserId;
import it.chalmers.gamma.rpc.v1.FieldViolation;
import it.chalmers.gamma.rpc.v1.FieldViolations;
import it.chalmers.gamma.rpc.v1.Redirect;
import it.chalmers.gamma.security.authentication.UserAuthentication;
import it.chalmers.gamma.security.signin.CurrentSignIn;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.function.Executable;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.FactorGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/** A signed in user and the call being served, for testing the services of the home pages. */
final class MeRpcTestSupport {

  private MeRpcTestSupport() {}

  static GammaUser user() {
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

  /** Signs in the user and starts a call, as the web security filter chain would. */
  static void signInAndCall(GammaUser user) {
    var token =
        UsernamePasswordAuthenticationToken.authenticated(
            user.id().value().toString(),
            null,
            List.of(
                FactorGrantedAuthority.withAuthority(FactorGrantedAuthority.WEBAUTHN_AUTHORITY)
                    .issuedAt(Instant.now().minusSeconds(900))
                    .build()));
    token.setDetails(new UserAuthentication(user, false));
    SecurityContextHolder.getContext().setAuthentication(token);

    var request = new MockHttpServletRequest("POST", "/rpc/gamma.web.v1.MeService/Method");
    request.setServletPath("/rpc/gamma.web.v1.MeService/Method");
    request.addHeader("X-Gamma-Page", "/");
    RequestContextHolder.setRequestAttributes(
        new ServletRequestAttributes(request, new MockHttpServletResponse()));
  }

  static void clear() {
    SecurityContextHolder.clearContext();
    RequestContextHolder.resetRequestAttributes();
  }

  static RpcException fails(RpcCode code, Executable call) {
    RpcException error = assertThrows(RpcException.class, call);
    assertEquals(code, error.code(), error.getMessage());
    return error;
  }

  /** The invalid fields of an {@code invalid_argument} error, by name. */
  static List<String> invalidFields(Executable call) {
    RpcException error = fails(RpcCode.INVALID_ARGUMENT, call);
    return ((FieldViolations) error.details().getFirst())
        .getViolationsList().stream().map(FieldViolation::getField).toList();
  }

  static String fieldMessage(Executable call) {
    RpcException error = fails(RpcCode.INVALID_ARGUMENT, call);
    return ((FieldViolations) error.details().getFirst()).getViolations(0).getMessage();
  }

  static String redirectOf(Executable call) {
    RpcException error = fails(RpcCode.UNAUTHENTICATED, call);
    return ((Redirect) error.details().getFirst()).getLocation();
  }

  /** Counts how often the current sign-in was ended. */
  static final class RecordingSignIn extends CurrentSignIn {
    int ended;

    @Override
    public void end(HttpServletRequest request, HttpServletResponse response) {
      this.ended++;
    }
  }
}
