package it.chalmers.gamma.app.user;

import it.chalmers.gamma.app.user.domain.UserId;
import java.util.Optional;

public interface ProfileQueries extends PublicProfiles {
  Optional<AdminProfile> administrativeProfile(UserId id);
}
