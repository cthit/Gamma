package it.chalmers.gamma.adapter.primary.rpc.session;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import it.chalmers.gamma.app.image.domain.ImageUri;
import it.chalmers.gamma.app.user.domain.UserId;
import it.chalmers.gamma.rpc.v1.GetSessionRequest;
import it.chalmers.gamma.rpc.v1.GetSessionResponse;
import it.chalmers.gamma.security.authentication.SigningInAuthentication;
import it.chalmers.gamma.security.signin.SignInFactors;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.FactorGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.util.unit.DataSize;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

class SessionRpcTest {

  @AfterEach
  void clear() {
    SecurityContextHolder.clearContext();
    RequestContextHolder.resetRequestAttributes();
  }

  @Test
  void aSessionThatIsStillSigningInGetsNoUserNorAdminData() {
    UserId user = new UserId(UUID.randomUUID());
    var token =
        UsernamePasswordAuthenticationToken.authenticated(
            user.value().toString(),
            null,
            List.of(
                FactorGrantedAuthority.withAuthority(SignInFactors.PASSWORD)
                    .issuedAt(Instant.now())
                    .build()));
    token.setDetails(new SigningInAuthentication(user));
    SecurityContextHolder.getContext().setAuthentication(token);
    var request = new MockHttpServletRequest("POST", "/rpc/gamma.web.v1.SessionService/GetSession");
    RequestContextHolder.setRequestAttributes(
        new ServletRequestAttributes(request, new MockHttpServletResponse()));

    GetSessionResponse session =
        new SessionRpc(null, null, null, DataSize.ofMegabytes(2))
            .getSession(GetSessionRequest.getDefaultInstance());

    assertEquals(ImageUri.defaultUserAvatar().version(), session.getDefaultUserAvatarVersion());
    assertEquals(ImageUri.defaultGroupBanner().version(), session.getDefaultGroupBannerVersion());
    assertFalse(session.hasUser());
    assertFalse(session.hasDataDeletionActionRequired());
  }
}
