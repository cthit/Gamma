package it.chalmers.gamma.people;

import it.chalmers.gamma.access.UserId;
import java.util.Optional;

public interface ProfileQueries extends PublicProfiles {
  Optional<AdminProfile> administrativeProfile(UserId id);
}
