package it.chalmers.gamma.app.user.domain;

import it.chalmers.gamma.app.common.Email;
import it.chalmers.gamma.app.image.domain.ImageUri;
import java.io.Serializable;
import java.util.Objects;

public record GammaUser(
    UserId id,
    Cid cid,
    Nick nick,
    FirstName firstName,
    LastName lastName,
    AcceptanceYear acceptanceYear,
    Language language,
    UserExtended extended)
    implements Serializable {

  public GammaUser {
    Objects.requireNonNull(id);
    Objects.requireNonNull(cid);
    Objects.requireNonNull(nick);
    Objects.requireNonNull(firstName);
    Objects.requireNonNull(lastName);
    Objects.requireNonNull(acceptanceYear);
  }

  public GammaUser editProfile(
      Nick nick, FirstName firstName, LastName lastName, Language language) {
    return new GammaUser(id, cid, nick, firstName, lastName, acceptanceYear, language, extended);
  }

  public GammaUser correctRegistration(AcceptanceYear year, Email email) {
    return new GammaUser(
        id, cid, nick, firstName, lastName, year, language, extended.withEmail(email));
  }

  public GammaUser withAvatarUri(ImageUri avatarUri) {
    return new GammaUser(
        id,
        cid,
        nick,
        firstName,
        lastName,
        acceptanceYear,
        language,
        extended.withAvatarUri(avatarUri));
  }
}
