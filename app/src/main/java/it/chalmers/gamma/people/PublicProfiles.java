package it.chalmers.gamma.people;

import it.chalmers.gamma.access.UserId;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

@FunctionalInterface
public interface PublicProfiles {
  Map<UserId, PublicProfile> publicProfiles(Set<UserId> ids);

  default Optional<PublicProfile> publicProfile(UserId id) {
    return Optional.ofNullable(publicProfiles(Set.of(id)).get(id));
  }
}
