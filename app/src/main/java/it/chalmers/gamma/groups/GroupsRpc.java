package it.chalmers.gamma.groups;

import it.chalmers.gamma.access.Caller;
import it.chalmers.gamma.images.ImageStore;
import it.chalmers.gamma.images.ImageType;
import it.chalmers.gamma.images.ImageUri;
import it.chalmers.gamma.platform.FieldErrors;
import it.chalmers.gamma.platform.Id;
import it.chalmers.gamma.platform.Refusal;
import it.chalmers.gamma.platform.rpc.Allow;
import it.chalmers.gamma.platform.rpc.RpcCode;
import it.chalmers.gamma.platform.rpc.RpcException;
import it.chalmers.gamma.platform.rpc.Who;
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
import it.chalmers.gamma.rpc.v1.GroupImageKind;
import it.chalmers.gamma.rpc.v1.GroupMember;
import it.chalmers.gamma.rpc.v1.GroupsServiceRpc;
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
import it.chalmers.gamma.rpc.v1.YearKind;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

@Component
public class GroupsRpc implements GroupsServiceRpc {

  private final Groups groups;
  private final GroupImages groupImages;
  private final GroupCatalog catalog;
  private final Yearbook yearbook;
  private final SuperGroupTypeList superGroupTypes;
  private final Posts posts;
  private final ImageStore images;

  GroupsRpc(
      Groups groups,
      GroupImages groupImages,
      GroupCatalog catalog,
      Yearbook yearbook,
      SuperGroupTypeList superGroupTypes,
      Posts posts,
      ImageStore images) {
    this.groups = groups;
    this.groupImages = groupImages;
    this.catalog = catalog;
    this.yearbook = yearbook;
    this.superGroupTypes = superGroupTypes;
    this.posts = posts;
    this.images = images;
  }

  @Override
  @Allow(Who.MEMBER)
  public GetGroupsOverviewResponse getGroupsOverview(GetGroupsOverviewRequest request) {
    Map<UUID, GroupRoster> newest =
        this.yearbook.current().stream()
            .collect(
                Collectors.toMap(
                    roster -> roster.group().superGroup().id(),
                    roster -> roster,
                    (a, b) -> SuperGroupTypes.NEWEST_LAST.compare(a, b) >= 0 ? a : b));

    var overview = GetGroupsOverviewResponse.newBuilder();
    this.yearbook.superGroups().stream()
        .sorted(
            Comparator.comparingInt(
                    (SuperGroupSummary superGroup) -> SuperGroupTypes.rank(superGroup.type()))
                .thenComparing(superGroup -> superGroup.prettyName().toLowerCase(Locale.ROOT)))
        .forEach(superGroup -> {
          var card =
              OverviewSuperGroup.newBuilder()
                  .setId(superGroup.id().toString())
                  .setPrettyName(superGroup.prettyName())
                  .setType(superGroup.type());
          var latest = newest.get(superGroup.id());
          if (latest != null) card.setLatest(overviewGroup(latest));
          overview.addSuperGroups(card);
        });
    this.superGroupTypes.list().stream()
        .sorted(Comparator.comparingInt(SuperGroupTypes::rank))
        .forEach(type ->
            overview.addTypes(
                OverviewType.newBuilder().setType(type).setLabel(SuperGroupTypes.label(type))));
    return overview.build();
  }

  private static OverviewGroup overviewGroup(GroupRoster roster) {
    var group = roster.group();
    var overview =
        OverviewGroup.newBuilder()
            .setId(group.id().toString())
            .setAvatarVersion(group.avatarVersion())
            .setBannerVersion(group.bannerVersion());
    // Someone with several posts is shown once, at the first of them.
    var nicks = new LinkedHashMap<UUID, String>();
    roster.members().stream()
        .sorted(Comparator.comparingInt(member -> member.post().order()))
        .forEach(member -> nicks.putIfAbsent(member.user().id(), member.user().nick()));
    nicks.forEach((id, nick) ->
        overview.addPeople(PersonRef.newBuilder().setId(id.toString()).setNick(nick)));
    return overview.build();
  }

