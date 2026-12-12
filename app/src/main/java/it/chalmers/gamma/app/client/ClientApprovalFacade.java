package it.chalmers.gamma.app.client;

import static it.chalmers.gamma.app.authentication.AccessGuard.isAdmin;
import static it.chalmers.gamma.app.authentication.AccessGuard.ownerOfClient;

import it.chalmers.gamma.app.authentication.AccessGuard;
import it.chalmers.gamma.app.client.domain.ClientUid;
import it.chalmers.gamma.app.client.domain.approval.ClientApprovalsRepository;
import it.chalmers.gamma.app.user.UserFacade;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Component;

@Component
public class ClientApprovalFacade {

  private final AccessGuard accessGuard;
  private final ClientApprovalsRepository clientApprovalsRepository;

  public ClientApprovalFacade(
      AccessGuard accessGuard, ClientApprovalsRepository clientApprovalsRepository) {
    this.accessGuard = accessGuard;
    this.clientApprovalsRepository = clientApprovalsRepository;
  }

  public List<UserFacade.UserDTO> getApprovalsForClient(UUID clientUid) {
    ClientUid uid = new ClientUid(clientUid);

    accessGuard.requireEither(isAdmin(), ownerOfClient(uid));

    return this.clientApprovalsRepository.getAllByClientUid(uid).stream()
        .map(UserFacade.UserDTO::new)
        .toList();
  }
}
