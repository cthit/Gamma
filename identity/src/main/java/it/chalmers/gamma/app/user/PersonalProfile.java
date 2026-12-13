package it.chalmers.gamma.app.user;

import it.chalmers.gamma.app.directory.MembershipQueries.Membership;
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
    List<Membership> groups,
    String language,
    boolean isAdmin,
    boolean recoveryEmailUnverified,
    int version) {
  public PersonalProfile {
    groups = List.copyOf(groups);
  }

  public PersonalProfile(
      GammaUser user, List<Membership> groups, boolean isAdmin, boolean recoveryEmailUnverified) {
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
        recoveryEmailUnverified,
        user.extended().version());
  }
}
