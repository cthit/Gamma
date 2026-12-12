package it.chalmers.gamma.app.user;

import it.chalmers.gamma.app.user.domain.GammaUser;
import java.util.UUID;

public record AdminProfile(
    String cid,
    String nick,
    String firstName,
    String lastName,
    UUID id,
    int version,
    int acceptanceYear,
    String email,
    boolean locked,
    String language) {

  public AdminProfile(GammaUser user) {
    this(
        user.cid().value(),
        user.nick().value(),
        user.firstName().value(),
        user.lastName().value(),
        user.id().value(),
        user.extended().version(),
        user.acceptanceYear().value(),
        user.extended().email().value(),
        user.extended().locked(),
        user.language().name());
  }
}
