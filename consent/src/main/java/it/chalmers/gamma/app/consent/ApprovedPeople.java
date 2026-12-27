package it.chalmers.gamma.app.consent;

import it.chalmers.gamma.app.client.domain.ClientUid;
import it.chalmers.gamma.app.user.DirectoryVisibility;
import it.chalmers.gamma.app.user.PublicProfile;
import it.chalmers.gamma.app.user.domain.UserId;
import java.util.List;
import java.util.Optional;

public interface ApprovedPeople {
  List<PublicProfile> forClient(ClientUid uid, DirectoryVisibility visibility);

  Optional<PublicProfile> forClientUser(ClientUid uid, UserId user, DirectoryVisibility visibility);
}
