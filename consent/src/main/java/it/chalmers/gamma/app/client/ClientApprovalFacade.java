package it.chalmers.gamma.app.client;

import static it.chalmers.gamma.app.authentication.AccessGuard.isAdmin;
import static it.chalmers.gamma.app.authentication.AccessGuard.ownerOfClient;

import it.chalmers.gamma.app.authentication.AccessGuard;
import it.chalmers.gamma.app.client.domain.ClientUid;
import it.chalmers.gamma.app.consent.ApprovedPeople;
import it.chalmers.gamma.app.user.DirectoryVisibility;
import it.chalmers.gamma.app.user.PublicProfile;
import it.chalmers.gamma.app.user.domain.UserId;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Component;

@Component
public class ClientApprovalFacade {

  private final AccessGuard accessGuard;
  private final ApprovedPeople people;

  public ClientApprovalFacade(AccessGuard accessGuard, ApprovedPeople people) {
    this.accessGuard = accessGuard;
    this.people = people;
  }

  public List<PublicProfile> getApprovalsForClient(UUID clientUid) {
    ClientUid uid = new ClientUid(clientUid);

    accessGuard.requireEither(isAdmin(), ownerOfClient(uid));

    return people.forClient(uid, DirectoryVisibility.forUser(accessGuard.requireUser()));
  }

  public List<PublicProfile> getAllByClientAccepting() {
    return people.forClient(accessGuard.requireClient(), DirectoryVisibility.PUBLIC);
  }

  public Optional<PublicProfile> getApprovedUser(UUID userId) {
    return people.forClientUser(
        accessGuard.requireClient(), new UserId(userId), DirectoryVisibility.PUBLIC);
  }
}
