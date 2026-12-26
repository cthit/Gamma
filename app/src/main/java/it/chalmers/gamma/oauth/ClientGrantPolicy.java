package it.chalmers.gamma.oauth;

import it.chalmers.gamma.access.ClientUid;
import it.chalmers.gamma.access.UserId;
import it.chalmers.gamma.clients.ClientApprovalsRepository;
import it.chalmers.gamma.clients.ClientRepository;
import it.chalmers.gamma.clients.ClientRestriction;
import it.chalmers.gamma.groups.MembershipQueries;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ClientGrantPolicy {
  public enum Stage {
    CONSENT_REQUEST,
    AUTHORIZED
  }

  public enum Issuance {
    GRANTED,
    REFUSED,
    MEMBERSHIP_REQUIRED
  }

  private final ClientRepository clients;
  private final ClientApprovalsRepository approvals;
  private final MembershipQueries memberships;

  public ClientGrantPolicy(
      ClientRepository clients,
      ClientApprovalsRepository approvals,
      MembershipQueries memberships) {
    this.clients = clients;
    this.approvals = approvals;
    this.memberships = memberships;
  }

  @Transactional(propagation = Propagation.MANDATORY)
  public Issuance issuance(UserId user, ClientUid id, Stage stage) {
    var client = clients.lockForAuthorization(id);
    if (client.isEmpty() || !mayRead(user, id, stage)) return Issuance.REFUSED;
    var restriction = client.get().restrictions().filter(ClientRestriction::requiresMembership);
    if (restriction.isPresent() && !restriction.get().allows(memberships.superGroupsOf(user))) {
      return Issuance.MEMBERSHIP_REQUIRED;
    }
    return Issuance.GRANTED;
  }

  public boolean mayRead(UserId user, ClientUid id, Stage stage) {
    return stage == Stage.CONSENT_REQUEST || approvals.isApprovedByUser(user, id);
  }
}
