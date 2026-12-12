package it.chalmers.gamma.app.consent;

import it.chalmers.gamma.app.user.domain.UserId;
import java.util.List;
import java.util.UUID;

public interface ApprovedClients {
  record Summary(UUID clientUid, String name, String enDescription) {}

  List<Summary> current(UserId user);

  List<Summary> withdrawn(UserId user);
}
