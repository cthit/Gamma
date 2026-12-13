package it.chalmers.gamma.app.user.domain;

import it.chalmers.gamma.app.image.domain.ImageUri;
import java.util.Optional;

public interface UserAvatarRepository {

  Optional<ImageUri> getAvatarUri(UserId userId);

  void removeAvatarUri(UserId userId);
}