  @Override
  @Allow(Who.MEMBER)
  public GetGroupResponse getGroup(GetGroupRequest request) {
    var roster =
        this.yearbook.group(Groups.id(request.getId()).value()).orElseThrow(Groups::notFound);
    var group = roster.group();
    var myPosts =
        roster.members().stream()
            .filter(member -> member.user().id().equals(Caller.me().value()))
            .map(GroupsRpc::member)
            .toList();
    var response =
        GetGroupResponse.newBuilder()
            .setGroup(group(roster))
            .addAllMyPosts(myPosts)
            .setCanEditImages(Caller.isAdmin() || !myPosts.isEmpty());
    if (Caller.isAdmin()) {
      var details =
          GroupAdminDetails.newBuilder()
              .setVersion(group.version())
              .setName(group.name())
              .setBaseName(group.baseName())
              .setYearKind(GroupForm.yearKind(group.yearStart(), group.yearEnd()));
      if (group.yearStart() != null) details.setYearStart(group.yearStart());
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
        .setSuperGroup(SuperGroupsRpc.ref(group.superGroup()))
        .addAllMembers(roster.members().stream().map(GroupsRpc::member).toList())
        .setAvatarVersion(group.avatarVersion())
        .setBannerVersion(group.bannerVersion())
        .setHasAvatar(!group.avatarVersion().equals(ImageUri.DEFAULT_GROUP_AVATAR.version()))
        .setHasBanner(!group.bannerVersion().equals(ImageUri.DEFAULT_GROUP_BANNER.version()))
        .setVersion(group.version())
        .build();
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
        .setUnofficialPostName(
            member.unofficialPostName() == null ? "" : member.unofficialPostName())
        .build();
  }

  @Override
  @Allow(Who.ADMIN)
  public GetGroupFormOptionsResponse getGroupFormOptions(GetGroupFormOptionsRequest request) {
    var options = GetGroupFormOptionsResponse.newBuilder();
    this.yearbook.superGroups().stream()
        .sorted(
            Comparator.comparing(superGroup -> superGroup.prettyName().toLowerCase(Locale.ROOT)))
        .forEach(superGroup -> options.addSuperGroups(SuperGroupsRpc.ref(superGroup)));
    this.posts.list().stream()
        .sorted(Comparator.comparing(post -> post.enName().toLowerCase(Locale.ROOT)))
        .forEach(post ->
            options.addPosts(
                PostRef.newBuilder().setId(post.id().toString()).setEnName(post.enName())));
    return options.build();
  }

  @Override
  @Allow(Who.ADMIN)
  public SuggestNextGroupResponse suggestNextGroup(SuggestNextGroupRequest request) {
    var superGroup = SuperGroups.id(request.getSuperGroupId());
    var suggestion = this.catalog.suggestNext(superGroup.value());
    if (suggestion.isEmpty()) {
      return SuggestNextGroupResponse.newBuilder().setYearKind(YearKind.YEAR_KIND_NONE).build();
    }
    var next = suggestion.get();
    var response =
        SuggestNextGroupResponse.newBuilder()
            .setName(next.name() == null ? "" : next.name())
            .setPrettyName(next.prettyName())
            .setYearKind(GroupForm.yearKind(next.yearStart(), next.yearEnd()));
    if (next.yearStart() != null) response.setYearStart(next.yearStart());
    return response.build();
  }

  @Override
  @Allow(Who.ADMIN)
  public CreateGroupResponse createGroup(CreateGroupRequest request) {
    var id = GroupId.generate();
    this.groups.create(id, GroupForm.read(request.getGroup()));
    return CreateGroupResponse.newBuilder().setId(id.value().toString()).build();
  }

  @Override
  @Allow(Who.ADMIN)
  public UpdateGroupResponse updateGroup(UpdateGroupRequest request) {
    this.groups.change(
        Groups.id(request.getId()), request.getVersion(), GroupForm.read(request.getGroup()));
    return UpdateGroupResponse.getDefaultInstance();
  }

  @Override
  @Allow(Who.ADMIN)
  public DeleteGroupResponse deleteGroup(DeleteGroupRequest request) {
    this.groups.delete(Groups.id(request.getId()));
    return DeleteGroupResponse.getDefaultInstance();
  }

  @Override
  @Allow(Who.MEMBER)
  public UpdateMyPostNamesResponse updateMyPostNames(UpdateMyPostNamesRequest request) {
    var group = Groups.id(request.getGroupId());
    var errors = new FieldErrors();
    var names = new ArrayList<Groups.PostName>();
    var posts = new HashSet<PostId>();
    for (int i = 0; i < request.getPostsCount(); i++) {
      var form = request.getPosts(i);
      var post = new PostId(Id.parse(form.getPostId(), Groups::notYourPost));
      if (!posts.add(post)) {
        throw new RpcException(RpcCode.INVALID_ARGUMENT, "Each post can only be named once.");
      }
      String wanted = form.getUnofficialPostName().strip();
      errors.check("posts[" + i + "].unofficialPostName", Groups.UNOFFICIAL_POST_NAME, wanted);
      names.add(new Groups.PostName(post, form.getLoadedUnofficialPostName(), wanted));
    }
    errors.throwIfAny();

    var groupVersion = this.groups.nameMyPosts(group, names);
    var response =
        UpdateMyPostNamesResponse.newBuilder()
            .addAllUnofficialPostNames(names.stream().map(Groups.PostName::wanted).toList());
    groupVersion.ifPresent(response::setGroupVersion);
    return response.build();
  }

  @Override
  @Allow(Who.MEMBER)
  public SetGroupImageResponse setGroupImage(SetGroupImageRequest request) {
    var group = this.groups.existing(request.getGroupId());
    var kind = kind(request.getKind());
    var file = request.getImage().toByteArray();
    if (file.length > this.images.maxSize().toBytes()) {
      throw new RpcException(
          RpcCode.RESOURCE_EXHAUSTED,
          "The file is too large. It must be at most " + maxImageSize() + ".");
    }
    if (ImageType.of(file).isEmpty()) throw uploadFailed(kind);
    try {
      var changed = this.groupImages.set(group, kind, file);
      return SetGroupImageResponse.newBuilder()
          .setVersion(changed.imageVersion())
          .setGroupVersion(changed.groupVersion().orElseThrow())
          .build();
    } catch (ImageStore.NotSaved e) {
      throw uploadFailed(kind);
    }
  }

  private RpcException uploadFailed(GroupImages.Kind kind) {
    return new RpcException(
        RpcCode.INVALID_ARGUMENT,
        "Failed to upload "
            + (kind == GroupImages.Kind.AVATAR ? "avatar" : "banner")
            + ". Is it a JPG, GIF or PNG of at most "
            + maxImageSize()
            + "?");
  }

  private String maxImageSize() {
    return this.images.maxSize().toMegabytes() + "MB";
  }

  @Override
  @Allow(Who.MEMBER)
  public RemoveGroupImageResponse removeGroupImage(RemoveGroupImageRequest request) {
    var group = this.groups.existing(request.getGroupId());
    var changed = this.groupImages.remove(group, kind(request.getKind()));
    var response = RemoveGroupImageResponse.newBuilder().setVersion(changed.imageVersion());
    changed.groupVersion().ifPresent(response::setGroupVersion);
    return response.build();
  }

  private static GroupImages.Kind kind(GroupImageKind kind) {
    return switch (kind) {
      case GROUP_IMAGE_KIND_AVATAR -> GroupImages.Kind.AVATAR;
      case GROUP_IMAGE_KIND_BANNER -> GroupImages.Kind.BANNER;
      default -> throw Refusal.field("kind", "Choose the avatar or the banner");
    };
  }
}
