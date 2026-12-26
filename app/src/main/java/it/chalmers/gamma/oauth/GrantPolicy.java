package it.chalmers.gamma.oauth;

import it.chalmers.gamma.access.ClientUid;
import it.chalmers.gamma.access.UserId;
import it.chalmers.gamma.clients.Approvals;
import it.chalmers.gamma.clients.Client;
import it.chalmers.gamma.clients.Clients;
import it.chalmers.gamma.groups.Memberships;
import it.chalmers.gamma.signin.SignInAccess;
import java.util.Collections;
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

  private final SignInAccess signIn;
  private final Approvals approvals;
  private final Clients clients;
  private final Memberships memberships;

  GrantPolicy(SignInAccess signIn, Approvals approvals, Clients clients, Memberships memberships) {
    this.signIn = signIn;
    this.approvals = approvals;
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
    var client = this.clients.lockForSharedRead(client(grant)).orElseThrow(GrantPolicy::refused);
    if (!isApprovedIfNeeded(grant)) throw refused();
    if (isOpenTo(client, person(grant))) return;
    // With tokens it is the client that asks, from its own server, and not the person.
    boolean requestFromClient = grant.getAccessToken() != null;
    throw requestFromClient ? refused() : new MembershipRequired();
  }

  private boolean isOpenTo(Client client, UserId person) {
    return client.restrictedTo().isEmpty()
        || !Collections.disjoint(client.restrictedTo(), this.memberships.superGroupsOf(person));
  }

  /**
   * Whether a stored grant still counts. Leaving a group does not end what a client already has.
   */
  boolean isStillAuthorized(OAuth2Authorization grant) {
    return isSignedIn(grant) && isApprovedIfNeeded(grant);
  }

  /** Whether the sign-in that the grant came from would still be accepted. */
  private boolean isSignedIn(OAuth2Authorization grant) {
    var signIn = GrantFormat.signIn(grant);
    return signIn != null
        && grant.getPrincipalName().equals(signIn.getName())
        && this.signIn.isSignedInPerson(signIn);
  }

  private boolean isApprovedIfNeeded(OAuth2Authorization grant) {
    return isAwaitingConsent(grant) || this.approvals.has(person(grant), client(grant));
  }

  /** Whether the client has got nothing yet, because the person first has to approve it. */
  static boolean isAwaitingConsent(OAuth2Authorization grant) {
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
