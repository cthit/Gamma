package it.chalmers.gamma.app.group;

import static it.chalmers.gamma.app.authentication.AccessGuard.*;

import it.chalmers.gamma.app.authentication.AccessGuard;
import it.chalmers.gamma.app.common.PrettyName;
import it.chalmers.gamma.app.common.StaleDomainObjectException;
import it.chalmers.gamma.app.directory.GroupSummary;
import it.chalmers.gamma.app.group.domain.*;
import it.chalmers.gamma.app.post.domain.PostId;
import it.chalmers.gamma.app.post.domain.PostRepository;
import it.chalmers.gamma.app.supergroup.domain.SuperGroupId;
import it.chalmers.gamma.app.supergroup.domain.SuperGroupRepository;
import it.chalmers.gamma.app.user.domain.Name;
import it.chalmers.gamma.app.user.domain.UserId;
import it.chalmers.gamma.app.user.domain.UserRepository;
import java.time.Year;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class GroupFacade {

  private final AccessGuard accessGuard;
  private final GroupRepository groupRepository;
  private final UserRepository userRepository;
  private final PostRepository postRepository;
  private final SuperGroupRepository superGroupRepository;

  public GroupFacade(
      AccessGuard accessGuard,
      GroupRepository groupRepository,
      UserRepository userRepository,
      PostRepository postRepository,
      SuperGroupRepository superGroupRepository) {
    this.accessGuard = accessGuard;
    this.groupRepository = groupRepository;
    this.userRepository = userRepository;
    this.postRepository = postRepository;
    this.superGroupRepository = superGroupRepository;
  }

  public UUID create(NewGroup newGroup) {
    accessGuard.require(isAdmin());

    Group group =
        Group.create(
            new Name(newGroup.name),
            new PrettyName(newGroup.prettyName),
            GroupYears.of(newGroup.yearStart, newGroup.yearEnd),
            this.superGroupRepository
                .get(new SuperGroupId(newGroup.superGroup))
                .orElseThrow(SuperGroupNotFoundRuntimeException::new));

    this.groupRepository.save(group);

    return group.id().value();
  }

  @Transactional
  public void update(UpdateGroup updateGroup) {
    accessGuard.require(isAdmin());

    GroupId groupId = new GroupId(updateGroup.id);
    Group oldGroup =
        this.groupRepository.get(groupId).orElseThrow(GroupNotFoundRuntimeException::new);
    Group newGroup =
        oldGroup.revise(
            updateGroup.version,
            new Name(updateGroup.name),
            new PrettyName(updateGroup.prettyName),
            GroupYears.of(updateGroup.yearStart, updateGroup.yearEnd),
            this.superGroupRepository
                .get(new SuperGroupId(updateGroup.superGroup))
                .orElseThrow(SuperGroupNotFoundRuntimeException::new));

    this.groupRepository.save(newGroup);
  }

  /**
   * Creates a group with its members, all or nothing: a member or post that no longer exists leaves
   * no group behind.
   */
  @Transactional
  public UUID createWithMembers(NewGroup newGroup, List<ShallowMember> members) {
    UUID id = create(newGroup);
    setMembers(id, members);
    return id;
  }

  /**
   * Changes a group and its members, all or nothing: a member or post that no longer exists leaves
   * the group as it was.
   */
  @Transactional
  public void updateWithMembers(UpdateGroup updateGroup, List<ShallowMember> members) {
    update(updateGroup);
    setMembers(updateGroup.id, members);
  }

  public void setMembers(UUID groupId, List<ShallowMember> newMembers)
      throws GroupNotFoundRuntimeException {
    accessGuard.require(isAdmin());

    Group oldGroup =
        this.groupRepository
            .get(new GroupId(groupId))
            .orElseThrow(GroupNotFoundRuntimeException::new);

    List<GroupMember> newGroupMembers = new ArrayList<>();

    for (ShallowMember shallowMember : newMembers) {
      newGroupMembers.add(
          new GroupMember(
              this.postRepository
                  .get(new PostId(shallowMember.postId))
                  .orElseThrow(PostNotFoundRuntimeException::new),
              new UnofficialPostName(shallowMember.unofficialPostName),
              this.userRepository
                  .get(new UserId(shallowMember.userId))
                  .orElseThrow(UserNotFoundRuntimeException::new)));
    }

    this.groupRepository.save(oldGroup.withGroupMembers(newGroupMembers));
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

  public boolean groupWithNameAlreadyExists(UUID id, String name) {
    accessGuard.require(isSignedIn());

    Optional<Group> maybeGroup = this.groupRepository.get(new Name(name));

    return maybeGroup.filter(group -> !group.id().value().equals(id)).isPresent();
  }

  public List<GroupSummary> getAll() {
    accessGuard.requireEither(isSignedIn(), isClientApi());

    return this.groupRepository.getAll().stream().map(GroupSummary::new).toList();
  }

  public Optional<GroupSummary> get(UUID id) {
    accessGuard.requireEither(isSignedIn());

    return this.groupRepository.get(new GroupId(id)).map(GroupSummary::new);
  }

  /**
   * What a new group in the super group probably looks like: named like its newest group, with the
   * same kind of years, for this year, or for next year when the super group already has this
   * year's group. Empty when the super group has no groups yet.
   */
  public Optional<NewGroupSuggestion> suggestNext(UUID superGroupId) {
    accessGuard.require(isAdmin());

    List<Group> groups = this.groupRepository.getAllBySuperGroup(new SuperGroupId(superGroupId));
    List<GroupYears> taken = groups.stream().flatMap(group -> group.years().stream()).toList();
    int thisYear = Year.now(SWEDEN).getValue();
    return groups.stream()
        .max(
            Comparator.comparingInt((Group group) ->
                    GroupYears.yearOf(
                        group.years().map(GroupYears::start).orElse(null), group.createdAt()))
                .thenComparing(Group::createdAt))
        .map(latest -> {
          Optional<GroupYears> next =
              latest.years().map(like -> GroupYears.suggestedYears(like, taken, thisYear));
          return new NewGroupSuggestion(
              next.map(years ->
                      GroupYears.nextName(latest.name().value(), latest.years().get(), years))
                  .orElse(null),
              latest.prettyName().value(),
              next.map(GroupYears::start).orElse(null),
              next.map(GroupYears::end).orElse(null));
        });
  }

  private static final ZoneId SWEDEN = ZoneId.of("Europe/Stockholm");

  public record NewGroupSuggestion(
      String name, String prettyName, Integer yearStart, Integer yearEnd) {}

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

  public record ShallowMember(UUID userId, UUID postId, String unofficialPostName) {}

  public static class UserNotFoundRuntimeException extends RuntimeException {}

  public static class PostNotFoundRuntimeException extends RuntimeException {}

  public static class GroupNotFoundRuntimeException extends RuntimeException {}

  public static class SuperGroupNotFoundRuntimeException extends RuntimeException {}
}
