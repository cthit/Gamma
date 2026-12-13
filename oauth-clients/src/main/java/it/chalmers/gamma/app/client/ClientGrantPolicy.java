package it.chalmers.gamma.app.client;

import it.chalmers.gamma.app.client.domain.ClientRepository;
import it.chalmers.gamma.app.client.domain.ClientUid;
import it.chalmers.gamma.app.client.domain.approval.ClientGrants;
import it.chalmers.gamma.app.client.domain.restriction.ClientRestriction;
import it.chalmers.gamma.app.directory.MembershipQueries;
import it.chalmers.gamma.app.user.domain.UserId;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ClientGrantPolicy {
  public enum Stage {
    CONSENT_REQUEST,
    AUTHORIZED
  }

  private final ClientRepository clients;
  private final ClientGrants approvals;
  private final MembershipQueries memberships;

  public ClientGrantPolicy(
      ClientRepository clients, ClientGrants approvals, MembershipQueries memberships) {
    this.clients = clients;
    this.approvals = approvals;
    this.memberships = memberships;
  }

  @Transactional(propagation = Propagation.MANDATORY)
  public boolean mayIssue(UserId user, ClientUid id, Stage stage) {
    var client = clients.lockForAuthorization(id);
    if (client.isEmpty() || !mayRead(user, id, stage)) return false;
    var restriction = client.get().restrictions().filter(ClientRestriction::requiresMembership);
    if (restriction.isPresent() && !restriction.get().allows(memberships.superGroupsOf(user))) {
      throw new MembershipRequiredException();
    }
    return true;
  }

  public boolean mayRead(UserId user, ClientUid id, Stage stage) {
    return stage == Stage.CONSENT_REQUEST || approvals.isApprovedByUser(user, id);
  }

  public static final class MembershipRequiredException extends RuntimeException {}
}
