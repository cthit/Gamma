package it.chalmers.gamma.adapter.primary.rpc.groups;

import it.chalmers.gamma.adapter.primary.rpc.FieldErrors;
import it.chalmers.gamma.adapter.primary.rpc.RpcCode;
import it.chalmers.gamma.adapter.primary.rpc.RpcException;
import it.chalmers.gamma.adapter.primary.rpc.directory.SuperGroupTypes;
import it.chalmers.gamma.adapter.secondary.image.ImageFile;
import it.chalmers.gamma.app.common.StaleDomainObjectException;
import it.chalmers.gamma.app.directory.GroupCatalog;
import it.chalmers.gamma.app.directory.GroupRoster;
import it.chalmers.gamma.app.directory.RosterEntry;
import it.chalmers.gamma.app.directory.SuperGroupSummary;
import it.chalmers.gamma.app.directory.Yearbook;
import it.chalmers.gamma.app.group.GroupFacade;
import it.chalmers.gamma.app.group.domain.UnofficialPostName.UnofficialPostNameValidator;
import it.chalmers.gamma.app.image.ImageFacade;
import it.chalmers.gamma.app.image.domain.ImageService;
import it.chalmers.gamma.app.image.domain.ImageUri;
import it.chalmers.gamma.app.post.PostFacade;
import it.chalmers.gamma.app.supergroup.SuperGroupFacade;
import it.chalmers.gamma.app.validation.FailedValidation;
import it.chalmers.gamma.app.validation.StorableText;
import it.chalmers.gamma.rpc.v1.CreateGroupRequest;
import it.chalmers.gamma.rpc.v1.CreateGroupResponse;
import it.chalmers.gamma.rpc.v1.DeleteGroupRequest;
import it.chalmers.gamma.rpc.v1.DeleteGroupResponse;
import it.chalmers.gamma.rpc.v1.GetGroupFormOptionsRequest;
import it.chalmers.gamma.rpc.v1.GetGroupFormOptionsResponse;
import it.chalmers.gamma.rpc.v1.GetGroupRequest;
import it.chalmers.gamma.rpc.v1.GetGroupResponse;
import it.chalmers.gamma.rpc.v1.GetGroupsOverviewRequest;
import it.chalmers.gamma.rpc.v1.GetGroupsOverviewResponse;
import it.chalmers.gamma.rpc.v1.Group;
import it.chalmers.gamma.rpc.v1.GroupAdminDetails;
import it.chalmers.gamma.rpc.v1.GroupFields;
import it.chalmers.gamma.rpc.v1.GroupImageKind;
import it.chalmers.gamma.rpc.v1.GroupsServiceRpc;
import it.chalmers.gamma.rpc.v1.MyPostName;
import it.chalmers.gamma.rpc.v1.OverviewGroup;
import it.chalmers.gamma.rpc.v1.OverviewSuperGroup;
import it.chalmers.gamma.rpc.v1.OverviewType;
import it.chalmers.gamma.rpc.v1.PersonRef;
import it.chalmers.gamma.rpc.v1.PostRef;
import it.chalmers.gamma.rpc.v1.RemoveGroupImageRequest;
import it.chalmers.gamma.rpc.v1.RemoveGroupImageResponse;
import it.chalmers.gamma.rpc.v1.SetGroupImageRequest;
import it.chalmers.gamma.rpc.v1.SetGroupImageResponse;
import it.chalmers.gamma.rpc.v1.SuggestNextGroupRequest;
import it.chalmers.gamma.rpc.v1.SuggestNextGroupResponse;
import it.chalmers.gamma.rpc.v1.UpdateGroupRequest;
import it.chalmers.gamma.rpc.v1.UpdateGroupResponse;
import it.chalmers.gamma.rpc.v1.UpdateMyPostNamesRequest;
import it.chalmers.gamma.rpc.v1.UpdateMyPostNamesResponse;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.OptionalInt;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.util.unit.DataSize;

@Component
public class GroupsRpc implements GroupsServiceRpc {

  private static final String NOT_YOUR_POST = "You don't have that post in the group";

