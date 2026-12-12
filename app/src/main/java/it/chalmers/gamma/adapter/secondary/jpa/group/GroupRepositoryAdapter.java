package it.chalmers.gamma.adapter.secondary.jpa.group;

import it.chalmers.gamma.adapter.secondary.jpa.supergroup.SuperGroupJpaRepository;
import it.chalmers.gamma.adapter.secondary.jpa.user.UserJpaRepository;
import it.chalmers.gamma.adapter.secondary.jpa.util.MutableEntity;
import it.chalmers.gamma.adapter.secondary.jpa.util.PersistenceErrorHelper;
import it.chalmers.gamma.adapter.secondary.jpa.util.PersistenceErrorState;
import it.chalmers.gamma.app.common.StaleDomainObjectException;
import it.chalmers.gamma.app.group.domain.Group;
import it.chalmers.gamma.app.group.domain.GroupId;
import it.chalmers.gamma.app.group.domain.GroupRepository;
import it.chalmers.gamma.app.group.domain.GroupYears;
import it.chalmers.gamma.app.group.domain.UnofficialPostName;
import it.chalmers.gamma.app.group.domain.UserMembership;
import it.chalmers.gamma.app.image.domain.ImageUri;
import it.chalmers.gamma.app.post.domain.PostId;
import it.chalmers.gamma.app.supergroup.domain.SuperGroupId;
import it.chalmers.gamma.app.user.domain.Name;
import it.chalmers.gamma.app.user.domain.UserId;
import jakarta.transaction.Transactional;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.UUID;
import java.util.function.Consumer;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.stereotype.Service;

@Service
@Transactional
public class GroupRepositoryAdapter implements GroupRepository {

  private static final PersistenceErrorState SUPER_GROUP_NOT_FOUND =
      new PersistenceErrorState(
          "g_group_super_group_id_fkey", PersistenceErrorState.Type.FOREIGN_KEY_VIOLATION);
  private static final PersistenceErrorState GROUP_NAME_ALREADY_EXISTS =
      new PersistenceErrorState("g_group_e_name_key", PersistenceErrorState.Type.NOT_UNIQUE);
  private static final PersistenceErrorState USER_NOT_FOUND =
      new PersistenceErrorState(
          "g_membership_user_id_fkey", PersistenceErrorState.Type.FOREIGN_KEY_VIOLATION);
  private static final PersistenceErrorState POST_NOT_FOUND =
      new PersistenceErrorState(
          "g_membership_post_id_fkey", PersistenceErrorState.Type.FOREIGN_KEY_VIOLATION);
  private final GroupJpaRepository groupJpaRepository;
  private final GroupEntityConverter groupEntityConverter;
  private final MembershipJpaRepository membershipJpaRepository;
  private final PostEntityConverter postEntityConverter;
  private final SuperGroupJpaRepository superGroupJpaRepository;
  private final PostJpaRepository postJpaRepository;
  private final UserJpaRepository userJpaRepository;
  private final GroupImagesJpaRepository groupImagesJpaRepository;

  public GroupRepositoryAdapter(
      GroupJpaRepository groupJpaRepository,
      GroupEntityConverter groupEntityConverter,
      MembershipJpaRepository membershipJpaRepository,
      PostEntityConverter postEntityConverter,
      SuperGroupJpaRepository superGroupJpaRepository,
      PostJpaRepository postJpaRepository,
      UserJpaRepository userJpaRepository,
      GroupImagesJpaRepository groupImagesJpaRepository) {
    this.groupJpaRepository = groupJpaRepository;
    this.groupEntityConverter = groupEntityConverter;
    this.membershipJpaRepository = membershipJpaRepository;
    this.postEntityConverter = postEntityConverter;
    this.superGroupJpaRepository = superGroupJpaRepository;
    this.postJpaRepository = postJpaRepository;
    this.userJpaRepository = userJpaRepository;
    this.groupImagesJpaRepository = groupImagesJpaRepository;
  }

