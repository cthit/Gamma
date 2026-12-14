package it.chalmers.gamma.adapter.primary.rpc.signin;

import static it.chalmers.gamma.adapter.primary.rpc.signin.RpcTestSupport.invalidFields;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import it.chalmers.gamma.adapter.primary.rpc.RpcCode;
import it.chalmers.gamma.adapter.primary.rpc.RpcException;
import it.chalmers.gamma.app.signin.AdminRecovery;
import it.chalmers.gamma.app.user.domain.SessionStart;
import it.chalmers.gamma.app.user.passwordreset.RequestPasswordReset;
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

  private final List<String> requested = new ArrayList<>();
  private final PasswordResetRpc rpc =
      new PasswordResetRpc(
          new RequestPasswordReset(null, null, null, null, null, null, null, () -> true, null) {
            @Override
            public void request(String cidOrEmail) {
              requested.add(cidOrEmail);
            }
          },
          new Resets(),
          null);

  @Test
  void aCidOrEmailIsNeededToMailALink() {
    assertEquals(
        List.of("cidOrEmail"),
        invalidFields(() ->
            this.rpc.requestPasswordReset(
                RequestPasswordResetRequest.newBuilder().setCidOrEmail("not valid!").build())));
    assertTrue(requested.isEmpty());
  }

  @Test
  void theCidOrEmailIsLowerCased() {
    this.rpc.requestPasswordReset(
        RequestPasswordResetRequest.newBuilder().setCidOrEmail("Someone@Example.org").build());

    assertEquals(List.of("someone@example.org"), requested);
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
            new AdminRecovery(null, null, null, null, null, null, null, null, null) {
              @Override
              public boolean isValid(String token) {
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

  private static final class Resets extends UserResetPasswordFacade {

    Resets() {
      super(null, null, null, null, null, null, null, null, null);
    }

    @Override
    public Optional<ResetOptions> getResetOptions(String token) {
      return TOKEN.equals(token) ? Optional.of(new ResetOptions(true)) : Optional.empty();
    }

    @Override
    public SessionStart finishResetPasswordProcess(
        String token, String password, String confirmPassword) {
      throw new PasswordResetRepository.TokenNotFoundRuntimeException();
    }
  }
}
