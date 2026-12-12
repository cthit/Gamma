package it.chalmers.gamma.app.user;

import it.chalmers.gamma.app.user.domain.UserId;
import java.util.Optional;

@FunctionalInterface
public interface PublicProfiles {
  Optional<PublicProfile> publicProfile(UserId id);
}
