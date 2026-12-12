package it.chalmers.gamma.adapter.primary.rpc.groups;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import it.chalmers.gamma.adapter.primary.rpc.RpcCode;
import it.chalmers.gamma.adapter.primary.rpc.RpcException;
import it.chalmers.gamma.app.authentication.AccessGuard;
import it.chalmers.gamma.app.common.StaleDomainObjectException;
import it.chalmers.gamma.app.group.GroupFacade;
import it.chalmers.gamma.app.user.domain.AcceptanceYear;
import it.chalmers.gamma.app.user.domain.Cid;
import it.chalmers.gamma.app.user.domain.FirstName;
import it.chalmers.gamma.app.user.domain.GammaUser;
import it.chalmers.gamma.app.user.domain.LastName;
import it.chalmers.gamma.app.user.domain.Nick;
import it.chalmers.gamma.app.user.domain.UserId;
import it.chalmers.gamma.rpc.v1.FieldViolation;
import it.chalmers.gamma.rpc.v1.FieldViolations;
import it.chalmers.gamma.rpc.v1.MyPostName;
import it.chalmers.gamma.rpc.v1.UpdateMyPostNamesRequest;
import it.chalmers.gamma.security.authentication.AuthenticationExtractor;
import it.chalmers.gamma.security.authentication.UserAuthentication;
import java.util.ArrayList;
import java.util.List;
import java.util.OptionalInt;
import java.util.UUID;
import java.util.function.Supplier;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.util.unit.DataSize;

/** Members name their own posts, from the home page or the group's page. */
class MyPostNamesTest {

  /** The version a change of the names gives the group. */
  private static final int GROUP_VERSION = 8;

  private final UUID me = UUID.randomUUID();
  private final UUID group = UUID.randomUUID();
  private final UUID post = UUID.randomUUID();

  @BeforeEach
  void signIn() {
    GammaUser user =
        new GammaUser(
            new UserId(this.me),
            new Cid("jhalpert"),
            new Nick("Jim"),
            new FirstName("Jim"),
            new LastName("Halpert"),
            new AcceptanceYear(2020),
            null,
            null);
    SecurityContextHolder.getContext()
        .setAuthentication(
            UsernamePasswordAuthenticationToken.authenticated(
                new UserAuthentication(user, false), null, List.of()));
  }

  @AfterEach
  void signOut() {
    SecurityContextHolder.clearContext();
  }

  @Test
  void onlyTheSignedInUsersMembershipsChange() {
    List<Object> changed = new ArrayList<>();
    GroupsRpc rpc = rpc(recording(changed));

    // The names come back as they were saved.
    assertEquals(
        List.of("Boss"),
        rpc.updateMyPostNames(request(name(this.post, "Chairman", " Boss ")))
            .getUnofficialPostNamesList());
    assertEquals(
        List.of(
            this.group,
            this.me,
            List.of(new GroupFacade.UnofficialPostNameChange(this.post, "Chairman", "Boss"))),
        changed);

    // A blank name removes it, from no name at all as well.
    changed.clear();
    assertEquals(
        List.of(""),
        rpc.updateMyPostNames(request(name(this.post, "", "  "))).getUnofficialPostNamesList());
    assertEquals(
        List.of(
            this.group,
            this.me,
            List.of(new GroupFacade.UnofficialPostNameChange(this.post, "", null))),
        changed);
  }

  @Test
  void onlyTheNamesSentChange() {
    List<Object> changed = new ArrayList<>();
    UUID other = UUID.randomUUID();

    rpc(recording(changed))
        .updateMyPostNames(request(name(other, "Second in command", "Deputy boss")));

    // The member's other post, which they didn't change, is left as it is.
    assertEquals(
        List.of(
            this.group,
            this.me,
            List.of(
                new GroupFacade.UnofficialPostNameChange(
                    other, "Second in command", "Deputy boss"))),
        changed);
  }

  /**
   * The group's version after the change, so that the group's page can keep an admin's edit of the
   * group from starting at the version before it.
   */
  @Test
  void theGroupsNewVersionComesBackWhenANameChanged() {
    GroupsRpc rpc = rpc(recording(new ArrayList<>()));

    var changed = rpc.updateMyPostNames(request(name(this.post, "Chairman", "Boss")));
    assertEquals(true, changed.hasGroupVersion());
    assertEquals(GROUP_VERSION, changed.getGroupVersion());

    assertEquals(false, rpc.updateMyPostNames(request()).hasGroupVersion());
  }

  @Test
  void nothingChangesWhenOneOfTheNamesIsInvalid() {
    List<Object> changed = new ArrayList<>();
    GroupsRpc rpc = rpc(recording(changed));

    // Each error is named by the place of its post in the request.
    RpcException invalid =
        fails(
            RpcCode.INVALID_ARGUMENT,
            () ->
                rpc.updateMyPostNames(
                    request(
                        name(this.post, "", "Boss"), name(UUID.randomUUID(), "", "x".repeat(51)))));
    assertEquals(
        List.of("posts[1].unofficialPostName"),
        ((FieldViolations) invalid.details().getFirst())
            .getViolationsList().stream().map(FieldViolation::getField).toList());

    // A post that isn't one, or one named twice.
    fails(
        RpcCode.NOT_FOUND,
        () ->
            rpc.updateMyPostNames(
                request(
                    name(this.post, "", "Boss"),
                    MyPostName.newBuilder()
                        .setPostId("not-a-uuid")
                        .setUnofficialPostName("Deputy")
                        .build())));
    fails(
        RpcCode.INVALID_ARGUMENT,
        () ->
            rpc.updateMyPostNames(
                request(name(this.post, "", "Boss"), name(this.post, "", "Big boss"))));

    assertEquals(List.of(), changed);
  }