  static final String POST_NAME_CHANGED_MEANWHILE =
      "Someone else changed your unofficial post name since this page was loaded, so nothing was"
          + " saved. Reload the page to see it, then make your changes again.";

  private final GroupFacade groupFacade;
  private final GroupCatalog catalog;
  private final Yearbook yearbook;
  private final SuperGroupFacade superGroupFacade;
  private final PostFacade postFacade;
  private final ImageFacade imageFacade;
  private final DataSize maxImageSize;

  public GroupsRpc(
      Yearbook yearbook,
      GroupFacade groupFacade,
      GroupCatalog catalog,
      SuperGroupFacade superGroupFacade,
      PostFacade postFacade,
      ImageFacade imageFacade,
      @Value("${spring.servlet.multipart.max-file-size}") DataSize maxImageSize) {
    this.groupFacade = groupFacade;
    this.catalog = catalog;
    this.yearbook = yearbook;
    this.superGroupFacade = superGroupFacade;
    this.postFacade = postFacade;
    this.imageFacade = imageFacade;
    this.maxImageSize = maxImageSize;
  }

  @Override
  public GetGroupsOverviewResponse getGroupsOverview(GetGroupsOverviewRequest request) {
    Map<UUID, GroupRoster> newest =
        this.yearbook.current().stream()
            .collect(
                Collectors.toMap(
                    roster -> roster.group().superGroup().id(),
                    roster -> roster,
                    (a, b) -> SuperGroupTypes.NEWEST_LAST.compare(a, b) >= 0 ? a : b));

    GetGroupsOverviewResponse.Builder overview = GetGroupsOverviewResponse.newBuilder();
    this.yearbook.superGroups().stream()
        .sorted(
            Comparator.comparingInt(
                    (SuperGroupSummary superGroup) -> SuperGroupTypes.rank(superGroup.type()))
                .thenComparing(superGroup -> superGroup.prettyName().toLowerCase(Locale.ROOT)))
        .forEach(superGroup -> {
          OverviewSuperGroup.Builder card =
              OverviewSuperGroup.newBuilder()
                  .setId(superGroup.id().toString())
                  .setPrettyName(superGroup.prettyName())
                  .setType(superGroup.type());
          GroupRoster latest = newest.get(superGroup.id());
          if (latest != null) {
            card.setLatest(overviewGroup(latest));
          }
          overview.addSuperGroups(card);
        });

    this.superGroupFacade.getAllTypes().stream()
        .sorted(
            Comparator.comparingInt(SuperGroupTypes::rank)
                .thenComparing(type -> type.toLowerCase(Locale.ROOT)))
        .forEach(type ->
            overview.addTypes(
                OverviewType.newBuilder().setType(type).setLabel(SuperGroupTypes.label(type))));
    return overview.build();
  }

  private static OverviewGroup overviewGroup(GroupRoster roster) {
    var group = roster.group();
    OverviewGroup.Builder builder =
        OverviewGroup.newBuilder()
            .setId(group.id().toString())
            .setAvatarVersion(group.avatarVersion())
            .setBannerVersion(group.bannerVersion());
    Map<UUID, String> people = new LinkedHashMap<>();
    roster.members().stream()
        .sorted(Comparator.comparingInt(member -> member.post().order()))
        .forEach(member -> people.putIfAbsent(member.user().id(), member.user().nick()));
    people.forEach(
        (id, nick) -> builder.addPeople(PersonRef.newBuilder().setId(id.toString()).setNick(nick)));
    return builder.build();
  }

  @Override
  public GetGroupResponse getGroup(GetGroupRequest request) {
    GroupRoster roster =
        GroupsSupport.parseId(request.getId())
            .flatMap(this.yearbook::group)
            .orElseThrow(() -> RpcException.notFound("Group not found"));

    var group = roster.group();
    GetGroupResponse.Builder response = GetGroupResponse.newBuilder().setGroup(group(roster));

    UUID me = GroupsSupport.signedInUserId();
    boolean admin = GroupsSupport.isAdmin();
    boolean member = false;
    for (RosterEntry groupMember : roster.members()) {
      if (groupMember.user().id().equals(me)) {
        member = true;
        response.addMyPosts(GroupsSupport.member(groupMember));
      }
    }
    response.setCanEditImages(admin || member);

    if (admin) {
      GroupAdminDetails.Builder details =
          GroupAdminDetails.newBuilder()
              .setVersion(group.version())
              .setName(group.name())
              .setBaseName(group.baseName())
              .setYearKind(GroupForm.kindOf(group.yearStart(), group.yearEnd()));
      if (group.yearStart() != null) {
        details.setYearStart(group.yearStart());
      }
      response.setAdmin(details);
    }
    return response.build();
  }

