package it.chalmers.gamma.oauth;

import it.chalmers.gamma.access.ClientUid;
import it.chalmers.gamma.access.UserId;
import it.chalmers.gamma.clients.ClientRepository;
import it.chalmers.gamma.clients.ClientRestriction;
import it.chalmers.gamma.groups.MembershipQueries;
import it.chalmers.gamma.signin.SignInAuthorizationManagers;
import org.springframework.security.oauth2.core.OAuth2AuthenticationException;
import org.springframework.security.oauth2.core.OAuth2ErrorCodes;
import org.springframework.security.oauth2.server.authorization.OAuth2Authorization;
import org.springframework.security.oauth2.server.authorization.OAuth2AuthorizationCode;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Decides whether a client may have a grant for a person now.
 *
 * <p>It is asked again at every step, because the person can sign out everywhere, retract their
 * approval or leave the group between two of them.
 */
@Service
public class GrantPolicy {

  /** Only members of certain groups may use the client. The person is told so on a page. */
  public static final class MembershipRequired extends RuntimeException {}

  private final SignInAuthorizationManagers signIn;
  private final Consents consents;
  private final ClientRepository clients;
  private final MembershipQueries memberships;

  GrantPolicy(
      SignInAuthorizationManagers signIn,
      Consents consents,
      ClientRepository clients,
      MembershipQueries memberships) {
    this.signIn = signIn;
    this.consents = consents;
    this.clients = clients;
    this.memberships = memberships;
  }

  /**
   * Throws unless the grant may be stored. The client is locked, so that it is still there when the
   * transaction ends.
   */
  @Transactional(propagation = Propagation.MANDATORY)
  public void requireMayStore(OAuth2Authorization grant) {
    if (!isSignedIn(grant)) throw refused();
    var client = this.clients.lockForAuthorization(client(grant)).orElseThrow(GrantPolicy::refused);
    if (!isApprovedIfNeeded(grant)) throw refused();
    boolean mayUseClient =
        client
            .restrictions()
            .filter(ClientRestriction::requiresMembership)
            .map(groups -> groups.allows(this.memberships.superGroupsOf(person(grant))))
            .orElse(true);
    if (mayUseClient) return;
    // With tokens it is the client that asks, from its own server, and not the person.
    throw grant.getAccessToken() == null ? new MembershipRequired() : refused();
  }

  /**
   * Whether a stored grant still counts. Leaving a group does not end what a client already has.
   */
  boolean stillCounts(OAuth2Authorization grant) {
    return isSignedIn(grant) && isApprovedIfNeeded(grant);
  }

  /** Whether the sign-in that the grant came from would still be accepted. */
  private boolean isSignedIn(OAuth2Authorization grant) {
    var signIn = GrantFormat.signIn(grant);
    if (signIn == null || !grant.getPrincipalName().equals(signIn.getName())) return false;
    var result = this.signIn.signedInUser().authorize(() -> signIn, null);
    return result != null && result.isGranted();
  }

  private boolean isApprovedIfNeeded(OAuth2Authorization grant) {
    return isBeingAsked(grant) || this.consents.isApproved(person(grant), client(grant));
  }

  /** Whether the client has got nothing yet, because the person first has to approve it. */
  static boolean isBeingAsked(OAuth2Authorization grant) {
    return grant.getToken(OAuth2AuthorizationCode.class) == null && grant.getAccessToken() == null;
  }

  static UserId person(OAuth2Authorization grant) {
    return UserId.valueOf(grant.getPrincipalName());
  }

  static ClientUid client(OAuth2Authorization grant) {
    return ClientUid.valueOf(grant.getRegisteredClientId());
  }

  static OAuth2AuthenticationException refused() {
    return new OAuth2AuthenticationException(OAuth2ErrorCodes.INVALID_GRANT);
  }
}
