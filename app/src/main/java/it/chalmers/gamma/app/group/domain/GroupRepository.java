package it.chalmers.gamma.app.group.domain;

import it.chalmers.gamma.app.common.StaleDomainObjectException;
import it.chalmers.gamma.app.image.domain.ImageUri;
import it.chalmers.gamma.app.post.domain.PostId;
import it.chalmers.gamma.app.supergroup.domain.SuperGroupId;
import it.chalmers.gamma.app.user.domain.Name;
import it.chalmers.gamma.app.user.domain.UserId;
import it.chalmers.gamma.app.user.domain.UserMembership;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.function.Consumer;

public interface GroupRepository {

  void save(Group group)
      throws GroupNameAlreadyExistsRuntimeException,
          SuperGroupNotFoundRuntimeException,
          UserNotFoundRuntimeException,
          PostNotFoundRuntimeException;

  void delete(GroupId groupId) throws GroupNotFoundException;

  /**
   * Sets the unofficial post names of some of a user's memberships in a group, and only those.
   * Saving the whole group would drop the members the signed in user can't see, such as locked
   * users. Each name is only set while it is still the name it is changed from. Changes of the
   * group's post names wait for each other, and they make an admin's edit of the group that was
   * loaded before them stale.
   *
   * <p>A change that fails leaves the changes before it written, so call it in a transaction that
   * the exception rolls back.
   *
   * @return the group's version after the change, or empty when there was nothing to change
   * @throws GroupNotFoundException when there is no such group
   * @throws PostNotFoundRuntimeException when the user doesn't hold one of the posts in the group
   * @throws StaleDomainObjectException when one of the names is no longer the name it is changed
   *     from
   */
  OptionalInt changeUnofficialPostNames(
      GroupId groupId, UserId userId, List<UnofficialPostNameChange> changes)
      throws GroupNotFoundException;

  /** A new unofficial name for a post, and the name it is changed from: empty for none. */
  record UnofficialPostNameChange(PostId postId, String from, UnofficialPostName to) {}

  /**
   * Sets a group's avatar, or removes it with empty, and nothing else of the group: saving the
   * group whole would drop the members the signed in user can't see, such as locked users. Changes
   * of the group's images wait for each other, and they make an admin's edit of the group that was
   * loaded before them stale.
   *
   * <p>{@code mayChange} is given the group as it is once it is locked, in the same transaction as
   * the write, and refuses the change by throwing: nothing is written then. Whatever it checks
   * can't change before the write, such as whether someone is still a member: removing a member
   * locks the group too.
   *
   * @return the avatar it replaced, if the group had one of its own, the one it has now and the
   *     group's new version, all as this change left them
   * @throws GroupNotFoundException when there is no such group
   */
  ImageChange setAvatarUri(GroupId groupId, Optional<ImageUri> avatarUri, Consumer<Group> mayChange)
      throws GroupNotFoundException;

  /** Sets a group's banner, or removes it with empty, like {@link #setAvatarUri}. */
  ImageChange setBannerUri(GroupId groupId, Optional<ImageUri> bannerUri, Consumer<Group> mayChange)
      throws GroupNotFoundException;

  /**
   * A change of a group's avatar or banner, as the change itself left the group: read with the
   * group locked, in the transaction that wrote it, so that no other change can come in between.
   *
   * @param replaced the image it replaced, if the group had one of its own
   * @param image the image the group has of its own now, empty for none
   * @param groupVersion the group's version after the change: a group loaded at the version right
   *     before it differs only in this image
   */
  record ImageChange(Optional<ImageUri> replaced, Optional<ImageUri> image, int groupVersion) {}

  List<Group> getAll();

  List<Group> getAllBySuperGroup(SuperGroupId superGroupId);

  List<Group> getAllByPost(PostId postId);

  List<Group> getAllByMember(UserId userId);

  List<UserMembership> getAllByUser(UserId userId);

  Optional<Group> get(GroupId groupId);

  Optional<Group> get(Name name);

  class GroupNotFoundException extends Exception {}

  class GroupNameAlreadyExistsRuntimeException extends RuntimeException {}

  class SuperGroupNotFoundRuntimeException extends RuntimeException {}

  class UserNotFoundRuntimeException extends RuntimeException {}

  class PostNotFoundRuntimeException extends RuntimeException {}
}
