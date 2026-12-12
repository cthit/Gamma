package it.chalmers.gamma.app.group;

import static it.chalmers.gamma.app.authentication.AccessGuard.*;

import it.chalmers.gamma.app.authentication.AccessGuard;
import it.chalmers.gamma.app.common.PrettyName;
import it.chalmers.gamma.app.common.StaleDomainObjectException;
import it.chalmers.gamma.app.group.domain.*;
import it.chalmers.gamma.app.image.domain.ImageUri;
import it.chalmers.gamma.app.post.PostFacade;
import it.chalmers.gamma.app.post.domain.PostId;
import it.chalmers.gamma.app.post.domain.PostRepository;
import it.chalmers.gamma.app.supergroup.SuperGroupFacade;
import it.chalmers.gamma.app.supergroup.domain.SuperGroupId;
import it.chalmers.gamma.app.supergroup.domain.SuperGroupRepository;
import it.chalmers.gamma.app.user.UserFacade;
import it.chalmers.gamma.app.user.domain.Name;
import it.chalmers.gamma.app.user.domain.UserId;
import it.chalmers.gamma.app.user.domain.UserRepository;
import jakarta.transaction.Transactional;
import java.time.Instant;
import java.time.Year;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

@Service
public class GroupFacade {

  private static final Logger LOGGER = LoggerFactory.getLogger(GroupFacade.class);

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
        new Group(
            GroupId.generate(),
            0,
            new Name(newGroup.name),
            new PrettyName(newGroup.prettyName),
            GroupYears.of(newGroup.yearStart, newGroup.yearEnd),
            this.superGroupRepository
                .get(new SuperGroupId(newGroup.superGroup))
                .orElseThrow(SuperGroupNotFoundRuntimeException::new),
            new ArrayList<>(),
            Optional.empty(),
            Optional.empty(),
            Instant.now());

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
        new Group(
            oldGroup.id(),
            updateGroup.version,
            new Name(updateGroup.name),
            new PrettyName(updateGroup.prettyName),
            GroupYears.of(updateGroup.yearStart, updateGroup.yearEnd),
            this.superGroupRepository
                .get(new SuperGroupId(updateGroup.superGroup))
                .orElseThrow(SuperGroupNotFoundRuntimeException::new),
            oldGroup.groupMembers(),
            oldGroup.avatarUri(),
            oldGroup.bannerUri(),
            oldGroup.createdAt());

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

  public Optional<GroupWithMembersDTO> getWithMembers(UUID groupId) {
    accessGuard.require(isSignedIn());

    return this.groupRepository.get(new GroupId(groupId)).map(GroupWithMembersDTO::new);
  }

  public List<GroupWithMembersDTO> getAllWithMembers() {
    accessGuard.require(isSignedIn());

    return this.groupRepository.getAll().stream().map(GroupWithMembersDTO::new).toList();
  }

  public List<GroupWithMembersDTO> getAllByMember(UUID userId) {
    accessGuard.require(isSignedIn());

    UserId memberId = new UserId(userId);
    return this.groupRepository.getAllByMember(memberId).stream()
        .filter(group ->
            group.groupMembers().stream().anyMatch(member -> member.user().id().equals(memberId)))
        .map(GroupWithMembersDTO::new)
        .toList();
  }

  public List<GroupDTO> getAll() {
    accessGuard.requireEither(isSignedIn(), isClientApi());

    return this.groupRepository.getAll().stream().map(GroupDTO::new).toList();
  }

  public Optional<GroupDTO> get(UUID id) {
    accessGuard.requireEither(isSignedIn());

    return this.groupRepository.get(new GroupId(id)).map(GroupDTO::new);
  }

