package it.chalmers.gamma.app.user.domain;

import it.chalmers.gamma.app.common.Email;
import it.chalmers.gamma.app.image.domain.ImageUri;

/**
 * Extension of User. Usually, records in Gamma always have to be valid, but UserExtended is an
 * exception. To limit the amount of data that can accidentally be leaked, UserExtended can be
 * partial complete. For example, account-scaffold api needs to have access to email and
 * gdprTrained, but not the rest of the data.
 */
public record UserExtended(Email email, int version, boolean locked, ImageUri avatarUri) {
  public UserExtended withAvatarUri(ImageUri newAvatarUri) {
    return new UserExtended(email, version, locked, newAvatarUri);
  }

  public UserExtended withEmail(Email newEmail) {
    return new UserExtended(newEmail, version, locked, avatarUri);
  }
}
