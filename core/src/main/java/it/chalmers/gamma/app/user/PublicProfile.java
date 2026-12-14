package it.chalmers.gamma.app.user;

import it.chalmers.gamma.app.user.domain.GammaUser;
import java.util.UUID;

public record PublicProfile(
    String cid,
    String nick,
    String firstName,
    String lastName,
    UUID id,
    int acceptanceYear,
    String avatarVersion) {
  public PublicProfile(GammaUser user) {
    this(
        user.cid().value(),
        user.nick().value(),
        user.firstName().value(),
        user.lastName().value(),
        user.id().value(),
        user.acceptanceYear().value(),
        user.avatarVersion());
  }

  public String fullName() {
    return firstName + " '" + nick + "' " + lastName;
  }
}
