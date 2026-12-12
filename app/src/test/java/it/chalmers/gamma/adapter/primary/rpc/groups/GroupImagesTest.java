package it.chalmers.gamma.adapter.primary.rpc.groups;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.google.protobuf.ByteString;
import it.chalmers.gamma.app.authentication.AccessGuard;
import it.chalmers.gamma.app.common.PrettyName;
import it.chalmers.gamma.app.common.Text;
import it.chalmers.gamma.app.directory.GroupRoster;
import it.chalmers.gamma.app.directory.GroupSummary;
import it.chalmers.gamma.app.directory.Yearbook;
import it.chalmers.gamma.app.group.GroupFacade;
import it.chalmers.gamma.app.group.domain.Group;
import it.chalmers.gamma.app.group.domain.GroupId;
import it.chalmers.gamma.app.group.domain.GroupMember;
import it.chalmers.gamma.app.group.domain.GroupRepository;
import it.chalmers.gamma.app.group.domain.UnofficialPostName;
import it.chalmers.gamma.app.image.ImageFacade;
import it.chalmers.gamma.app.image.domain.ImageService;
import it.chalmers.gamma.app.image.domain.ImageUri;
import it.chalmers.gamma.app.post.domain.EmailPrefix;
import it.chalmers.gamma.app.post.domain.Order;
import it.chalmers.gamma.app.post.domain.Post;
import it.chalmers.gamma.app.post.domain.PostId;
import it.chalmers.gamma.app.supergroup.domain.SuperGroup;
import it.chalmers.gamma.app.supergroup.domain.SuperGroupId;
import it.chalmers.gamma.app.supergroup.domain.SuperGroupType;
import it.chalmers.gamma.app.user.domain.AcceptanceYear;
import it.chalmers.gamma.app.user.domain.Cid;
import it.chalmers.gamma.app.user.domain.FirstName;
import it.chalmers.gamma.app.user.domain.GammaUser;
import it.chalmers.gamma.app.user.domain.LastName;
import it.chalmers.gamma.app.user.domain.Name;
import it.chalmers.gamma.app.user.domain.Nick;
import it.chalmers.gamma.app.user.domain.UserId;
import it.chalmers.gamma.rpc.v1.GroupImageKind;
import it.chalmers.gamma.rpc.v1.RemoveGroupImageRequest;
import it.chalmers.gamma.rpc.v1.SetGroupImageRequest;
import it.chalmers.gamma.security.authentication.AuthenticationExtractor;
import it.chalmers.gamma.security.authentication.UserAuthentication;
import java.lang.reflect.Proxy;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.util.unit.DataSize;

/**
 * Admins and a group's members change its avatar and banner. Only the image is written: the group
 * as a member sees it leaves out the members they may not see, such as locked users, and saving it
 * whole would remove them.
 */
class GroupImagesTest {

  /** A 1x1 PNG. */
  private static final byte[] PNG =
      Base64.getDecoder()
          .decode(
              "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mNkYAAAAAYAAjCB0C8AAAAASUVORK5CYII=");

  private final GammaUser me = user("jhalpert");
  private final UUID groupId = UUID.randomUUID();
  private final List<String> written = new ArrayList<>();

  /** The group as the signed in user sees it. */
  private Group group;

  /** The group as it is once it is locked to write an image: the same, unless changed meanwhile. */
  private Group locked;

  @BeforeEach
  void signIn() {
    SecurityContextHolder.getContext()
        .setAuthentication(
            UsernamePasswordAuthenticationToken.authenticated(
                new UserAuthentication(this.me, false), null, List.of()));
  }

  @AfterEach
  void signOut() {
    SecurityContextHolder.clearContext();
  }

  @Test
  void aMemberChangingTheImagesWritesOnlyTheImages() {
    // A locked member isn't among the members that the signed in member sees.
    this.group = group(List.of(member(this.me)), Optional.of(new ImageUri("banner.png")));

    for (GroupImageKind kind :
        List.of(GroupImageKind.GROUP_IMAGE_KIND_AVATAR, GroupImageKind.GROUP_IMAGE_KIND_BANNER)) {
      rpc()
          .setGroupImage(
              SetGroupImageRequest.newBuilder()
                  .setGroupId(this.groupId.toString())
                  .setKind(kind)
                  .setImage(ByteString.copyFrom(PNG))
                  .build());
    }
    rpc().removeGroupImage(remove(GroupImageKind.GROUP_IMAGE_KIND_BANNER));

    assertEquals(List.of("avatar new.png", "banner new.png", "banner none"), this.written);
  }

