package it.chalmers.gamma.security.oauth2;

import java.util.List;
import org.jspecify.annotations.Nullable;
import org.springframework.security.authentication.AuthenticationProvider;
import org.springframework.security.core.Authentication;
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2ErrorCodes;
import org.springframework.security.oauth2.server.authorization.OAuth2AuthorizationService;
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2AuthorizationCodeRequestAuthenticationException;
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2AuthorizationCodeRequestAuthenticationToken;
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2AuthorizationConsentAuthenticationContext;
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2AuthorizationConsentAuthenticationProvider;
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2AuthorizationConsentAuthenticationToken;
import org.springframework.transaction.support.TransactionOperations;

public record TransactionalConsentProvider(
    OAuth2AuthorizationConsentAuthenticationProvider delegate, TransactionOperations transactions)
    implements AuthenticationProvider {

  public static void install(
      List<AuthenticationProvider> providers,
      TransactionOperations transactions,
      OAuth2AuthorizationService grants) {
    var consent =
        providers.stream()
            .filter(OAuth2AuthorizationConsentAuthenticationProvider.class::isInstance)
            .map(OAuth2AuthorizationConsentAuthenticationProvider.class::cast)
            .findFirst()
            .orElseThrow(() -> new IllegalStateException("Missing OAuth consent provider"));
    consent.setAuthorizationConsentCustomizer(context -> {
      if (declined(context.getAuthentication())) decline(context, grants);
    });
    providers.set(
        providers.indexOf(consent), new TransactionalConsentProvider(consent, transactions));
  }

  @Override
  public @Nullable Authentication authenticate(Authentication request) {
    if (declined(request)) return delegate.authenticate(request);
    return transactions.execute(status -> delegate.authenticate(request));
  }

  private static boolean declined(Authentication request) {
    return request instanceof OAuth2AuthorizationConsentAuthenticationToken answer
        && answer.getScopes().isEmpty();
  }

  private static void decline(
      OAuth2AuthorizationConsentAuthenticationContext context, OAuth2AuthorizationService grants) {
    OAuth2AuthorizationConsentAuthenticationToken answer = context.getAuthentication();
    var original = context.getAuthorizationRequest();
    var redirect = original.getRedirectUri();
    if (redirect == null)
      redirect = context.getRegisteredClient().getRedirectUris().iterator().next();
    var callback =
        new OAuth2AuthorizationCodeRequestAuthenticationToken(
            answer.getAuthorizationUri(),
            original.getClientId(),
            (Authentication) answer.getPrincipal(),
            redirect,
            original.getState(),
            original.getScopes(),
            null);
    grants.remove(context.getAuthorization());
    throw new OAuth2AuthorizationCodeRequestAuthenticationException(
        new OAuth2Error(
            OAuth2ErrorCodes.ACCESS_DENIED,
            "OAuth 2.0 Parameter: client_id",
            "https://datatracker.ietf.org/doc/html/rfc6749#section-4.1.2.1"),
        callback);
  }

  @Override
  public boolean supports(Class<?> authentication) {
    return delegate.supports(authentication);
  }
}
