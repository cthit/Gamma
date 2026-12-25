package it.chalmers.gamma.accounts;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import it.chalmers.gamma.access.AccessGuard;
import it.chalmers.gamma.access.AuthenticationExtractor;
import it.chalmers.gamma.access.UserAuthentication;
import it.chalmers.gamma.access.UserId;
import it.chalmers.gamma.directory.UserProfiles;
import it.chalmers.gamma.platform.rpc.RpcCode;
import it.chalmers.gamma.platform.rpc.RpcException;
import it.chalmers.gamma.rpc.v1.CreateUserRequest;
import it.chalmers.gamma.rpc.v1.DeleteUserRequest;
import it.chalmers.gamma.rpc.v1.FieldViolation;
import it.chalmers.gamma.rpc.v1.FieldViolations;
import it.chalmers.gamma.rpc.v1.GetPersonRequest;
import it.chalmers.gamma.rpc.v1.GetUserAccountRequest;
import it.chalmers.gamma.rpc.v1.GetUserForEditRequest;
import it.chalmers.gamma.rpc.v1.ResetSignInRequest;
import it.chalmers.gamma.rpc.v1.SetUserLockedRequest;
import it.chalmers.gamma.rpc.v1.UpdateUserRequest;
import it.chalmers.gamma.signin.SignInSettings;
import it.chalmers.gamma.signin.UsableAdminGuard;
import it.chalmers.gamma.signin.methods.AdminRecovery;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

class PeopleRpcTest {

  private static final String OTHER = UUID.randomUUID().toString();

  private final MockHttpServletResponse response = new MockHttpServletResponse();

  @BeforeEach
  void serveCall() {
    RequestContextHolder.setRequestAttributes(
        new ServletRequestAttributes(new MockHttpServletRequest(), this.response));
  }

  @AfterEach
  void clear() {
    SecurityContextHolder.clearContext();
    RequestContextHolder.resetRequestAttributes();
  }

  @Test
  void onlyAdminsSeeAccountsOrChangeThem() {
    signIn(false);
    PeopleRpc rpc = rpc();
    List<Executable> calls =
        List.of(
            () -> rpc.getUserAccount(GetUserAccountRequest.newBuilder().setId(OTHER).build()),
            () -> rpc.getUserForEdit(GetUserForEditRequest.newBuilder().setId(OTHER).build()),
            () -> rpc.createUser(validUser()),
            () ->
                rpc.updateUser(
                    UpdateUserRequest.newBuilder()
                        .setId(OTHER)
                        .setNick("Tuna")
                        .setFirstName("Jim")
                        .setLastName("Halpert")
                        .setEmail("jim@example.org")
                        .setAcceptanceYear(2020)
                        .setLanguage("EN")
                        .build()),
            () ->
                rpc.setUserLocked(
                    SetUserLockedRequest.newBuilder().setId(OTHER).setLocked(true).build()),
            () -> rpc.deleteUser(DeleteUserRequest.newBuilder().setId(OTHER).build()),
            () -> rpc.resetSignIn(ResetSignInRequest.newBuilder().setId(OTHER).build()));
    for (Executable call : calls) {
      assertThrows(AccessGuard.AccessDeniedException.class, call);
    }
  }

  @Test
  void theRecoveryLinkIsNeverCachedNorSentAsReferrer() {
    signIn(false);
    assertThrows(
        AccessGuard.AccessDeniedException.class,
        () -> rpc().resetSignIn(ResetSignInRequest.newBuilder().setId(OTHER).build()));
    assertEquals("no-store", this.response.getHeader("Cache-Control"));
    assertEquals("no-referrer", this.response.getHeader("Referrer-Policy"));
  }

  @Test
  void invalidFieldsOfANewUserAreReportedByName() {
    signIn(true);
    RpcException error =
        assertThrows(
            RpcException.class,
            () ->
                rpc()
                    .createUser(
                        validUser().toBuilder()
                            .setFirstName("")
                            .setEmail("not an email")
                            .setLanguage("DE")
                            .build()));
    assertEquals(RpcCode.INVALID_ARGUMENT, error.code());
    List<String> fields =
        ((FieldViolations) error.details().getFirst())
            .getViolationsList().stream().map(FieldViolation::getField).toList();
    assertEquals(List.of("firstName", "email", "language"), fields);
  }

  @Test
  void malformedIdsAreNotFound() {
    signIn(false);
    RpcException error =
        assertThrows(
            RpcException.class,
            () -> rpc().getPerson(GetPersonRequest.newBuilder().setId("../admins").build()));
    assertEquals(RpcCode.NOT_FOUND, error.code());
  }

  private static CreateUserRequest validUser() {
    return CreateUserRequest.newBuilder()
        .setFirstName("Jim")
        .setLastName("Halpert")
        .setNick("Tuna")
        .setCid("jhalpert")
        .setEmail("jim@example.org")
        .setPassword("password1337")
        .setAcceptanceYear(2020)
        .setLanguage("EN")
        .build();
  }

  private static PeopleRpc rpc() {
    var actors = new AuthenticationExtractor();
    AccessGuard accessGuard = new AccessGuard(actors, null);
    var admins = new UsableAdminGuard(null, actors);
    return new PeopleRpc(
        new UserAdministration(accessGuard, null, null, null, null, null, null, admins),
        new UserProfiles(accessGuard, null, null, null),
        new UserGdprTrainingFacade(accessGuard, null),
        new SignInSettings(accessGuard, null),
        new AdminRecovery(accessGuard, admins, null, null, null, null, null, null, null),
        null);
  }

  private static void signIn(boolean admin) {
    SecurityContextHolder.getContext()
        .setAuthentication(
            UsernamePasswordAuthenticationToken.authenticated(
                new UserAuthentication(new UserId(UUID.randomUUID()), admin), null, List.of()));
  }
}