  @Test
  void changingAnImageAnswersWithTheGroupsNewVersion() {
    this.group = group(List.of(member(this.me)), Optional.of(new ImageUri("banner.png")));

    assertEquals(
        4,
        rpc()
            .setGroupImage(
                SetGroupImageRequest.newBuilder()
                    .setGroupId(this.groupId.toString())
                    .setKind(GroupImageKind.GROUP_IMAGE_KIND_AVATAR)
                    .setImage(ByteString.copyFrom(PNG))
                    .build())
            .getGroupVersion());
    assertEquals(
        4,
        rpc().removeGroupImage(remove(GroupImageKind.GROUP_IMAGE_KIND_BANNER)).getGroupVersion());
    // Nothing changed, so there is no new version.
    this.group = group(List.of(member(this.me)), Optional.empty());
    assertFalse(
        rpc().removeGroupImage(remove(GroupImageKind.GROUP_IMAGE_KIND_BANNER)).hasGroupVersion());
  }

  /**
   * The image a change answers with is the one the change wrote, with the version it gave the
   * group: the group read again after the change may have been changed again meanwhile, here back
   * to its old images, or deleted.
   */
  @Test
  void changingAnImageAnswersWithTheImageItWrote() {
    this.group = group(List.of(member(this.me)), Optional.of(new ImageUri("banner.png")));

    for (GroupImageKind kind :
        List.of(GroupImageKind.GROUP_IMAGE_KIND_AVATAR, GroupImageKind.GROUP_IMAGE_KIND_BANNER)) {
      assertEquals(
          new ImageUri("new.png").version(),
          rpc()
              .setGroupImage(
                  SetGroupImageRequest.newBuilder()
                      .setGroupId(this.groupId.toString())
                      .setKind(kind)
                      .setImage(ByteString.copyFrom(PNG))
                      .build())
              .getVersion());
    }
    assertEquals(
        ImageUri.defaultGroupBanner().version(),
        rpc().removeGroupImage(remove(GroupImageKind.GROUP_IMAGE_KIND_BANNER)).getVersion());
    // Nothing to remove: the default image, as read to find that out.
    this.group = group(List.of(member(this.me)), Optional.empty());
    assertEquals(
        ImageUri.defaultGroupAvatar().version(),
        rpc().removeGroupImage(remove(GroupImageKind.GROUP_IMAGE_KIND_AVATAR)).getVersion());
  }

  /**
   * A member who starts uploading while an admin removes them from the group is refused once the
   * group is locked to write the image: they are no longer a member then. Nothing is written, and
   * the image they uploaded is deleted again.
   */
  @Test
  void aMemberRemovedWhileUploadingIsRefusedAndTheirImageDeleted() {
    this.group = group(List.of(member(this.me)), Optional.of(new ImageUri("banner.png")));
    this.locked = group(List.of(member(user("pbeesly"))), Optional.of(new ImageUri("banner.png")));

    for (GroupImageKind kind :
        List.of(GroupImageKind.GROUP_IMAGE_KIND_AVATAR, GroupImageKind.GROUP_IMAGE_KIND_BANNER)) {
      assertThrows(
          AccessGuard.AccessDeniedException.class,
          () ->
              rpc()
                  .setGroupImage(
                      SetGroupImageRequest.newBuilder()
                          .setGroupId(this.groupId.toString())
                          .setKind(kind)
                          .setImage(ByteString.copyFrom(PNG))
                          .build()));
    }

    assertEquals(List.of("removed new.png", "removed new.png"), this.written);
  }

  /** The same goes for removing an image: the banner stays. */
  @Test
  void aMemberRemovedWhileRemovingAnImageIsRefused() {
    this.group = group(List.of(member(this.me)), Optional.of(new ImageUri("banner.png")));
    this.locked = group(List.of(member(user("pbeesly"))), Optional.of(new ImageUri("banner.png")));

    assertThrows(
        AccessGuard.AccessDeniedException.class,
        () -> rpc().removeGroupImage(remove(GroupImageKind.GROUP_IMAGE_KIND_BANNER)));

    assertEquals(List.of(), this.written);
  }

  /**
   * Whether you may change a group's images is checked first, also when it has no image of its own
   * that you could remove: someone who isn't a member is told no either way.
   */
  @Test
  void someoneWhoIsNotAMemberCanNotRemoveAnImageTheGroupDoesNotHave() {
    this.group = group(List.of(member(user("pbeesly"))), Optional.empty());

    for (GroupImageKind kind :
        List.of(GroupImageKind.GROUP_IMAGE_KIND_AVATAR, GroupImageKind.GROUP_IMAGE_KIND_BANNER)) {
      assertThrows(
          AccessGuard.AccessDeniedException.class, () -> rpc().removeGroupImage(remove(kind)));
    }
    assertEquals(List.of(), this.written);
  }

