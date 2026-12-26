package it.chalmers.gamma.oauth;

import it.chalmers.gamma.clients.Approvals;
import it.chalmers.gamma.people.People;
import it.chalmers.gamma.people.Person;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.oidc.OidcScopes;
import org.springframework.security.oauth2.core.oidc.OidcUserInfo;
import org.springframework.security.oauth2.core.oidc.StandardClaimNames;
import org.springframework.security.oauth2.server.authorization.OAuth2Authorization;
import org.springframework.security.oauth2.server.authorization.oidc.authentication.OidcUserInfoAuthenticationContext;
import org.springframework.security.oauth2.server.authorization.token.JwtEncodingContext;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;

/**
 * What a client is told about the person who signed in to it: in the id token, and whenever it asks
 * with its access token. The names of the claims are a contract with the clients.
 */
@Component
class Claims {

  private static final String CID = "cid";

  static final List<String> ABOUT_THE_PERSON =
      List.of(
          StandardClaimNames.NAME,
          StandardClaimNames.GIVEN_NAME,
          StandardClaimNames.FAMILY_NAME,
          StandardClaimNames.NICKNAME,
          StandardClaimNames.LOCALE,
          StandardClaimNames.PICTURE,
          CID,
          StandardClaimNames.EMAIL);

  private final People people;
  private final Approvals approvals;
  private final String baseUrl;

  Claims(People people, Approvals approvals, @Value("${application.base-url}") String baseUrl) {
    this.people = people;
    this.approvals = approvals;
    this.baseUrl = baseUrl;
  }

  Map<String, Object> forIdToken(JwtEncodingContext token) {
    return claims(token.getAuthorization(), token.getAuthorizedScopes());
  }

  OidcUserInfo forUserInfo(OidcUserInfoAuthenticationContext request) {
    var grant = request.getAuthorization();
    var access = request.getAccessToken();
    var shown = ((JwtAuthenticationToken) request.getAuthentication().getPrincipal()).getToken();
    if (!grant.getPrincipalName().equals(shown.getSubject())
        || !access.getTokenValue().equals(shown.getTokenValue())) {
      throw invalidToken();
    }
    var claims = new HashMap<>(claims(grant, access.getScopes()));
    claims.put(StandardClaimNames.SUB, grant.getPrincipalName());
    return new OidcUserInfo(claims);
  }

  private Map<String, Object> claims(OAuth2Authorization grant, Set<String> scopes) {
    if (!grant.getAuthorizedScopes().containsAll(scopes)) throw invalidToken();
    boolean profile = scopes.contains(OidcScopes.PROFILE);
    boolean email = scopes.contains(OidcScopes.EMAIL);
    if (!profile && !email) return Map.of();
    var person =
        this.people
            .find(GrantPolicy.person(grant))
            .filter(
                user -> !user.locked() && this.approvals.has(user.id(), GrantPolicy.client(grant)))
            .orElseThrow(Claims::invalidToken);
    var claims = new HashMap<String, Object>();
    if (profile) claims.putAll(profile(person));
    if (email) claims.put(StandardClaimNames.EMAIL, person.email().value());
    return claims;
  }

  private Map<String, Object> profile(Person person) {
    var profile = person.profile();
    var claims = new HashMap<String, Object>();
    claims.put(StandardClaimNames.NAME, profile.fullName());
    claims.put(StandardClaimNames.GIVEN_NAME, profile.firstName());
    claims.put(StandardClaimNames.FAMILY_NAME, profile.lastName());
    claims.put(StandardClaimNames.NICKNAME, profile.nick());
    if ("SV".equalsIgnoreCase(profile.language()) || "EN".equalsIgnoreCase(profile.language())) {
      claims.put(StandardClaimNames.LOCALE, profile.language().toLowerCase(Locale.ROOT));
    }
    claims.put(
        StandardClaimNames.PICTURE,
        "%s/images/user/avatar/%s?v=%s"
            .formatted(this.baseUrl, person.id().value(), person.avatarVersion()));
    claims.put(CID, person.cid().value());
    return claims;
  }

  private static OAuth2AuthenticationException invalidToken() {
    return new OAuth2AuthenticationException("invalid_token");
  }
}
