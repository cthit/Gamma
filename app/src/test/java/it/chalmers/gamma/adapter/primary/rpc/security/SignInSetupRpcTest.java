package it.chalmers.gamma.adapter.primary.rpc.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import it.chalmers.gamma.adapter.primary.rpc.RpcCode;
import it.chalmers.gamma.adapter.primary.rpc.RpcException;
import it.chalmers.gamma.adapter.primary.rpc.security.PendingRecoveryKey.Purpose;
import it.chalmers.gamma.app.authentication.Actor.Setup.Reason;
import it.chalmers.gamma.app.signin.SignInSetupFacade;
import it.chalmers.gamma.app.signin.SignInSetupFacade.SignInSetupDTO;
import it.chalmers.gamma.app.signin.domain.RecoveryKey;
import it.chalmers.gamma.rpc.v1.CancelSignInSetupRequest;
import it.chalmers.gamma.rpc.v1.ConfirmSignInSetupRecoveryKeyRequest;
import it.chalmers.gamma.rpc.v1.CreateSignInSetupRecoveryKeyRequest;
import it.chalmers.gamma.rpc.v1.FieldViolations;
import it.chalmers.gamma.rpc.v1.FinishSignInSetupRequest;
import it.chalmers.gamma.rpc.v1.GetSignInSetupRecoveryKeyRequest;
import it.chalmers.gamma.rpc.v1.Redirect;
import it.chalmers.gamma.rpc.v1.SetSignInSetupPasswordRequest;
import it.chalmers.gamma.security.authentication.SignInSetupAuthentication;
import it.chalmers.gamma.security.signin.SignInSetupAuthenticationToken;
import it.chalmers.gamma.security.signin.SignInSetupSessions;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

class SignInSetupRpcTest {

  private final MockHttpSession session = new MockHttpSession();
  private final FakeFacade facade = new FakeFacade();
  private boolean ended;
  private final SignInSetupRpc rpc =
      new SignInSetupRpc(
          this.facade,
          new SignInSetupSessions() {
            @Override
            public void end(HttpServletRequest request, HttpServletResponse response) {
              ended = true;
            }
          },
          null);

  @BeforeEach
  void setUp() {
    MockHttpServletRequest request = new MockHttpServletRequest("POST", "/rpc/x");
    request.setSession(this.session);
    RequestContextHolder.setRequestAttributes(
        new ServletRequestAttributes(request, new MockHttpServletResponse()));
    SecurityContextHolder.getContext()
        .setAuthentication(
            new SignInSetupAuthenticationToken(
                new SignInSetupAuthentication(
                    UUID.randomUUID(), SignInSetupAuthentication.Reason.EMAIL, Instant.now())));
  }

  @AfterEach
  void tearDown() {
    RequestContextHolder.resetRequestAttributes();
    SecurityContextHolder.clearContext();
  }

  @Test
  void thePasswordMustBeLongEnoughAndConfirmed() {
    RpcException tooShort = assertThrows(RpcException.class, () -> setPassword("short", "short"));
    assertEquals(
        "newPassword",
        ((FieldViolations) tooShort.details().getFirst()).getViolations(0).getField());

    RpcException different =
        assertThrows(
            RpcException.class, () -> setPassword("Long-enough-password", "Something-else-12"));
    assertEquals(
        "confirmPassword",
        ((FieldViolations) different.details().getFirst()).getViolations(0).getField());
    assertNull(this.facade.password);
  }

  /**
   * A password that was saved is answered as saved, also when the setup is no longer allowed by
   * then, such as for a user who was locked meanwhile: the answer comes from the change, and isn't
   * read again after it.
   */
  @Test
  void aSavedPasswordIsAnsweredFromTheChange() {
    setPassword("Long-enough-password", "Long-enough-password");

    assertEquals("Long-enough-password", this.facade.password);
  }

  @Test
  void aPasswordIsRefusedBeforeTheRecoveryKeyIsSaved() {
    this.facade.needsRecoveryKey = true;

    RpcException error =
        assertThrows(
            RpcException.class, () -> setPassword("Long-enough-password", "Long-enough-password"));

    assertEquals(RpcCode.FAILED_PRECONDITION, error.code());
  }

  @Test
  void aFinishedSetupStartsNoRecoveryKey() {
    this.facade.needsRecoveryKey = true;
    this.facade.done = true;

    RpcException error =
        assertThrows(
            RpcException.class,
            () ->
                this.rpc.createSignInSetupRecoveryKey(
                    CreateSignInSetupRecoveryKeyRequest.getDefaultInstance()));

    assertEquals(RpcCode.FAILED_PRECONDITION, error.code());
    assertTrue(PendingRecoveryKey.get(this.session).isEmpty());
  }