  private static Group group(GroupRoster roster) {
    var group = roster.group();
    return Group.newBuilder()
        .setId(group.id().toString())
        .setPrettyName(group.prettyName())
        .setYearsOrName(group.yearsOrName())
        .setSuperGroup(GroupsSupport.superGroupRef(group.superGroup()))
        .addAllMembers(roster.members().stream().map(GroupsSupport::member).toList())
        .setAvatarVersion(group.avatarVersion())
        .setBannerVersion(group.bannerVersion())
        .setHasAvatar(!group.avatarVersion().equals(ImageUri.defaultGroupAvatar().version()))
        .setHasBanner(!group.bannerVersion().equals(ImageUri.defaultGroupBanner().version()))
        .setVersion(group.version())
        .build();
  }

  @Override
  public GetGroupFormOptionsResponse getGroupFormOptions(GetGroupFormOptionsRequest request) {
    GroupsSupport.requireAdmin();
    GetGroupFormOptionsResponse.Builder options = GetGroupFormOptionsResponse.newBuilder();
    this.yearbook.superGroups().stream()
        .sorted(
            Comparator.comparing(superGroup -> superGroup.prettyName().toLowerCase(Locale.ROOT)))
        .forEach(superGroup -> options.addSuperGroups(GroupsSupport.superGroupRef(superGroup)));
    this.postFacade.getAll().stream()
        .sorted(Comparator.comparing(post -> post.enName().toLowerCase(Locale.ROOT)))
        .forEach(post ->
            options.addPosts(
                PostRef.newBuilder().setId(post.id().toString()).setEnName(post.enName())));
    return options.build();
  }

  @Override
  public SuggestNextGroupResponse suggestNextGroup(SuggestNextGroupRequest request) {
    UUID superGroupId =
        GroupsSupport.parseId(request.getSuperGroupId())
            .orElseThrow(() -> RpcException.notFound("Super group not found"));
    SuggestNextGroupResponse.Builder response =
        SuggestNextGroupResponse.newBuilder().setYearKind(GroupForm.kindOf(null, null));
    catalog
        .suggestNext(superGroupId)
        .ifPresent(next -> {
          response
              .setName(next.name() == null ? "" : next.name())
              .setPrettyName(next.prettyName())
              .setYearKind(GroupForm.kindOf(next.yearStart(), next.yearEnd()));
          if (next.yearStart() != null) {
            response.setYearStart(next.yearStart());
          }
        });
    return response.build();
  }

  @Override
  public CreateGroupResponse createGroup(CreateGroupRequest request) {
    GroupsSupport.requireAdmin();
    GroupForm form = checked(null, request.getGroup());

    UUID id;
    try {
      id =
          this.groupFacade.createWithMembers(
              new GroupFacade.NewGroup(
                  form.name(),
                  form.prettyName(),
                  form.startYear(),
                  form.endYear(),
                  form.superGroupId()),
              form.members());
    } catch (GroupFacade.SuperGroupNotFoundRuntimeException e) {
      throw RpcException.invalidField("superGroupId", "Choose a super group");
    } catch (GroupFacade.UserNotFoundRuntimeException
        | GroupFacade.PostNotFoundRuntimeException e) {
      throw RpcException.failedPrecondition(
          "A member or post no longer exists. Reload the page and try again.");
    }
    return CreateGroupResponse.newBuilder().setId(id.toString()).build();
  }

  /** The form, once its fields are valid and its name is not another group's. */
  private GroupForm checked(UUID id, GroupFields fields) {
    GroupForm form = GroupForm.of(fields);
    if (form.errors().isEmpty() && catalog.nameTaken(id, form.name())) {
      form.errors().add("name", "Group with name already exists");
    }
    form.errors().throwIfAny();
    return form;
  }

