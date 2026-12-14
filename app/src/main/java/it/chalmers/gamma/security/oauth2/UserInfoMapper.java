package it.chalmers.gamma.security.oauth2;

import java.util.HashMap;
import java.util.Map;
import java.util.function.Function;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.oidc.OidcUserInfo;
import org.springframework.security.oauth2.server.authorization.oidc.authentication.OidcUserInfoAuthenticationContext;
import org.springframework.security.oauth2.server.authorization.oidc.authentication.OidcUserInfoAuthenticationToken;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.stereotype.Component;

@Component
public class UserInfoMapper implements Function<OidcUserInfoAuthenticationContext, OidcUserInfo> {

  private final ClaimsMapper claimsMapper;

  public UserInfoMapper(ClaimsMapper claimsMapper) {
    this.claimsMapper = claimsMapper;
  }

  public OidcUserInfo apply(OidcUserInfoAuthenticationContext context) {
    OidcUserInfoAuthenticationToken authentication = context.getAuthentication();
    JwtAuthenticationToken principal = (JwtAuthenticationToken) authentication.getPrincipal();

    var grant = context.getAuthorization();
    var access = context.getAccessToken();
    if (!grant.getPrincipalName().equals(principal.getToken().getSubject())
        || !access.getTokenValue().equals(principal.getToken().getTokenValue()))
      throw new OAuth2AuthenticationException("invalid_token");
    Map<String, Object> claims = new HashMap<>();
    claims.put("sub", grant.getPrincipalName());
    claims.putAll(claimsMapper.generateClaims(grant, access.getScopes()));
    return new OidcUserInfo(claims);
  }
}
