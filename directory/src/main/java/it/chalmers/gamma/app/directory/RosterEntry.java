package it.chalmers.gamma.app.directory;

import it.chalmers.gamma.app.group.domain.GroupMember;
import it.chalmers.gamma.app.user.PublicProfile;

public record RosterEntry(PublicProfile user, PostSummary post, String unofficialPostName) {
  public RosterEntry(GroupMember groupMember) {
    this(
        new PublicProfile(groupMember.user()),
        new PostSummary(groupMember.post()),
        groupMember.unofficialPostName().value());
  }
}
