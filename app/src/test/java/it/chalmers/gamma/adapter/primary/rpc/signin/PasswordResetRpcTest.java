package it.chalmers.gamma.adapter.primary.rpc.signin;

import static it.chalmers.gamma.adapter.primary.rpc.signin.RpcTestSupport.invalidFields;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import it.chalmers.gamma.adapter.primary.rpc.RpcCode;
import it.chalmers.gamma.adapter.primary.rpc.RpcException;
import it.chalmers.gamma.app.signin.SignInMethodsFacade;
import it.chalmers.gamma.app.user.passwordreset.UserResetPasswordFacade;
import it.chalmers.gamma.app.user.passwordreset.domain.PasswordResetRepository;
import it.chalmers.gamma.rpc.v1.FinishPasswordResetRequest;
import it.chalmers.gamma.rpc.v1.GetAdminRecoveryRequest;
import it.chalmers.gamma.rpc.v1.GetPasswordResetRequest;
import it.chalmers.gamma.rpc.v1.RequestPasswordResetRequest;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class PasswordResetRpcTest {

  private static final String TOKEN = "reset-link-token";

  private final Resets resets = new Resets();
  private final PasswordResetRpc rpc = new PasswordResetRpc(this.resets, null);

  @Test
  void aCidOrEmailIsNeededToMailALink() {
    assertEquals(
        List.of("cidOrEmail"),
        invalidFields(() ->
            this.rpc.requestPasswordReset(
                RequestPasswordResetRequest.newBuilder().setCidOrEmail("not valid!").build())));
    assertTrue(this.resets.requested.isEmpty());
  }

  @Test
  void theCidOrEmailIsLowerCased() {
    this.rpc.requestPasswordReset(
        RequestPasswordResetRequest.newBuilder().setCidOrEmail("Someone@Example.org").build());

    assertEquals(List.of("someone@example.org"), this.resets.requested);
  }

  @Test
  void onlyAValidLinkShowsItsOptions() {
    assertTrue(reset(TOKEN).getValid());
    assertTrue(reset(TOKEN).getCanSetUpPasskey());
    assertFalse(reset("unknown").getValid());
    assertFalse(reset("unknown").getCanSetUpPasskey());
    assertFalse(reset("").getValid());
  }

  @Test
  void anExpiredLinkSetsNoPassword() {
    RpcException error =
        assertThrows(
            RpcException.class,
            () ->
                this.rpc.finishPasswordReset(
                    FinishPasswordResetRequest.newBuilder()
                        .setToken("unknown")
                        .setPassword("a-new-password-1337")
                        .setConfirmPassword("a-new-password-1337")
                        .build()));

    assertEquals(RpcCode.FAILED_PRECONDITION, error.code());
    assertEquals("Token has expired, please restart the reset flow.", error.getMessage());
  }

  @Test
  void anAdminRecoveryLinkIsOnlyValidWhenTheFacadeAllowsIt() {
    AdminRecoveryRpc adminRecovery =
        new AdminRecoveryRpc(
            new SignInMethodsFacade(
                null, null, null, null, null, null, null, null, null, null, null, null, null,
                null) {
              @Override
              public boolean isAdminRecoveryAllowed(String token) {
                return TOKEN.equals(token);
              }
            });

    assertTrue(adminRecovery.getAdminRecovery(adminRecovery(TOKEN)).getValid());
    assertFalse(adminRecovery.getAdminRecovery(adminRecovery("unknown")).getValid());
    assertFalse(adminRecovery.getAdminRecovery(adminRecovery("")).getValid());
  }

  private it.chalmers.gamma.rpc.v1.GetPasswordResetResponse reset(String token) {
    return this.rpc.getPasswordReset(GetPasswordResetRequest.newBuilder().setToken(token).build());
  }

  private static GetAdminRecoveryRequest adminRecovery(String token) {
    return GetAdminRecoveryRequest.newBuilder().setToken(token).build();
  }

  /** Password resets kept in memory, for one valid link. */
  private static final class Resets extends UserResetPasswordFacade {

    private final List<String> requested = new ArrayList<>();

    Resets() {
      super(
          null,
          null,
          null,
          null,
          null,
          null,
          null,
          null,
          null,
          null,
          null,
          null,
          "https://gamma.example");
    }

    @Override
    public void startResetPasswordProcess(String cidOrEmail) {
      this.requested.add(cidOrEmail);
    }

    @Override
    public Optional<ResetOptions> getResetOptions(String token) {
      return TOKEN.equals(token) ? Optional.of(new ResetOptions(true)) : Optional.empty();
    }

    @Override
    public PasswordReset finishResetPasswordProcess(
        String token, String password, String confirmPassword) {
      throw new PasswordResetRepository.TokenNotFoundRuntimeException();
    }
  }
}
