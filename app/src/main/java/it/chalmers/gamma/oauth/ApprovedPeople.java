package it.chalmers.gamma.oauth;

import it.chalmers.gamma.access.ClientUid;
import it.chalmers.gamma.people.DirectoryVisibility;
import it.chalmers.gamma.people.PublicProfile;
import java.util.List;

public interface ApprovedPeople {
  List<PublicProfile> forClient(ClientUid uid, DirectoryVisibility visibility);
}