  @Override
  public UpdateGroupResponse updateGroup(UpdateGroupRequest request) {
    GroupsSupport.requireAdmin();
    UUID id =
        GroupsSupport.parseId(request.getId())
            .orElseThrow(() -> RpcException.notFound("Group not found"));
    GroupForm form = checked(id, request.getGroup());

    try {
      this.groupFacade.updateWithMembers(
          new GroupFacade.UpdateGroup(
              id,
              request.getVersion(),
              form.name(),
              form.prettyName(),
              form.startYear(),
              form.endYear(),
              form.superGroupId()),
          form.members());
    } catch (GroupFacade.GroupNotFoundRuntimeException e) {
      throw RpcException.notFound("Group not found");
    } catch (GroupFacade.SuperGroupNotFoundRuntimeException e) {
      throw RpcException.invalidField("superGroupId", "Choose a super group");
    } catch (GroupFacade.UserNotFoundRuntimeException
        | GroupFacade.PostNotFoundRuntimeException e) {
      throw RpcException.failedPrecondition(
          "A member or post no longer exists. Reload the page and try again.");
    }
    return UpdateGroupResponse.getDefaultInstance();
  }

  @Override
  public DeleteGroupResponse deleteGroup(DeleteGroupRequest request) {
    GroupsSupport.requireAdmin();
    UUID id =
        GroupsSupport.parseId(request.getId())
            .orElseThrow(() -> RpcException.notFound("Group not found"));
    try {
      this.groupFacade.delete(id);
    } catch (GroupFacade.GroupNotFoundRuntimeException e) {
      throw RpcException.notFound("Group not found");
    }
    return DeleteGroupResponse.getDefaultInstance();
  }

  @Override
  public UpdateMyPostNamesResponse updateMyPostNames(UpdateMyPostNamesRequest request) {
    UUID groupId =
        GroupsSupport.parseId(request.getGroupId())
            .orElseThrow(() -> RpcException.notFound("Group not found"));
    UUID me = GroupsSupport.signedInUserId();
    if (me == null) {
      throw RpcException.permissionDenied("You are not authorized to view this page.");
    }

    // Every post and name is checked before any is saved, and the facade saves them all or none.
    FieldErrors errors = new FieldErrors();
    List<GroupFacade.UnofficialPostNameChange> changes = new ArrayList<>();
    Set<UUID> postIds = new HashSet<>();
    boolean changedMeanwhile = false;
    for (int i = 0; i < request.getPostsCount(); i++) {
      MyPostName post = request.getPosts(i);
      UUID postId =
          GroupsSupport.parseId(post.getPostId())
              .orElseThrow(() -> RpcException.notFound(NOT_YOUR_POST));
      if (!postIds.add(postId)) {
        throw new RpcException(RpcCode.INVALID_ARGUMENT, "Each post can only be named once.");
      }
      String name = GroupsSupport.trimToNull(post.getUnofficialPostName());
      errors.check("posts[" + i + "].unofficialPostName", new UnofficialPostNameValidator(), name);
      // Every saved name is a valid one, so a name that isn't was never loaded: no saved name can
      // still be it. It is never compared with the saved names, so whatever it is never reaches
      // the database.
      //
      // Text that PostgreSQL can't store, such as a NUL character, is checked first, by the
      // dispatcher, for every request (RpcDispatcher.isStorable): such a request is refused as
      // invalid_argument before it gets here. The check of it here is kept so that this method
      // never compares such a name with the saved ones whoever calls it, such as a test.
      String loaded = post.getLoadedUnofficialPostName();
      if (!loaded.isEmpty()
          && (!StorableText.isStorable(loaded)
              || new UnofficialPostNameValidator().validate(loaded) instanceof FailedValidation)) {
        changedMeanwhile = true;
      }
      changes.add(new GroupFacade.UnofficialPostNameChange(postId, loaded, name));
    }
    errors.throwIfAny();
    if (changedMeanwhile) {
      throw RpcException.aborted(POST_NAME_CHANGED_MEANWHILE);
    }

    OptionalInt groupVersion;
    try {
      // The facade only lets you change your own posts (or admins anyone's), and only these
      // memberships are written.
      groupVersion = this.groupFacade.changeUnofficialPostNames(groupId, me, changes);
    } catch (GroupFacade.GroupNotFoundRuntimeException e) {
      throw RpcException.notFound("Group not found");
    } catch (GroupFacade.PostNotFoundRuntimeException e) {
      throw RpcException.notFound(NOT_YOUR_POST);
    } catch (StaleDomainObjectException e) {
      throw RpcException.aborted(POST_NAME_CHANGED_MEANWHILE);
    }
    UpdateMyPostNamesResponse.Builder response =
        UpdateMyPostNamesResponse.newBuilder()
            .addAllUnofficialPostNames(
                changes.stream().map(change -> change.to() == null ? "" : change.to()).toList());
    groupVersion.ifPresent(response::setGroupVersion);
    return response.build();
  }

