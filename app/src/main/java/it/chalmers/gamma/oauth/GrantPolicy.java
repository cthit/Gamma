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
import org.springframework.security.oauth2.core.OAuth2Error;
import org.springframework.security.oauth2.core.OAuth2ErrorCodes;
import org.springframework.security.oauth2.server.authorization.OAuth2Authorization;
import org.springframework.security.oauth2.server.authorization.OAuth2AuthorizationCode;
import org.springframework.security.oauth2.server.authorization.authentication.OAuth2AuthorizationCodeRequestAuthenticationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class GrantPolicy {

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

  @Transactional(propagation = Propagation.MANDATORY)
  void requireMayStore(OAuth2Authorization grant) {
    if (!isSignedIn(grant)) throw refused(grant);
    var client = this.clients.lockForSharedRead(client(grant)).orElseThrow(() -> refused(grant));
    if (!isApprovedIfNeeded(grant)) throw refused(grant);
    if (isOpenTo(client, person(grant))) return;
    boolean requestFromClient = grant.getAccessToken() != null;
    throw requestFromClient ? refused(grant) : new MembershipRequired();
  }

  private boolean isOpenTo(Client client, UserId person) {
    return client.restrictedTo().isEmpty()
        || !Collections.disjoint(client.restrictedTo(), this.memberships.superGroupsOf(person));
  }

  boolean isStillAuthorized(OAuth2Authorization grant) {
    return isSignedIn(grant) && isApprovedIfNeeded(grant);
  }

  private boolean isSignedIn(OAuth2Authorization grant) {
    var signIn = GrantFormat.signIn(grant);
    return signIn != null
        && grant.getPrincipalName().equals(signIn.getName())
        && this.signIn.isSignedInPerson(signIn);
  }

  private boolean isApprovedIfNeeded(OAuth2Authorization grant) {
    return isAwaitingConsent(grant) || this.approvals.has(person(grant), client(grant));
  }

  static boolean isAwaitingConsent(OAuth2Authorization grant) {
    return grant.getToken(OAuth2AuthorizationCode.class) == null && grant.getAccessToken() == null;
  }

  static UserId person(OAuth2Authorization grant) {
    return UserId.valueOf(grant.getPrincipalName());
  }

  static ClientUid client(OAuth2Authorization grant) {
    return ClientUid.valueOf(grant.getRegisteredClientId());
  }

  static OAuth2AuthenticationException refused(OAuth2Authorization grant) {
    if (grant.getAccessToken() != null) {
      return new OAuth2AuthenticationException(OAuth2ErrorCodes.INVALID_GRANT);
    }
    return new OAuth2AuthorizationCodeRequestAuthenticationException(
        new OAuth2Error(OAuth2ErrorCodes.ACCESS_DENIED), null);
  }
}
