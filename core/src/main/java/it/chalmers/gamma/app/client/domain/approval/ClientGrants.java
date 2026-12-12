package it.chalmers.gamma.app.client.domain.approval;

import it.chalmers.gamma.app.client.domain.ClientUid;
import it.chalmers.gamma.app.user.domain.UserId;

@FunctionalInterface
public interface ClientGrants {
  boolean isApprovedByUser(UserId user, ClientUid client);
}
