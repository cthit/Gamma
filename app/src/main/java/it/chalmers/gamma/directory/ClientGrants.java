package it.chalmers.gamma.directory;

import it.chalmers.gamma.access.ClientUid;
import it.chalmers.gamma.access.UserId;
import java.util.Set;

@FunctionalInterface
public interface ClientGrants {
  Set<UserId> approvedUsers(Set<UserId> users, ClientUid client);

  default boolean isApprovedByUser(UserId user, ClientUid client) {
    return approvedUsers(Set.of(user), client).contains(user);
  }
}
