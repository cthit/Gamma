package it.chalmers.gamma.people;

import it.chalmers.gamma.access.UserId;
import it.chalmers.gamma.images.ImageUri;
import it.chalmers.gamma.platform.Email;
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
    UserExtended extended,
    String avatarVersion)
    implements Serializable {

  public GammaUser(
      UserId id,
      Cid cid,
      Nick nick,
      FirstName firstName,
      LastName lastName,
      AcceptanceYear acceptanceYear,
      Language language,
      UserExtended extended) {
    this(id, cid, nick, firstName, lastName, acceptanceYear, language, extended, null);
  }

  public GammaUser {
    if (extended != null || avatarVersion == null) {
      avatarVersion = ImageUri.userAvatarVersion(extended == null ? null : extended.avatarUri());
    }
    Objects.requireNonNull(id);
    Objects.requireNonNull(cid);
    Objects.requireNonNull(nick);
    Objects.requireNonNull(firstName);
    Objects.requireNonNull(lastName);
    Objects.requireNonNull(acceptanceYear);
  }

  public GammaUser editProfile(
      Nick nick, FirstName firstName, LastName lastName, Language language) {
    return new GammaUser(
        id, cid, nick, firstName, lastName, acceptanceYear, language, extended, avatarVersion);
  }

  public GammaUser correctRegistration(AcceptanceYear year, Email email) {
    return new GammaUser(
        id, cid, nick, firstName, lastName, year, language, extended.withEmail(email));
  }
}
