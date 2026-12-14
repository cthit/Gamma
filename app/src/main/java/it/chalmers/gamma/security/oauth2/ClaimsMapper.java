package it.chalmers.gamma.security.oauth2;

import it.chalmers.gamma.app.client.domain.ClientUid;
import it.chalmers.gamma.app.user.GrantedProfiles;
import it.chalmers.gamma.app.user.ProfilePolicy.OAuthGrant;
import it.chalmers.gamma.app.user.domain.UserId;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.oidc.StandardClaimNames;
import org.springframework.security.oauth2.server.authorization.OAuth2Authorization;
import org.springframework.stereotype.Component;

@Component
public class ClaimsMapper {

  public static final String CID = "cid";

  public static final List<String> USER_CLAIMS =
      List.of(
          StandardClaimNames.NAME,
          StandardClaimNames.GIVEN_NAME,
          StandardClaimNames.FAMILY_NAME,
          StandardClaimNames.NICKNAME,
          StandardClaimNames.LOCALE,
          StandardClaimNames.PICTURE,
          CID,
          StandardClaimNames.EMAIL);

  private final GrantedProfiles profiles;
  private final String baseUrl;

  public ClaimsMapper(GrantedProfiles profiles, @Value("${application.base-url}") String baseUrl) {
    this.profiles = profiles;
    this.baseUrl = baseUrl;
  }

  public Map<String, Object> generateClaims(OAuth2Authorization authorization, Set<String> scopes) {
    if (!authorization.getAuthorizedScopes().containsAll(scopes))
      throw new OAuth2AuthenticationException("invalid_token");
    if (!scopes.contains("profile") && !scopes.contains("email")) return Map.of();
    var grant =
        new OAuthGrant(
            UserId.valueOf(authorization.getPrincipalName()),
            ClientUid.valueOf(authorization.getRegisteredClientId()),
            scopes);
    var me =
        profiles
            .forGrant(grant)
            .orElseThrow(() -> new OAuth2AuthenticationException("invalid_token"));
    Map<String, Object> claims = new HashMap<>();
    if (scopes.contains("profile")) {
      claims.put(
          StandardClaimNames.NAME,
          me.firstName().value() + " '" + me.nick().value() + "' " + me.lastName().value());
      claims.put(StandardClaimNames.GIVEN_NAME, me.firstName().value());
      claims.put(StandardClaimNames.FAMILY_NAME, me.lastName().value());
      claims.put(StandardClaimNames.NICKNAME, me.nick().value());
      if (me.language() != null)
        claims.put(StandardClaimNames.LOCALE, me.language().toString().toLowerCase(Locale.ROOT));
      claims.put(
          StandardClaimNames.PICTURE,
          baseUrl + "/images/user/avatar/" + me.id().value() + "?v=" + me.avatarVersion());
      claims.put(CID, me.cid().value());
    }
    if (scopes.contains("email"))
      claims.put(StandardClaimNames.EMAIL, me.extended().email().value());
    return claims;
  }
}
