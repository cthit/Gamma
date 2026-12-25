package it.chalmers.gamma.people;

import it.chalmers.gamma.access.UserId;
import it.chalmers.gamma.images.ImageUri;
import java.util.Optional;

public interface UserAvatars {

  Optional<ImageUri> getAvatarUri(UserId userId);
}