  @Test
  void savesOnlyTheRecoveryKeyOfTheSetupOnceTypedBack() {
    this.facade.needsRecoveryKey = true;
    assertEquals(
        "/sign-in-setup/recovery-key",
        this.rpc
            .createSignInSetupRecoveryKey(CreateSignInSetupRecoveryKeyRequest.getDefaultInstance())
            .getLocation());
    RecoveryKey key = PendingRecoveryKey.get(this.session).orElseThrow().key();
    assertEquals(
        key.formatted(),
        this.rpc
            .getSignInSetupRecoveryKey(GetSignInSetupRecoveryKeyRequest.getDefaultInstance())
            .getRecoveryKey());

    assertThrows(RpcException.class, () -> confirm(RecoveryKey.generate().formatted()));
    assertNull(this.facade.recoveryKey);

    assertEquals("/sign-in-setup", confirm(key.formatted()));
    assertEquals(key, this.facade.recoveryKey);
    assertTrue(PendingRecoveryKey.get(this.session).isEmpty());
  }

  @Test
  void aRecoveryKeyOfTheSecurityPageIsNotSavedHere() {
    PendingRecoveryKey pending = PendingRecoveryKey.start(this.session, Purpose.REPLACE);

    assertEquals("/sign-in-setup", confirm(pending.key().formatted()));
    assertNull(this.facade.recoveryKey);
    assertEquals(
        "/sign-in-setup",
        this.rpc
            .getSignInSetupRecoveryKey(GetSignInSetupRecoveryKeyRequest.getDefaultInstance())
            .getLocation());
  }

  @Test
  void anUnfinishedSetupCantBeFinished() {
    RpcException error =
        assertThrows(
            RpcException.class,
            () -> this.rpc.finishSignInSetup(FinishSignInSetupRequest.getDefaultInstance()));

    assertEquals(RpcCode.FAILED_PRECONDITION, error.code());
    assertFalse(this.ended);
  }

  @Test
  void aFinishedSetupEndsAndGoesToSignIn() {
    this.facade.done = true;

    RpcException error =
        assertThrows(
            RpcException.class,
            () -> this.rpc.finishSignInSetup(FinishSignInSetupRequest.getDefaultInstance()));

    assertEquals("/login?sign-in-ready", ((Redirect) error.details().getFirst()).getLocation());
    assertTrue(((Redirect) error.details().getFirst()).getSessionEnded());
    assertTrue(this.ended);
  }

  @Test
  void cancellingANewAccountSaysItStillNeedsAWayToSignIn() {
    this.facade.reason = Reason.NEW_ACCOUNT;

    RpcException error =
        assertThrows(
            RpcException.class,
            () -> this.rpc.cancelSignInSetup(CancelSignInSetupRequest.getDefaultInstance()));

    assertEquals(
        "/login?account-needs-sign-in", ((Redirect) error.details().getFirst()).getLocation());
    assertTrue(((Redirect) error.details().getFirst()).getSessionEnded());
    assertTrue(this.ended);
  }

  private void setPassword(String password, String confirmation) {
    this.rpc.setSignInSetupPassword(
        SetSignInSetupPasswordRequest.newBuilder()
            .setNewPassword(password)
            .setConfirmPassword(confirmation)
            .build());
  }

  private String confirm(String typed) {
    return this.rpc
        .confirmSignInSetupRecoveryKey(
            ConfirmSignInSetupRecoveryKeyRequest.newBuilder().setRecoveryKey(typed).build())
        .getLocation();
  }

  /** The facade, which checks that the setup is still allowed, is tested on its own. */
  private static class FakeFacade extends SignInSetupFacade {

    boolean done;
    boolean needsRecoveryKey;
    Reason reason = Reason.EMAIL;
    String password;
    RecoveryKey recoveryKey;

    FakeFacade() {
      super(null, null, null, null, null, null, null, null);
    }

    @Override
    public SignInSetupDTO getSetup() {
      if (this.password != null) {
        // As for a user who was locked once the password was saved.
        throw new IllegalStateException("The setup is no longer allowed");
      }
      return new SignInSetupDTO(
          "jhalpert", "Jim", this.reason, false, this.done, true, this.needsRecoveryKey);
    }

    @Override
    public Reason setPassword(String newPassword, String confirmPassword)
        throws RecoveryKeyFirstException {
      if (this.needsRecoveryKey) {
        throw new RecoveryKeyFirstException();
      }
      this.password = newPassword;
      return this.reason;
    }

    @Override
    public void saveRecoveryKey(RecoveryKey key) {
      this.recoveryKey = key;
    }
  }
}