  @Test
  void aNameSomeoneElseChangedMeanwhileAbortsTheSave() {
    GroupsRpc rpc =
        rpc(
            new GroupFacade(
                new AccessGuard(new AuthenticationExtractor(), null), null, null, null, null) {
              @Override
              public OptionalInt changeUnofficialPostNames(
                  UUID groupId, UUID userId, List<UnofficialPostNameChange> changes) {
                throw new StaleDomainObjectException();
              }
            });

    RpcException aborted =
        fails(
            RpcCode.ABORTED,
            () -> rpc.updateMyPostNames(request(name(this.post, "Chairman", "Boss"))));
    assertEquals(GroupsRpc.POST_NAME_CHANGED_MEANWHILE, aborted.getMessage());
  }

  /**
   * Every saved name is a valid one, so a name changed from one that isn't was changed meanwhile.
   * It is never compared with the saved names: PostgreSQL fails a query with a NUL character. (A
   * call through the dispatcher with a NUL character never gets here: it is refused as
   * invalid_argument first, see RpcDispatcherTest.)
   */
  @Test
  void aNameChangedFromAnInvalidNameAbortsTheSaveWithoutComparingIt() {
    List<Object> changed = new ArrayList<>();
    GroupsRpc rpc = rpc(recording(changed));

    for (String loaded : List.of("x".repeat(51), "<b>", "Big\0boss")) {
      RpcException aborted =
          fails(
              RpcCode.ABORTED,
              () ->
                  rpc.updateMyPostNames(
                      request(
                          name(this.post, "Chairman", "Boss"),
                          name(UUID.randomUUID(), loaded, "Deputy"))));
      assertEquals(GroupsRpc.POST_NAME_CHANGED_MEANWHILE, aborted.getMessage());
    }
    assertEquals(List.of(), changed);

    // A name typed wrong is still shown as such.
    fails(
        RpcCode.INVALID_ARGUMENT,
        () -> rpc.updateMyPostNames(request(name(this.post, "<b>", "x".repeat(51)))));
  }

  @Test
  void aPostTheUserDoesNotHoldIsNotFound() {
    for (Supplier<RuntimeException> notHeld :
        List.<Supplier<RuntimeException>>of(
            GroupFacade.PostNotFoundRuntimeException::new,
            GroupFacade.GroupNotFoundRuntimeException::new)) {
      GroupsRpc rpc =
          rpc(
              new GroupFacade(
                  new AccessGuard(new AuthenticationExtractor(), null), null, null, null, null) {
                @Override
                public OptionalInt changeUnofficialPostNames(
                    UUID groupId, UUID userId, List<UnofficialPostNameChange> changes) {
                  throw notHeld.get();
                }
              });

      fails(RpcCode.NOT_FOUND, () -> rpc.updateMyPostNames(request(name(this.post, "", "Boss"))));
    }

    GroupsRpc rpc = rpc(null);
    fails(
        RpcCode.NOT_FOUND,
        () ->
            rpc.updateMyPostNames(
                UpdateMyPostNamesRequest.newBuilder().setGroupId("not-a-uuid").build()));
  }

  @Test
  void noOneWhoIsSignedOutCanNameAPost() {
    SecurityContextHolder.clearContext();
    fails(
        RpcCode.PERMISSION_DENIED,
        () -> rpc(null).updateMyPostNames(request(name(this.post, "", "Boss"))));
  }

  /** A facade that records what it is asked to change. */
  private static GroupFacade recording(List<Object> changed) {
    return new GroupFacade(
        new AccessGuard(new AuthenticationExtractor(), null), null, null, null, null) {
      @Override
      public OptionalInt changeUnofficialPostNames(
          UUID groupId, UUID userId, List<UnofficialPostNameChange> changes) {
        changed.addAll(List.of(groupId, userId, changes));
        return changes.isEmpty() ? OptionalInt.empty() : OptionalInt.of(GROUP_VERSION);
      }
    };
  }

  private static MyPostName name(UUID post, String loaded, String name) {
    return MyPostName.newBuilder()
        .setPostId(post.toString())
        .setLoadedUnofficialPostName(loaded)
        .setUnofficialPostName(name)
        .build();
  }

  private UpdateMyPostNamesRequest request(MyPostName... posts) {
    return UpdateMyPostNamesRequest.newBuilder()
        .setGroupId(this.group.toString())
        .addAllPosts(List.of(posts))
        .build();
  }

  private static GroupsRpc rpc(GroupFacade groups) {
    return new GroupsRpc(null, groups, null, null, null, null, DataSize.ofMegabytes(2));
  }

  private static RpcException fails(RpcCode code, Executable call) {
    RpcException error = assertThrows(RpcException.class, call);
    assertEquals(code, error.code(), error.getMessage());
    return error;
  }
}