  @Override
  public void save(Group group) {
    try {
      this.groupJpaRepository.saveAndFlush(toEntity(group));
    } catch (DataIntegrityViolationException e) {
      PersistenceErrorState state = PersistenceErrorHelper.getState(e);

      if (state.equals(SUPER_GROUP_NOT_FOUND)) {
        throw new SuperGroupNotFoundRuntimeException();
      } else if (state.equals(GROUP_NAME_ALREADY_EXISTS)) {
        throw new GroupNameAlreadyExistsRuntimeException();
      } else if (state.equals(USER_NOT_FOUND)) {
        throw new UserNotFoundRuntimeException();
      } else if (state.equals(POST_NOT_FOUND)) {
        throw new PostNotFoundRuntimeException();
      }

      throw e;
    }
  }

  @Override
  public void delete(GroupId groupId) throws GroupNotFoundException {
    try {
      this.groupJpaRepository.deleteById(groupId.value());
    } catch (EmptyResultDataAccessException e) {
      throw new GroupNotFoundException();
    }
  }

  @Override
  public OptionalInt changeUnofficialPostNames(
      GroupId groupId, UserId userId, List<UnofficialPostNameChange> changes)
      throws GroupNotFoundException {
    if (changes.isEmpty()) {
      // Nothing that an admin editing the group would undo.
      return OptionalInt.empty();
    }
    // First, as it also locks the group until the transaction ends: changes of its post names wait
    // for each other. An admin editing the group meanwhile gets a stale edit instead of undoing
    // these.
    if (this.groupJpaRepository.increaseVersion(groupId.value(), Instant.now()) == 0) {
      throw new GroupNotFoundException();
    }
    // The memberships are locked as they are written, in the order of their posts' ids whatever
    // order the changes come in, like other rows that are locked several at a time.
    List<UnofficialPostNameChange> byPost =
        changes.stream()
            .sorted(
                Comparator.comparing((UnofficialPostNameChange change) -> change.postId().value()))
            .toList();
    for (UnofficialPostNameChange change : byPost) {
      int changed =
          this.membershipJpaRepository.updateUnofficialPostName(
              groupId.value(),
              change.postId().value(),
              userId.value(),
              change.from(),
              change.to().value());
      if (changed == 0) {
        throw this.membershipJpaRepository.isMember(
                groupId.value(), change.postId().value(), userId.value())
            ? new StaleDomainObjectException()
            : new PostNotFoundRuntimeException();
      }
    }
    // The group stays locked, so this is the version these changes gave it.
    return OptionalInt.of(
        this.groupJpaRepository
            .findVersion(groupId.value())
            .orElseThrow(GroupNotFoundException::new));
  }

  @Override
  public ImageChange setAvatarUri(
      GroupId groupId, Optional<ImageUri> avatarUri, Consumer<Group> mayChange)
      throws GroupNotFoundException {
    return setImageUri(groupId, true, avatarUri, mayChange);
  }

  @Override
  public ImageChange setBannerUri(
      GroupId groupId, Optional<ImageUri> bannerUri, Consumer<Group> mayChange)
      throws GroupNotFoundException {
    return setImageUri(groupId, false, bannerUri, mayChange);
  }

  /** Writes only the group's version and the one image, never its members. */
  private ImageChange setImageUri(
      GroupId groupId, boolean avatar, Optional<ImageUri> uri, Consumer<Group> mayChange)
      throws GroupNotFoundException {
    UUID id = groupId.value();
    // First, as it also locks the group until the transaction ends: changes of its images wait for
    // each other, and an admin editing the group meanwhile gets a stale edit instead of undoing
    // this.
    if (this.groupJpaRepository.increaseVersion(id, Instant.now()) == 0) {
      throw new GroupNotFoundException();
    }
    // Read once it is locked, so that it is the group as it is when the image is written: a member
    // whom an admin removed after they started has to wait for that removal, which locks the group
    // too, and is no longer a member here. Refused, the transaction rolls back the version too.
    mayChange.accept(
        this.groupJpaRepository
            .findById(id)
            .map(this.groupEntityConverter::toDomain)
            .orElseThrow(GroupNotFoundException::new));
    GroupImagesEntity images =
        this.groupImagesJpaRepository
            .findById(id)
            .orElseGet(() -> new GroupImagesEntity(this.groupJpaRepository.getReferenceById(id)));
    String replaced = avatar ? images.avatarUri : images.bannerUri;
    String value = uri.map(ImageUri::value).orElse(null);
    if (avatar) {
      images.avatarUri = value;
    } else {
      images.bannerUri = value;
    }
    images.increaseVersion(images.getVersion());
    this.groupImagesJpaRepository.save(images);
    // The group stays locked, so this is the version this change gave it.
    return new ImageChange(
        Optional.ofNullable(replaced).map(ImageUri::new),
        uri,
        this.groupJpaRepository.findVersion(id).orElseThrow(GroupNotFoundException::new));
  }

