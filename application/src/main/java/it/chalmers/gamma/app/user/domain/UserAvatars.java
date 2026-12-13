package it.chalmers.gamma.app.user.domain;

import it.chalmers.gamma.app.image.domain.ImageUri;
import java.util.Optional;

public interface UserAvatars {

  Optional<ImageUri> getAvatarUri(UserId userId);
}
