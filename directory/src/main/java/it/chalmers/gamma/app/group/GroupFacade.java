package it.chalmers.gamma.app.group;

import static it.chalmers.gamma.app.authentication.AccessGuard.*;

import it.chalmers.gamma.app.authentication.AccessGuard;
import it.chalmers.gamma.app.common.PrettyName;
import it.chalmers.gamma.app.common.StaleDomainObjectException;
import it.chalmers.gamma.app.group.domain.*;
import it.chalmers.gamma.app.post.domain.PostId;
import it.chalmers.gamma.app.supergroup.domain.SuperGroupId;
import it.chalmers.gamma.app.user.domain.Name;
import it.chalmers.gamma.app.user.domain.UserId;
import java.util.List;
import java.util.OptionalInt;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class GroupFacade {

  private final AccessGuard accessGuard;
  private final GroupRepository groupRepository;

  public GroupFacade(AccessGuard accessGuard, GroupRepository groupRepository) {
    this.accessGuard = accessGuard;
    this.groupRepository = groupRepository;
  }

  @Transactional
  public UUID createWithMembers(NewGroup details, List<ShallowMember> members) {
    accessGuard.require(isAdmin());
    var group =
        Group.create(
            new Name(details.name()),
            new PrettyName(details.prettyName()),
            GroupYears.of(details.yearStart(), details.yearEnd()),
            new SuperGroupId(details.superGroup()));
    saveWithRoster(group, members);
    return group.id().value();
  }

  @Transactional
  public void updateWithMembers(UpdateGroup details, List<ShallowMember> members) {
    accessGuard.require(isAdmin());
    var group =
        load(new GroupId(details.id()))
            .revise(
                details.version(),
                new Name(details.name()),
                new PrettyName(details.prettyName()),
                GroupYears.of(details.yearStart(), details.yearEnd()),
                new SuperGroupId(details.superGroup()));
    saveWithRoster(group, members);
  }

  private Group load(GroupId id) {
    return groupRepository.get(id).orElseThrow(GroupNotFoundRuntimeException::new);
  }

  private void saveWithRoster(Group group, List<ShallowMember> members) {
    try {
      var roster = members.stream().map(ShallowMember::assignment).toList();
      groupRepository.save(
          group.withGroupMembers(roster), GroupRepository.Revision.DETAILS_AND_ROSTER);
    } catch (GroupRepository.SuperGroupNotFoundRuntimeException missing) {
      throw new SuperGroupNotFoundRuntimeException();
    } catch (GroupRepository.PostNotFoundRuntimeException missing) {
      throw new PostNotFoundRuntimeException();
    } catch (GroupRepository.UserNotFoundRuntimeException missing) {
      throw new UserNotFoundRuntimeException();
    }
  }

  /**
   * Changes the unofficial names of a user's posts in a group, all or nothing. Each name is only
   * changed while it is still the name it is changed from, the one the user started from: when
   * someone else has changed it since, nothing is changed, so that their change isn't undone
   * unseen. Only these memberships are written: the group as the signed in user sees it can leave
   * out members, such as locked users, and saving it whole would remove them.
   *
   * @return the group's version after the change, or empty when there was nothing to change
   * @throws GroupNotFoundRuntimeException when there is no such group
   * @throws PostNotFoundRuntimeException when the user doesn't hold one of the posts in the group
   * @throws StaleDomainObjectException when one of the names is no longer the name it is changed
   *     from
   */
  @Transactional
  public OptionalInt changeUnofficialPostNames(
      UUID groupId, UUID userId, List<UnofficialPostNameChange> changes) {
    accessGuard.requireEither(isAdmin(), isMe(new UserId(userId)));

    List<GroupRepository.UnofficialPostNameChange> checked =
        changes.stream()
            .map(change ->
                new GroupRepository.UnofficialPostNameChange(
                    new PostId(change.postId()),
                    change.from(),
                    new UnofficialPostName(change.to())))
            .toList();
    try {
      return this.groupRepository.changeUnofficialPostNames(
          new GroupId(groupId), new UserId(userId), checked);
    } catch (GroupRepository.GroupNotFoundException e) {
      throw new GroupNotFoundRuntimeException();
    } catch (GroupRepository.PostNotFoundRuntimeException e) {
      throw new PostNotFoundRuntimeException();
    }
  }

  /**
   * A new unofficial name for one of a user's posts, null for none, and the name it is changed
   * from: empty for none.
   */
  public record UnofficialPostNameChange(UUID postId, String from, String to) {}

  @Transactional
  public void delete(UUID id) throws GroupNotFoundRuntimeException {
    accessGuard.require(isAdmin());

    try {
      this.groupRepository.delete(new GroupId(id));
    } catch (GroupRepository.GroupNotFoundException e) {
      throw new GroupNotFoundRuntimeException();
    }
  }

  public record NewGroup(
      String name, String prettyName, Integer yearStart, Integer yearEnd, UUID superGroup) {}

  public record UpdateGroup(
      UUID id,
      int version,
      String name,
      String prettyName,
      Integer yearStart,
      Integer yearEnd,
      UUID superGroup) {}

  public record ShallowMember(UUID userId, UUID postId, String unofficialPostName) {
    GroupMember assignment() {
      return new GroupMember(
          new UserId(userId), new PostId(postId), new UnofficialPostName(unofficialPostName));
    }
  }

  public static class UserNotFoundRuntimeException extends RuntimeException {}

  public static class PostNotFoundRuntimeException extends RuntimeException {}

  public static class GroupNotFoundRuntimeException extends RuntimeException {}

  public static class SuperGroupNotFoundRuntimeException extends RuntimeException {}
}
