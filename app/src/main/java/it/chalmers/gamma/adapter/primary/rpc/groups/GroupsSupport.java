package it.chalmers.gamma.adapter.primary.rpc.groups;

import it.chalmers.gamma.adapter.primary.rpc.RpcException;
import it.chalmers.gamma.app.group.GroupFacade;
import it.chalmers.gamma.app.supergroup.SuperGroupFacade;
import it.chalmers.gamma.rpc.v1.GroupMember;
import it.chalmers.gamma.rpc.v1.SuperGroupRef;
import it.chalmers.gamma.security.authentication.AuthenticationExtractor;
import it.chalmers.gamma.security.authentication.UserAuthentication;
import java.util.Optional;
import java.util.UUID;
import org.springframework.util.unit.DataSize;

/** What the services of groups, super groups and types share. */
final class GroupsSupport {

  private GroupsSupport() {}

  /** An id from a request. One that is not a uuid can't name anything, so it is not found. */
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

  /**
   * For admin methods whose facade doesn't check it itself. The access rules already only let
   * admins call them; this keeps them admin only if a rule changes.
   */
  static void requireAdmin() {
    if (!isAdmin()) {
      throw RpcException.permissionDenied("You are not authorized to view this page.");
    }
  }

  /** The signed in user, or null for other sessions. */
  static UUID signedInUserId() {
    return AuthenticationExtractor.getAuthentication() instanceof UserAuthentication user
        ? user.gammaUser().id().value()
        : null;
  }

  static GroupMember member(GroupFacade.GroupMemberDTO member) {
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

  static SuperGroupRef superGroupRef(SuperGroupFacade.SuperGroupDTO superGroup) {
    return SuperGroupRef.newBuilder()
        .setId(superGroup.id().toString())
        .setPrettyName(superGroup.prettyName())
        .setType(superGroup.type())
        .build();
  }

  static String nullToEmpty(String value) {
    return value == null ? "" : value;
  }

  /** Forms send empty fields as empty strings; Gamma stores them as nothing, like before. */
  static String trimToNull(String value) {
    String trimmed = value.strip();
    return trimmed.isEmpty() ? null : trimmed;
  }

  /** Such as "2MB", as the old pages wrote the upload limit. */
  static String sizeText(DataSize size) {
    return size.toMegabytes() + "MB";
  }
}