  public List<GroupWithMembersDTO> getAllBySuperGroup(UUID superGroupId) {
    accessGuard.require(isSignedIn());

    return this.groupRepository.getAllBySuperGroup(new SuperGroupId(superGroupId)).stream()
        .map(GroupWithMembersDTO::new)
        .toList();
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
                    yearOf(group.years().map(GroupYears::start).orElse(null), group.createdAt()))
                .thenComparing(Group::createdAt))
        .map(latest -> {
          Optional<GroupYears> next =
              latest.years().map(like -> suggestedYears(like, taken, thisYear));
          return new NewGroupSuggestion(
              next.map(years -> nextName(latest.name().value(), latest.years().get(), years))
                  .orElse(null),
              latest.prettyName().value(),
              next.map(GroupYears::start).orElse(null),
              next.map(GroupYears::end).orElse(null));
        });
  }

  private static final ZoneId SWEDEN = ZoneId.of("Europe/Stockholm");

  /**
   * Years of the same kind as {@code like} (one year or two) starting this year, or next year when
   * those are {@code taken}.
   */
  static GroupYears suggestedYears(GroupYears like, List<GroupYears> taken, int thisYear) {
    GroupYears current = like.isSpan() ? GroupYears.span(thisYear) : GroupYears.single(thisYear);
    return taken.contains(current) ? current.next() : current;
  }

  /** The year a group is from: its first year, or the year it was created when it has none. */
  public static int yearOf(Integer yearStart, Instant createdAt) {
    return yearStart != null ? yearStart : createdAt.atZone(ZoneOffset.UTC).getYear();
  }

  /**
   * Changes the years at the end of a group's short name ("digit2025", "revisit2425") to {@code
   * next}. Returns null when the old years can't be found in the name.
   */
  static String nextName(String name, GroupYears years, GroupYears next) {
    List<Pair> candidates = new ArrayList<>();
    if (years.isSpan()) {
      candidates.add(
          new Pair(
              "%d%d".formatted(years.start(), years.end()),
              "%d%d".formatted(next.start(), next.end())));
      candidates.add(
          new Pair(
              "%02d%02d".formatted(years.start() % 100, years.end() % 100),
              "%02d%02d".formatted(next.start() % 100, next.end() % 100)));
    }
    candidates.add(new Pair(String.valueOf(years.start()), String.valueOf(next.start())));
    candidates.add(
        new Pair("%02d".formatted(years.start() % 100), "%02d".formatted(next.start() % 100)));

    String lower = name.toLowerCase(Locale.ROOT);
    for (Pair candidate : candidates) {
      if (lower.endsWith(candidate.from)) {
        return name.substring(0, name.length() - candidate.from.length()) + candidate.to;
      }
    }
    return null;
  }

  private record Pair(String from, String to) {}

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

  public record GroupMemberDTO(
      UserFacade.UserDTO user, PostFacade.PostDTO post, String unofficialPostName) {
    public GroupMemberDTO(GroupMember groupMember) {
      this(
          new UserFacade.UserDTO(groupMember.user()),
          new PostFacade.PostDTO(groupMember.post()),
          groupMember.unofficialPostName().value());
    }
  }

  /**
   * {@code prettyName} is the name people see, with the years ("digIT 25"). {@code baseName} is the
   * name without them ("digIT"), and {@code years} is just the years ("25", "24/25"), or null.
   */
  public record GroupDTO(
      UUID id,
      String name,
      String prettyName,
      String baseName,
      Integer yearStart,
      Integer yearEnd,
      String years,
      SuperGroupFacade.SuperGroupDTO superGroup,
      int version,
      Instant createdAt,
      String avatarVersion,
      String bannerVersion) {
    public GroupDTO(Group group) {
      this(
          group.id().value(),
          group.name().value(),
          group.displayName(),
          group.prettyName().value(),
          group.years().map(GroupYears::start).orElse(null),
          group.years().map(GroupYears::end).orElse(null),
          group.years().map(GroupYears::label).orElse(null),
          new SuperGroupFacade.SuperGroupDTO(group.superGroup()),
          group.version(),
          group.createdAt(),
          avatarVersionOf(group),
          bannerVersionOf(group));
    }
  }

  /** See {@link GroupDTO} for the name fields. */
  public record GroupWithMembersDTO(
      UUID id,
      int version,
      String name,
      String prettyName,
      String baseName,
      Integer yearStart,
      Integer yearEnd,
      String years,
      List<GroupMemberDTO> groupMembers,
      SuperGroupFacade.SuperGroupDTO superGroup,
      Instant createdAt,
      String avatarVersion,
      String bannerVersion) {
    public GroupWithMembersDTO(Group group) {
      this(
          group.id().value(),
          group.version(),
          group.name().value(),
          group.displayName(),
          group.prettyName().value(),
          group.years().map(GroupYears::start).orElse(null),
          group.years().map(GroupYears::end).orElse(null),
          group.years().map(GroupYears::label).orElse(null),
          group.groupMembers().stream().map(GroupMemberDTO::new).toList(),
          new SuperGroupFacade.SuperGroupDTO(group.superGroup()),
          group.createdAt(),
          avatarVersionOf(group),
          bannerVersionOf(group));
    }

    /**
     * The years if the group has any, otherwise its name: how it's told apart in its super group.
     */
    public String yearsOrName() {
      return years != null ? years : baseName;
    }
  }

  /** Identifies the group's avatar image in urls ({@code ?v=}), so a new image is never cached. */
  private static String avatarVersionOf(Group group) {
    return group.avatarUri().orElse(ImageUri.defaultGroupAvatar()).version();
  }

  private static String bannerVersionOf(Group group) {
    return group.bannerUri().orElse(ImageUri.defaultGroupBanner()).version();
  }

  public static class UserNotFoundRuntimeException extends RuntimeException {}

  public static class PostNotFoundRuntimeException extends RuntimeException {}

  public static class GroupNotFoundRuntimeException extends RuntimeException {}

  public static class SuperGroupNotFoundRuntimeException extends RuntimeException {}
}
