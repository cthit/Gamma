package it.chalmers.gamma.app.user.domain;

import it.chalmers.gamma.app.common.Email;
import it.chalmers.gamma.app.image.domain.ImageUri;

public record UserExtended(Email email, int version, boolean locked, ImageUri avatarUri) {
  public UserExtended withAvatarUri(ImageUri newAvatarUri) {
    return new UserExtended(email, version, locked, newAvatarUri);
  }

  public UserExtended withEmail(Email newEmail) {
    return new UserExtended(newEmail, version, locked, avatarUri);
  }
}
