package it.chalmers.gamma.app.user;

import it.chalmers.gamma.app.user.MeFacade.MyMembership;
import it.chalmers.gamma.app.user.domain.GammaUser;
import java.util.List;
import java.util.UUID;

public record PersonalProfile(
    String nick,
    String firstName,
    String lastName,
    String cid,
    String email,
    UUID id,
    int acceptanceYear,
    List<MyMembership> groups,
    String language,
    boolean isAdmin,
    boolean recoveryEmailUnverified) {
  public PersonalProfile(
      GammaUser user, List<MyMembership> groups, boolean isAdmin, boolean recoveryEmailUnverified) {
    this(
        user.nick().value(),
        user.firstName().value(),
        user.lastName().value(),
        user.cid().value(),
        user.extended().email().value(),
        user.id().value(),
        user.acceptanceYear().value(),
        groups,
        user.language().name(),
        isAdmin,
        recoveryEmailUnverified);
  }
}