  @Test
  void aMemberRemovingAnImageTheGroupDoesNotHaveChangesNothing() {
    this.group = group(List.of(member(this.me)), Optional.empty());

    rpc().removeGroupImage(remove(GroupImageKind.GROUP_IMAGE_KIND_BANNER));

    // Not even the group's version, which would make an admin's edit of it stale.
    assertEquals(List.of(), this.written);
  }

  private RemoveGroupImageRequest remove(GroupImageKind kind) {
    return RemoveGroupImageRequest.newBuilder()
        .setGroupId(this.groupId.toString())
        .setKind(kind)
        .build();
  }

  private GroupsRpc rpc() {
    GroupRepository groups =
        proxy(
            GroupRepository.class,
            (name, args) ->
                switch (name) {
                  case "get" -> Optional.of(this.group);
                  case "setAvatarUri", "setBannerUri" -> {
                    @SuppressWarnings("unchecked")
                    Optional<ImageUri> uri = (Optional<ImageUri>) args[1];
                    @SuppressWarnings("unchecked")
                    Consumer<Group> mayChange = (Consumer<Group>) args[2];
                    // As the repository does: checked with the group locked, before any write.
                    mayChange.accept(this.locked == null ? this.group : this.locked);
                    this.written.add(
                        (name.equals("setAvatarUri") ? "avatar " : "banner ")
                            + uri.map(ImageUri::value).orElse("none"));
                    yield new GroupRepository.ImageChange(
                        name.equals("setAvatarUri")
                            ? this.group.avatarUri()
                            : this.group.bannerUri(),
                        uri,
                        this.group.version() + 1);
                  }
                  default -> throw new AssertionError("Must not " + name + " the group");
                });
    ImageService images =
        proxy(
            ImageService.class,
            (name, args) ->
                switch (name) {
                  case "saveImage" -> new ImageUri("new.png");
                  case "removeImage" -> {
                    this.written.add("removed " + ((ImageUri) args[0]).value());
                    yield null;
                  }
                  default -> throw new AssertionError(name);
                });
    GroupFacade groupFacade =
        new GroupFacade(
            new AccessGuard(new AuthenticationExtractor(), null), groups, null, null, null) {
          @Override
          public Optional<GroupSummary> get(UUID id) {
            return Optional.of(new GroupSummary(GroupImagesTest.this.group));
          }
        };
    Yearbook yearbook =
        new Yearbook(null, null) {
          @Override
          public Optional<GroupRoster> group(UUID groupId) {
            return Optional.of(new GroupRoster(GroupImagesTest.this.group));
          }
        };
    ImageFacade imageFacade =
        new ImageFacade(
            new AccessGuard(new AuthenticationExtractor(), null), images, groups, null, null);
    return new GroupsRpc(yearbook, groupFacade, null, null, imageFacade, DataSize.ofMegabytes(2));
  }

  private Group group(List<GroupMember> members, Optional<ImageUri> banner) {
    return new Group(
        new GroupId(this.groupId),
        3,
        new Name("digit25"),
        new PrettyName("digIT 25"),
        Optional.empty(),
        new SuperGroup(
            new SuperGroupId(UUID.randomUUID()),
            0,
            new Name("digit"),
            new PrettyName("digIT"),
            new SuperGroupType("committee"),
            new Text("", "")),
        members,
        Optional.empty(),
        banner,
        Instant.now());
  }

  private static GroupMember member(GammaUser user) {
    return new GroupMember(
        new Post(
            new PostId(UUID.randomUUID()),
            0,
            new Text("Ordförande", "Chairman"),
            new EmailPrefix("chair"),
            new Order(0)),
        UnofficialPostName.none(),
        user);
  }

  private static GammaUser user(String cid) {
    return new GammaUser(
        new UserId(UUID.randomUUID()),
        new Cid(cid),
        new Nick(cid),
        new FirstName("First"),
        new LastName("Last"),
        new AcceptanceYear(2020),
        null,
        null);
  }

  @FunctionalInterface
  private interface Handler {
    Object handle(String method, Object[] args);
  }

  @SuppressWarnings("unchecked")
  private static <T> T proxy(Class<T> type, Handler handler) {
    return (T)
        Proxy.newProxyInstance(
            type.getClassLoader(),
            new Class<?>[] {type},
            (proxy, method, args) -> handler.handle(method.getName(), args));
  }
}
