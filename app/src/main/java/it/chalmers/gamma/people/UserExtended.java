package it.chalmers.gamma.people;

import it.chalmers.gamma.images.ImageUri;
import it.chalmers.gamma.platform.Email;

public record UserExtended(Email email, int version, boolean locked, ImageUri avatarUri) {
  public UserExtended withEmail(Email newEmail) {
    return new UserExtended(newEmail, version, locked, avatarUri);
  }
}
