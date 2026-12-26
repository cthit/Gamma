package it.chalmers.gamma.clients;

import it.chalmers.gamma.access.ClientUid;
import it.chalmers.gamma.people.PublicProfile;
import java.util.List;

public interface ApprovedPeople {
  List<PublicProfile> forClient(ClientUid uid, boolean includeLocked);
}
