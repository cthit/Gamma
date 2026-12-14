package it.chalmers.gamma.app.client.domain.approval;

import it.chalmers.gamma.app.client.domain.ClientUid;
import it.chalmers.gamma.app.user.domain.UserId;
import java.util.Set;

@FunctionalInterface
public interface ClientGrants {
  Set<UserId> approvedUsers(Set<UserId> users, ClientUid client);

  default boolean isApprovedByUser(UserId user, ClientUid client) {
    return approvedUsers(Set.of(user), client).contains(user);
  }
}
