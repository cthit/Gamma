package it.chalmers.gamma.adapter.primary.rpc.groups;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import it.chalmers.gamma.adapter.primary.rpc.RpcCode;
import it.chalmers.gamma.adapter.primary.rpc.RpcException;
import it.chalmers.gamma.app.user.domain.AcceptanceYear;
import it.chalmers.gamma.app.user.domain.Cid;
import it.chalmers.gamma.app.user.domain.FirstName;
import it.chalmers.gamma.app.user.domain.GammaUser;
import it.chalmers.gamma.app.user.domain.LastName;
import it.chalmers.gamma.app.user.domain.Nick;
import it.chalmers.gamma.app.user.domain.UserId;
import it.chalmers.gamma.rpc.v1.CreateGroupRequest;
import it.chalmers.gamma.rpc.v1.DeleteGroupRequest;
import it.chalmers.gamma.rpc.v1.GetGroupFormOptionsRequest;
import it.chalmers.gamma.rpc.v1.ListSuperGroupTypesRequest;
import it.chalmers.gamma.rpc.v1.UpdateGroupRequest;
import it.chalmers.gamma.security.authentication.UserAuthentication;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.util.unit.DataSize;

/**
 * Methods whose facades let any signed in user through, or that would act before the facade checks,
 * turn away users who are not admins themselves.
 */
class GroupsAdminOnlyTest {

  // No facades: a call that gets past the admin check fails on them instead.
  private final GroupsRpc groups =
      new GroupsRpc(null, null, null, null, null, null, DataSize.ofMegabytes(2));
  private final SuperGroupTypesRpc types = new SuperGroupTypesRpc(null);

  @AfterEach
  void clearContext() {
    SecurityContextHolder.clearContext();
  }

  @Test
  void membersWhoAreNotAdminsAreTurnedAway() {
    signIn(false);
    assertFalse(GroupsSupport.isAdmin());

    assertDenied(() -> groups.getGroupFormOptions(GetGroupFormOptionsRequest.getDefaultInstance()));
    assertDenied(() -> groups.createGroup(CreateGroupRequest.getDefaultInstance()));
    assertDenied(() -> groups.updateGroup(UpdateGroupRequest.getDefaultInstance()));
    assertDenied(() -> groups.deleteGroup(DeleteGroupRequest.getDefaultInstance()));
    assertDenied(() -> types.listSuperGroupTypes(ListSuperGroupTypesRequest.getDefaultInstance()));
  }

  @Test
  void sessionsWithoutAUserAreTurnedAway() {
    assertFalse(GroupsSupport.isAdmin());
    assertDenied(() -> groups.createGroup(CreateGroupRequest.getDefaultInstance()));
  }

  @Test
  void adminsGetPastTheCheck() {
    signIn(true);
    assertTrue(GroupsSupport.isAdmin());
    // Past the check, the missing facade is what fails.
    assertThrows(
        NullPointerException.class,
        () -> types.listSuperGroupTypes(ListSuperGroupTypesRequest.getDefaultInstance()));
  }

  private static void assertDenied(Executable call) {
    RpcException error = assertThrows(RpcException.class, call);
    assertEquals(RpcCode.PERMISSION_DENIED, error.code());
  }

  private static void signIn(boolean admin) {
    GammaUser user =
        new GammaUser(
            new UserId(UUID.randomUUID()),
            new Cid("tester"),
            new Nick("Tester"),
            new FirstName("Test"),
            new LastName("User"),
            new AcceptanceYear(2026),
            null,
            null);
    SecurityContextHolder.getContext()
        .setAuthentication(
            UsernamePasswordAuthenticationToken.authenticated(
                new UserAuthentication(user, admin), null, List.of()));
  }
}
