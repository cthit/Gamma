package it.chalmers.gamma.oauth;

import it.chalmers.gamma.access.ClientUid;
import it.chalmers.gamma.access.UserId;
import it.chalmers.gamma.clients.Approvals;
import it.chalmers.gamma.clients.Clients;
import it.chalmers.gamma.groups.MembershipQueries;
import java.util.Collections;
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

  private final Clients clients;
  private final Approvals approvals;
  private final MembershipQueries memberships;

  public ClientGrantPolicy(Clients clients, Approvals approvals, MembershipQueries memberships) {
    this.clients = clients;
    this.approvals = approvals;
    this.memberships = memberships;
  }

  @Transactional(propagation = Propagation.MANDATORY)
  public Issuance issuance(UserId user, ClientUid id, Stage stage) {
    var client = clients.lock(id);
    if (client.isEmpty() || !mayRead(user, id, stage)) return Issuance.REFUSED;
    var restrictedTo = client.get().restrictedTo();
    if (!restrictedTo.isEmpty()
        && Collections.disjoint(restrictedTo, memberships.superGroupsOf(user))) {
      return Issuance.MEMBERSHIP_REQUIRED;
    }
    return Issuance.GRANTED;
  }

  public boolean mayRead(UserId user, ClientUid id, Stage stage) {
    return stage == Stage.CONSENT_REQUEST || approvals.has(user, id);
  }
}
