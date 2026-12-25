package it.chalmers.gamma.clients;


import static it.chalmers.gamma.access.AccessGuard.isAdmin;
import static it.chalmers.gamma.access.AccessGuard.ownerOfClient;

import it.chalmers.gamma.access.AccessGuard;
import it.chalmers.gamma.access.ClientUid;
import it.chalmers.gamma.people.DirectoryVisibility;
import it.chalmers.gamma.people.PublicProfile;
import java.util.List;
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
}
