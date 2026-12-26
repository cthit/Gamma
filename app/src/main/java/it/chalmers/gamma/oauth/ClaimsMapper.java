package it.chalmers.gamma.oauth;

import it.chalmers.gamma.access.ClientUid;
import it.chalmers.gamma.access.UserId;
import it.chalmers.gamma.clients.ClientApprovalsRepository;
import it.chalmers.gamma.people.People;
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

  private final People people;
  private final ClientApprovalsRepository approvals;
  private final String baseUrl;

  ClaimsMapper(
      People people,
      ClientApprovalsRepository approvals,
      @Value("${application.base-url}") String baseUrl) {
    this.people = people;
    this.approvals = approvals;
    this.baseUrl = baseUrl;
  }

  /** What a client is told about the person who signed in to it, and still approves of it. */
  public Map<String, Object> generateClaims(OAuth2Authorization authorization, Set<String> scopes) {
    if (!authorization.getAuthorizedScopes().containsAll(scopes)) throw invalidToken();
    if (!scopes.contains("profile") && !scopes.contains("email")) return Map.of();
    var client = ClientUid.valueOf(authorization.getRegisteredClientId());
    var person =
        this.people
            .find(UserId.valueOf(authorization.getPrincipalName()))
            .filter(user -> !user.locked() && this.approvals.isApprovedByUser(user.id(), client))
            .orElseThrow(ClaimsMapper::invalidToken);

    var claims = new HashMap<String, Object>();
    if (scopes.contains("profile")) {
      var profile = person.profile();
      claims.put(StandardClaimNames.NAME, profile.fullName());
      claims.put(StandardClaimNames.GIVEN_NAME, profile.firstName());
      claims.put(StandardClaimNames.FAMILY_NAME, profile.lastName());
      claims.put(StandardClaimNames.NICKNAME, profile.nick());
      if (profile.language() != null) {
        claims.put(StandardClaimNames.LOCALE, profile.language().name().toLowerCase(Locale.ROOT));
      }
      claims.put(
          StandardClaimNames.PICTURE,
          this.baseUrl
              + "/images/user/avatar/"
              + person.id().value()
              + "?v="
              + person.avatarVersion());
      claims.put(CID, person.cid().value());
    }
    if (scopes.contains("email")) claims.put(StandardClaimNames.EMAIL, person.email().value());
    return claims;
  }

  private static OAuth2AuthenticationException invalidToken() {
    return new OAuth2AuthenticationException("invalid_token");
  }
}
