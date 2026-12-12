package it.chalmers.gamma.app.user.domain;

import it.chalmers.gamma.app.image.domain.ImageUri;
import java.util.Optional;
import java.util.UUID;

public interface UserAvatarRepository {

  Optional<ImageUri> getAvatarUri(UserId userId);

  void removeAvatarUri(UUID userId);
}
