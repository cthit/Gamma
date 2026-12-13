package it.chalmers.gamma.security.oauth2;

import it.chalmers.gamma.app.client.ClientGrantIssuing;
import it.chalmers.gamma.app.client.ClientGrantPolicy;
import it.chalmers.gamma.app.client.ClientGrantPolicy.Stage;
import it.chalmers.gamma.app.client.domain.ClientUid;
import it.chalmers.gamma.app.user.domain.UserId;
import it.chalmers.gamma.security.signin.SignInAuthorizationManagers;
import java.security.Principal;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.authorization.AuthorizationResult;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2ErrorCodes;
import org.springframework.security.oauth2.server.authorization.OAuth2Authorization;
import org.springframework.security.oauth2.server.authorization.OAuth2AuthorizationCode;
import org.springframework.security.oauth2.server.authorization.OAuth2AuthorizationService;
import org.springframework.security.oauth2.server.authorization.OAuth2TokenType;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Component
public class GammaAuthorizationService implements OAuth2AuthorizationService {

  private final GammaAuthorizationRepository authorizations;
  private final ClientGrantIssuing issuing;
  private final ClientGrantPolicy clients;
  private final SignInAuthorizationManagers signIn;

  public GammaAuthorizationService(
      GammaAuthorizationRepository authorizations,
      ClientGrantIssuing issuing,
      ClientGrantPolicy clients,
      SignInAuthorizationManagers signIn) {
    this.authorizations = authorizations;
    this.issuing = issuing;
    this.clients = clients;
    this.signIn = signIn;
  }

  @Override
  public void save(OAuth2Authorization authorization) {
    var grant = withoutCredentials(authorization);
    try {
      issuing.record(
          UserId.valueOf(authorization.getPrincipalName()),
          ClientUid.valueOf(authorization.getRegisteredClientId()),
          new ClientGrantIssuing.Grant() {
            @Override
            public boolean withdrawsAccess() {
              return GammaAuthorizationService.withdrawsAccess(grant);
            }

            @Override
            public boolean isSignedIn() {
              return isSignInValid(authorization);
            }

            @Override
            public boolean givesAccess() {
              return grant.getAccessToken() != null;
            }

            @Override
            public Stage stage() {
              return GammaAuthorizationService.stage(authorization);
            }

            @Override
            public void withdraw() {
              authorizations.invalidate(grant);
            }

            @Override
            public boolean store() {
              return authorizations.save(grant);
            }
          });
    } catch (ClientGrantIssuing.RefusedException refused) {
      throw invalidGrant();
    }
  }

  private static OAuth2Authorization withoutCredentials(OAuth2Authorization authorization) {
    Authentication principal = authorization.getAttribute(Principal.class.getName());
    if (principal == null) return authorization;
    var sanitized =
        UsernamePasswordAuthenticationToken.authenticated(
            new User(principal.getName(), "", principal.getAuthorities()),
            null,
            principal.getAuthorities());
    return OAuth2Authorization.from(authorization)
        .attribute(Principal.class.getName(), sanitized)
        .build();
  }

  private static boolean withdrawsAccess(OAuth2Authorization grant) {
    var newest =
        grant.getAccessToken() != null
            ? grant.getAccessToken()
            : grant.getToken(OAuth2AuthorizationCode.class);
    return newest != null && newest.isInvalidated();
  }

  private static Stage stage(OAuth2Authorization grant) {
    return grant.getAccessToken() != null || grant.getToken(OAuth2AuthorizationCode.class) != null
        ? Stage.AUTHORIZED
        : Stage.CONSENT_REQUEST;
  }

  private static OAuth2AuthenticationException invalidGrant() {
    return new OAuth2AuthenticationException(OAuth2ErrorCodes.INVALID_GRANT);
  }

  @Override
  public void remove(OAuth2Authorization authorization) {
    authorizations.remove(authorization);
  }

  @Override
  @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
  public OAuth2Authorization findById(String id) {
    return authorizations.findById(id).filter(this::isUsable).orElse(null);
  }

  @Override
  @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
  public OAuth2Authorization findByToken(String token, OAuth2TokenType tokenType) {
    return authorizations.findByToken(token, tokenType).filter(this::isUsable).orElse(null);
  }

  private boolean isSignInValid(OAuth2Authorization authorization) {
    Authentication authentication = authorization.getAttribute(Principal.class.getName());
    if (authentication == null
        || !authorization.getPrincipalName().equals(authentication.getName())) {
      return false;
    }
    AuthorizationResult result = this.signIn.signedInUser().authorize(() -> authentication, null);
    return result != null && result.isGranted();
  }

  private boolean isUsable(OAuth2Authorization grant) {
    return isSignInValid(grant)
        && clients.mayRead(
            UserId.valueOf(grant.getPrincipalName()),
            ClientUid.valueOf(grant.getRegisteredClientId()),
            stage(grant));
  }
}