  @Override
  public SetGroupImageResponse setGroupImage(SetGroupImageRequest request) {
    UUID groupId = existingGroup(request.getGroupId());
    boolean avatar = isAvatar(request.getKind());
    String failed =
        "Failed to upload "
            + (avatar ? "avatar" : "banner")
            + ". Is it a JPG, GIF or PNG of at most "
            + GroupsSupport.sizeText(this.maxImageSize)
            + "?";

    if (request.getImage().size() > this.maxImageSize.toBytes()) {
      throw new RpcException(
          RpcCode.RESOURCE_EXHAUSTED,
          "The file is too large. It must be at most "
              + GroupsSupport.sizeText(this.maxImageSize)
              + ".");
    }
    ImageFile image = new ImageFile(request.getImage().toByteArray());
    if (image.type().isEmpty()) {
      throw new RpcException(RpcCode.INVALID_ARGUMENT, failed);
    }

    ImageFacade.GroupImageChange change;
    try {
      change =
          avatar
              ? this.imageFacade.setGroupAvatar(groupId, image)
              : this.imageFacade.setGroupBanner(groupId, image);
    } catch (ImageService.ImageCouldNotBeSavedException e) {
      throw new RpcException(RpcCode.INVALID_ARGUMENT, failed);
    } catch (ImageFacade.GroupNotFoundRuntimeException e) {
      throw RpcException.notFound("Group not found");
    }
    // Both as the change left the group, never read again: another change may have come since.
    return SetGroupImageResponse.newBuilder()
        .setVersion(change.imageVersion())
        .setGroupVersion(change.groupVersion().orElseThrow())
        .build();
  }

  @Override
  public RemoveGroupImageResponse removeGroupImage(RemoveGroupImageRequest request) {
    UUID groupId = existingGroup(request.getGroupId());
    boolean avatar = isAvatar(request.getKind());
    // The facade checks that you are an admin or a member first, also when the group has no image
    // of its own to remove.
    ImageFacade.GroupImageChange change;
    try {
      change =
          avatar
              ? this.imageFacade.removeGroupAvatar(groupId)
              : this.imageFacade.removeGroupBanner(groupId);
    } catch (ImageFacade.GroupNotFoundRuntimeException e) {
      throw RpcException.notFound("Group not found");
    }
    RemoveGroupImageResponse.Builder response =
        RemoveGroupImageResponse.newBuilder().setVersion(change.imageVersion());
    change.groupVersion().ifPresent(response::setGroupVersion);
    return response.build();
  }

  private UUID existingGroup(String id) {
    UUID groupId =
        GroupsSupport.parseId(id).orElseThrow(() -> RpcException.notFound("Group not found"));
    if (!catalog.exists(groupId)) {
      throw RpcException.notFound("Group not found");
    }
    return groupId;
  }

  private static boolean isAvatar(GroupImageKind kind) {
    return switch (kind) {
      case GROUP_IMAGE_KIND_AVATAR -> true;
      case GROUP_IMAGE_KIND_BANNER -> false;
      default -> throw RpcException.invalidField("kind", "Choose the avatar or the banner");
    };
  }
}
