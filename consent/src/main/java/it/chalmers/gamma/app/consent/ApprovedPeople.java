package it.chalmers.gamma.app.consent;

import it.chalmers.gamma.app.client.domain.ClientUid;
import it.chalmers.gamma.app.user.DirectoryVisibility;
import it.chalmers.gamma.app.user.PublicProfile;
import java.util.List;

public interface ApprovedPeople {
  List<PublicProfile> forClient(ClientUid uid, DirectoryVisibility visibility);
}
