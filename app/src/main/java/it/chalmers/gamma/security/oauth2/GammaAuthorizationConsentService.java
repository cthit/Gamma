package it.chalmers.gamma.security.oauth2;

import it.chalmers.gamma.app.client.domain.ClientUid;
import it.chalmers.gamma.app.consent.ClientApprovals;
import it.chalmers.gamma.app.user.domain.UserId;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2ErrorCodes;
import org.springframework.security.oauth2.server.authorization.OAuth2AuthorizationConsent;
import org.springframework.security.oauth2.server.authorization.OAuth2AuthorizationConsentService;
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2AuthorizationCodeRequestAuthenticationException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Component
public class GammaAuthorizationConsentService implements OAuth2AuthorizationConsentService {

  private final ClientApprovals consent;

  public GammaAuthorizationConsentService(ClientApprovals consent) {
    this.consent = consent;
  }

  @Override
  @Transactional(propagation = Propagation.MANDATORY)
  public void save(OAuth2AuthorizationConsent request) {
    try {
      consent.grant(
          UserId.valueOf(request.getPrincipalName()),
          ClientUid.valueOf(request.getRegisteredClientId()),
          request.getScopes());
    } catch (ClientApprovals.ConsentDeniedException denied) {
      throw new OAuth2AuthorizationCodeRequestAuthenticationException(
          new OAuth2Error(
              OAuth2ErrorCodes.ACCESS_DENIED,
              "Consent is not available for this client and scope",
              null),
          null);
    }
  }

  @Override
  public void remove(OAuth2AuthorizationConsent authorizationConsent) {
    throw new UnsupportedOperationException();
  }

  @Override
  public OAuth2AuthorizationConsent findById(String registeredClientId, String principalName) {
    return consent
        .approvedScopes(UserId.valueOf(principalName), ClientUid.valueOf(registeredClientId))
        .map(scopes -> {
          var builder = OAuth2AuthorizationConsent.withId(registeredClientId, principalName);
          scopes.forEach(builder::scope);
          return builder.build();
        })
        .orElse(null);
  }
}
