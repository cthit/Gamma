package it.chalmers.gamma.adapter.primary.rpc.groups;

import it.chalmers.gamma.adapter.primary.rpc.RpcException;
import it.chalmers.gamma.app.directory.RosterEntry;
import it.chalmers.gamma.app.directory.SuperGroupSummary;
import it.chalmers.gamma.rpc.v1.GroupMember;
import it.chalmers.gamma.rpc.v1.SuperGroupRef;
import it.chalmers.gamma.security.authentication.AuthenticationExtractor;
import it.chalmers.gamma.security.authentication.UserAuthentication;
import java.util.Optional;
import java.util.UUID;
import org.springframework.util.unit.DataSize;

final class GroupsSupport {

  private GroupsSupport() {}

  static Optional<UUID> parseId(String id) {
    try {
      return Optional.of(UUID.fromString(id));
    } catch (IllegalArgumentException e) {
      return Optional.empty();
    }
  }

  static boolean isAdmin() {
    return AuthenticationExtractor.getAuthentication() instanceof UserAuthentication user
        && user.isAdmin();
  }

  static void requireAdmin() {
    if (!isAdmin()) {
      throw RpcException.permissionDenied("You are not authorized to view this page.");
    }
  }

  static UUID signedInUserId() {
    return AuthenticationExtractor.getAuthentication() instanceof UserAuthentication user
        ? user.userId().value()
        : null;
  }

  static GroupMember member(RosterEntry member) {
    return GroupMember.newBuilder()
        .setUserId(member.user().id().toString())
        .setNick(member.user().nick())
        .setAvatarVersion(member.user().avatarVersion())
        .setFirstName(member.user().firstName())
        .setLastName(member.user().lastName())
        .setPostId(member.post().id().toString())
        .setPostName(member.post().enName())
        .setUnofficialPostName(nullToEmpty(member.unofficialPostName()))
        .build();
  }

  static SuperGroupRef superGroupRef(SuperGroupSummary superGroup) {
    return SuperGroupRef.newBuilder()
        .setId(superGroup.id().toString())
        .setPrettyName(superGroup.prettyName())
        .setType(superGroup.type())
        .build();
  }

  static String nullToEmpty(String value) {
    return value == null ? "" : value;
  }

  static String trimToNull(String value) {
    String trimmed = value.strip();
    return trimmed.isEmpty() ? null : trimmed;
  }

  static String sizeText(DataSize size) {
    return size.toMegabytes() + "MB";
  }
}