  @Override
  public List<Group> getAll() {
    return this.groupJpaRepository.findAll().stream()
        .map(this.groupEntityConverter::toDomain)
        .toList();
  }

  @Override
  public List<Group> getAllBySuperGroup(SuperGroupId superGroupId) {
    return this.groupJpaRepository.findAllBySuperGroupId(superGroupId.value()).stream()
        .map(this.groupEntityConverter::toDomain)
        .toList();
  }

  @Override
  public List<Group> getAllByPost(PostId postId) {
    return this.membershipJpaRepository.findAllById_Post_Id(postId.value()).stream()
        .map(membershipEntity -> membershipEntity.getId().getGroup())
        .map(this.groupEntityConverter::toDomain)
        .distinct()
        .toList();
  }

  @Override
  public List<Group> getAllByMember(UserId userId) {
    return this.groupJpaRepository.findAllByMember(userId.value()).stream()
        .map(this.groupEntityConverter::toDomain)
        .toList();
  }

  @Override
  public List<UserMembership> getAllByUser(UserId userId) {
    return this.membershipJpaRepository.findAllById_User_Id(userId.value()).stream()
        .map(membershipEntity ->
            new UserMembership(
                this.postEntityConverter.toDomain(membershipEntity.getId().getPost()),
                this.groupEntityConverter.toDomain(membershipEntity.getId().getGroup()),
                new UnofficialPostName(membershipEntity.getUnofficialPostName())))
        .toList();
  }

  @Override
  public Optional<Group> get(GroupId groupId) {
    return this.groupJpaRepository
        .findById(groupId.value())
        .map(this.groupEntityConverter::toDomain);
  }

  @Override
  public Optional<Group> get(Name name) {
    return this.groupJpaRepository
        .findByName(name.value())
        .map(this.groupEntityConverter::toDomain);
  }

  private GroupEntity toEntity(Group group) {
    // Locked before the version is checked, so that nothing can change the group between the check
    // and the write, which rewrites every membership: a member's new name for their post would
    // otherwise be undone unseen.
    MutableEntity.requireVersion(
        this.groupJpaRepository.lockVersion(group.id().value()), group.version());
    GroupEntity entity =
        this.groupJpaRepository.findById(group.id().value()).orElse(new GroupEntity());

    entity.increaseVersion(group.version());

    entity.id = group.id().getValue();
    entity.name = group.name().value();
    entity.prettyName = group.prettyName().value();
    entity.yearStart = group.years().map(y -> (short) y.start()).orElse(null);
    entity.yearEnd = group.years().map(GroupYears::end).map(Integer::shortValue).orElse(null);
    entity.superGroup = superGroupJpaRepository.getById(group.superGroup().id().value());

    if (entity.members == null) {
      entity.members = new ArrayList<>();
    }

    entity.members.clear();
    entity.members.addAll(
        group.groupMembers().stream()
            .map(groupMember ->
                new MembershipEntity(
                    new MembershipPK(
                        this.postJpaRepository.getById(groupMember.post().id().value()),
                        entity,
                        this.userJpaRepository.getById(groupMember.user().id().value())),
                    groupMember.unofficialPostName().value()))
            .toList());

    if (entity.groupImages == null) {
      entity.groupImages = new GroupImagesEntity();
    }

    entity.groupImages.group = entity;
    entity.groupImages.groupId = entity.id;
    entity.groupImages.avatarUri = group.avatarUri().map(ImageUri::value).orElse(null);
    entity.groupImages.bannerUri = group.bannerUri().map(ImageUri::value).orElse(null);

    return entity;
  }
}
