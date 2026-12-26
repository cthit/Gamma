package it.chalmers.gamma.oauth;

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

/**
 * Handles the answer from the consent page with the help of Spring, but differs in two ways.
 *
 * <p>Approving stores the approval and the code in one transaction. Declining always ends in a no,
 * also when the person approved the client in another tab meanwhile, which Spring would take as a
 * yes.
 */
record ConsentAnswers(AuthenticationProvider spring, TransactionOperations transactions)
    implements AuthenticationProvider {

  /** Puts this in the place of Spring's provider. */
  static void install(
      List<AuthenticationProvider> providers,
      OAuth2AuthorizationService grants,
      TransactionOperations transactions) {
    var spring =
        providers.stream()
            .filter(OAuth2AuthorizationConsentAuthenticationProvider.class::isInstance)
            .map(OAuth2AuthorizationConsentAuthenticationProvider.class::cast)
            .findFirst()
            .orElseThrow(() -> new IllegalStateException("Missing OAuth consent provider"));
    // Spring calls this once it has checked that the question exists and is for this person.
    spring.setAuthorizationConsentCustomizer(question -> {
      if (!isDeclined(question.getAuthentication())) return;
      grants.remove(question.getAuthorization());
      throw declined(question);
    });
    providers.set(providers.indexOf(spring), new ConsentAnswers(spring, transactions));
  }

  /** Declining removes the question and then throws, so a transaction would bring it back. */
  @Override
  public @Nullable Authentication authenticate(Authentication answer) {
    if (isDeclined(answer)) return this.spring.authenticate(answer);
    return saveApprovalAndCodeTogether(answer);
  }

  private @Nullable Authentication saveApprovalAndCodeTogether(Authentication answer) {
    return this.transactions.execute(transaction -> this.spring.authenticate(answer));
  }

  @Override
  public boolean supports(Class<?> authentication) {
    return this.spring.supports(authentication);
  }

  private static boolean isDeclined(Authentication request) {
    return request instanceof OAuth2AuthorizationConsentAuthenticationToken answer
        && answer.getScopes().isEmpty();
  }

  /** Sends the person back to the client, which is told. */
  private static OAuth2AuthorizationCodeRequestAuthenticationException declined(
      OAuth2AuthorizationConsentAuthenticationContext question) {
    OAuth2AuthorizationConsentAuthenticationToken answer = question.getAuthentication();
    var request = question.getAuthorizationRequest();
    var redirect = request.getRedirectUri();
    if (redirect == null) {
      redirect = question.getRegisteredClient().getRedirectUris().iterator().next();
    }
    return new OAuth2AuthorizationCodeRequestAuthenticationException(
        new OAuth2Error(
            OAuth2ErrorCodes.ACCESS_DENIED,
            "OAuth 2.0 Parameter: client_id",
            "https://datatracker.ietf.org/doc/html/rfc6749#section-4.1.2.1"),
        new OAuth2AuthorizationCodeRequestAuthenticationToken(
            answer.getAuthorizationUri(),
            request.getClientId(),
            (Authentication) answer.getPrincipal(),
            redirect,
            request.getState(),
            request.getScopes(),
            null));
  }
}
