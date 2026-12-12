package it.chalmers.gamma.app.group.domain;

import it.chalmers.gamma.app.image.domain.ImageUri;
import it.chalmers.gamma.app.post.domain.PostId;
import it.chalmers.gamma.app.user.domain.UserId;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.function.Consumer;

public interface GroupRepository {

  enum Revision {
    SINGLE,
    DETAILS_AND_ROSTER
  }

  void save(Group group);

  void save(Group group, Revision revision)
      throws GroupNameAlreadyExistsRuntimeException,
          SuperGroupNotFoundRuntimeException,
          UserNotFoundRuntimeException,
          PostNotFoundRuntimeException;

  void delete(GroupId groupId) throws GroupNotFoundException;

  OptionalInt changeUnofficialPostNames(
      GroupId groupId, UserId userId, List<UnofficialPostNameChange> changes)
      throws GroupNotFoundException;

  record UnofficialPostNameChange(PostId postId, String from, UnofficialPostName to) {}

  ImageChange setAvatarUri(GroupId groupId, Optional<ImageUri> avatarUri, Consumer<Group> mayChange)
      throws GroupNotFoundException;

  ImageChange setBannerUri(GroupId groupId, Optional<ImageUri> bannerUri, Consumer<Group> mayChange)
      throws GroupNotFoundException;

  record ImageChange(Optional<ImageUri> replaced, Optional<ImageUri> image, int groupVersion) {}

  boolean isEmpty();

  Optional<Group> get(GroupId groupId);

  class GroupNotFoundException extends Exception {}

  class GroupNameAlreadyExistsRuntimeException extends RuntimeException {}

  class SuperGroupNotFoundRuntimeException extends RuntimeException {}

  class UserNotFoundRuntimeException extends RuntimeException {}

  class PostNotFoundRuntimeException extends RuntimeException {}
}
