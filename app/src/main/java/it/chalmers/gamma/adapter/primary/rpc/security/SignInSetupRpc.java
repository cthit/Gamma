package it.chalmers.gamma.adapter.primary.rpc.security;

import it.chalmers.gamma.adapter.primary.rpc.RpcContext;
import it.chalmers.gamma.adapter.primary.rpc.RpcException;
import it.chalmers.gamma.adapter.primary.rpc.security.PendingRecoveryKey.Purpose;
import it.chalmers.gamma.app.signin.SignInSetupFacade;
import it.chalmers.gamma.app.signin.SignInSetupFacade.PasswordsDontMatchException;
import it.chalmers.gamma.app.signin.SignInSetupFacade.RecoveryKeyFirstException;
import it.chalmers.gamma.app.signin.SignInSetupFacade.RecoveryKeyNotNeededException;
import it.chalmers.gamma.app.signin.SignInSetupFacade.SetupDoneException;
import it.chalmers.gamma.app.signin.SignInSetupFacade.SignInSetupDTO;
import it.chalmers.gamma.app.user.domain.UserId;
import it.chalmers.gamma.rpc.v1.CancelSignInSetupRecoveryKeyRequest;
import it.chalmers.gamma.rpc.v1.CancelSignInSetupRecoveryKeyResponse;
import it.chalmers.gamma.rpc.v1.CancelSignInSetupRequest;
import it.chalmers.gamma.rpc.v1.CancelSignInSetupResponse;
import it.chalmers.gamma.rpc.v1.ConfirmSignInSetupRecoveryKeyRequest;
import it.chalmers.gamma.rpc.v1.ConfirmSignInSetupRecoveryKeyResponse;
import it.chalmers.gamma.rpc.v1.CreateSignInSetupRecoveryKeyRequest;
import it.chalmers.gamma.rpc.v1.CreateSignInSetupRecoveryKeyResponse;
import it.chalmers.gamma.rpc.v1.FinishSignInSetupRequest;
import it.chalmers.gamma.rpc.v1.FinishSignInSetupResponse;
import it.chalmers.gamma.rpc.v1.GetSignInSetupRecoveryKeyConfirmationRequest;
import it.chalmers.gamma.rpc.v1.GetSignInSetupRecoveryKeyConfirmationResponse;
import it.chalmers.gamma.rpc.v1.GetSignInSetupRecoveryKeyRequest;
import it.chalmers.gamma.rpc.v1.GetSignInSetupRecoveryKeyResponse;
import it.chalmers.gamma.rpc.v1.GetSignInSetupRequest;
import it.chalmers.gamma.rpc.v1.GetSignInSetupResponse;
import it.chalmers.gamma.rpc.v1.SetSignInSetupPasswordRequest;
import it.chalmers.gamma.rpc.v1.SetSignInSetupPasswordResponse;
import it.chalmers.gamma.rpc.v1.SignInSetupReason;
import it.chalmers.gamma.rpc.v1.SignInSetupServiceRpc;
import it.chalmers.gamma.security.authentication.SignInSetupAuthentication;
import it.chalmers.gamma.security.signin.SignInSetupSessions;
import it.chalmers.gamma.security.signin.TrustedBrowsers;
import jakarta.servlet.http.HttpSession;
import java.time.Instant;
import java.util.Optional;
import java.util.Set;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

/**
 * Setting up how to sign in, for sessions that registered or recovered an account (see {@code
 * RpcAccessRules}). The facade checks that the setup is still allowed and what it may still change.
 */
@Component
public class SignInSetupRpc implements SignInSetupServiceRpc {

  static final String PAGE = SignInSetupSessions.SETUP_URL;
  static final String RECOVERY_KEY = PAGE + "/recovery-key";

  /**
   * Setups that prove who the user is without their email: an admin checked their identity, or they
   * used their recovery key. Their stored email may be one they can't read anymore.
   */
  private static final Set<SignInSetupAuthentication.Reason> PROVEN_WITHOUT_EMAIL =
      Set.of(
          SignInSetupAuthentication.Reason.ADMIN_RECOVERY,
          SignInSetupAuthentication.Reason.RECOVERY_KEY);

  private final SignInSetupFacade signInSetupFacade;
  private final SignInSetupSessions signInSetupSessions;
  private final TrustedBrowsers trustedBrowsers;

  public SignInSetupRpc(
      SignInSetupFacade signInSetupFacade,
      SignInSetupSessions signInSetupSessions,
      TrustedBrowsers trustedBrowsers) {
    this.signInSetupFacade = signInSetupFacade;
    this.signInSetupSessions = signInSetupSessions;
    this.trustedBrowsers = trustedBrowsers;
  }

  @Override
  public GetSignInSetupResponse getSignInSetup(GetSignInSetupRequest request) {
    SignInSetupDTO setup = this.signInSetupFacade.getSetup();
    return GetSignInSetupResponse.newBuilder()
        .setCid(setup.cid())
        .setNick(setup.nick())
        .setReason(reason(setup.reason()))
        .setHasPassword(setup.hasPassword())
        .setDone(setup.done())
        .setCanAddPasskey(setup.canAddPasskey())
        .setNeedsRecoveryKey(setup.needsRecoveryKey())
        .build();
  }

  @Override
  public SetSignInSetupPasswordResponse setSignInSetupPassword(
      SetSignInSetupPasswordRequest request) {
    SecurityMessages.checkNewPassword(request.getNewPassword(), request.getConfirmPassword());
    SignInSetupAuthentication.Reason reason;
    try {
      reason =
          this.signInSetupFacade.setPassword(
              request.getNewPassword(), request.getConfirmPassword());
    } catch (PasswordsDontMatchException e) {
      throw RpcException.invalidField("confirmPassword", "The passwords were not the same.");
    } catch (SetupDoneException e) {
      throw setupDone();
    } catch (RecoveryKeyFirstException e) {
      throw RpcException.failedPrecondition("Save a new recovery key first.");
    }

    // Signing in with the new password asks for a code mailed to the stored email, which may be
    // the address that no longer works. This setup proved more than such a code does, so this
    // browser isn't asked, and the user can sign in here and change their email. The setup
    // started after the account's sessions were last revoked, so now is after that too. The reason
    // is the one of the setup that set the password: reading the setup again once the password is
    // saved could fail, such as for a user locked meanwhile, and tell them it wasn't.
    if (PROVEN_WITHOUT_EMAIL.contains(reason)) {
      this.trustedBrowsers.trust(
          RpcContext.request(),
          RpcContext.response(),
          UserId.valueOf(SecurityContextHolder.getContext().getAuthentication().getName()),
          Instant.now());
    }
    return SetSignInSetupPasswordResponse.getDefaultInstance();
  }

  @Override
  public CreateSignInSetupRecoveryKeyResponse createSignInSetupRecoveryKey(
      CreateSignInSetupRecoveryKeyRequest request) {
    SignInSetupDTO setup = this.signInSetupFacade.getSetup();
    if (setup.done()) {
      throw setupDone();
    }
    if (!setup.needsRecoveryKey()) {
      throw RpcException.failedPrecondition("You already have a recovery key.");
    }
    PendingRecoveryKey.start(session(), Purpose.SIGN_IN_SETUP);
    return CreateSignInSetupRecoveryKeyResponse.newBuilder().setLocation(RECOVERY_KEY).build();
  }

  @Override
  public GetSignInSetupRecoveryKeyResponse getSignInSetupRecoveryKey(
      GetSignInSetupRecoveryKeyRequest request) {
    return pendingRecoveryKey()
        .map(pending ->
            GetSignInSetupRecoveryKeyResponse.newBuilder()
                .setRecoveryKey(pending.key().formatted())
                .build())
        .orElseGet(() -> GetSignInSetupRecoveryKeyResponse.newBuilder().setLocation(PAGE).build());
  }

  @Override
  public GetSignInSetupRecoveryKeyConfirmationResponse getSignInSetupRecoveryKeyConfirmation(
      GetSignInSetupRecoveryKeyConfirmationRequest request) {
    return pendingRecoveryKey().isPresent()
        ? GetSignInSetupRecoveryKeyConfirmationResponse.getDefaultInstance()
        : GetSignInSetupRecoveryKeyConfirmationResponse.newBuilder().setLocation(PAGE).build();
  }

  @Override
  public ConfirmSignInSetupRecoveryKeyResponse confirmSignInSetupRecoveryKey(
      ConfirmSignInSetupRecoveryKeyRequest request) {
    Optional<PendingRecoveryKey> pending = pendingRecoveryKey();
    if (pending.isEmpty()) {
      return ConfirmSignInSetupRecoveryKeyResponse.newBuilder().setLocation(PAGE).build();
    }
    if (!pending.get().matches(request.getRecoveryKey())) {
      throw RpcException.invalidField(
          "recoveryKey",
          "That isn't the recovery key. Check what you saved, or go back to see it again.");
    }

    PendingRecoveryKey.clear(session());
    try {
      this.signInSetupFacade.saveRecoveryKey(pending.get().key());
    } catch (RecoveryKeyNotNeededException e) {
      // Saved from another tab meanwhile, or the setup is done. The setup page shows which.
    }
    return ConfirmSignInSetupRecoveryKeyResponse.newBuilder().setLocation(PAGE).build();
  }

  @Override
  public CancelSignInSetupRecoveryKeyResponse cancelSignInSetupRecoveryKey(
      CancelSignInSetupRecoveryKeyRequest request) {
    PendingRecoveryKey.clear(session());
    return CancelSignInSetupRecoveryKeyResponse.newBuilder().setLocation(PAGE).build();
  }

  @Override
  public FinishSignInSetupResponse finishSignInSetup(FinishSignInSetupRequest request) {
    if (!this.signInSetupFacade.getSetup().done()) {
      throw RpcException.failedPrecondition("Choose how you sign in first.");
    }
    this.signInSetupSessions.end(RpcContext.request(), RpcContext.response());
    throw RpcException.sessionEnded("/login?sign-in-ready");
  }

  @Override
  public CancelSignInSetupResponse cancelSignInSetup(CancelSignInSetupRequest request) {
    SignInSetupDTO setup = this.signInSetupFacade.getSetup();
    boolean unfinishedNewAccount =
        !setup.done() && setup.reason() == SignInSetupAuthentication.Reason.NEW_ACCOUNT;
    this.signInSetupSessions.end(RpcContext.request(), RpcContext.response());
    throw RpcException.sessionEnded(
        unfinishedNewAccount ? "/login?account-needs-sign-in" : "/login?logout");
  }

  private static Optional<PendingRecoveryKey> pendingRecoveryKey() {
    return PendingRecoveryKey.get(session())
        .filter(pending -> pending.purpose() == Purpose.SIGN_IN_SETUP);
  }

  private static RpcException setupDone() {
    return RpcException.failedPrecondition(
        "You have already set up how you sign in. Continue to signing in.");
  }

  private static HttpSession session() {
    return RpcContext.request().getSession();
  }

  private static SignInSetupReason reason(SignInSetupAuthentication.Reason reason) {
    return switch (reason) {
      case NEW_ACCOUNT -> SignInSetupReason.SIGN_IN_SETUP_REASON_NEW_ACCOUNT;
      case EMAIL -> SignInSetupReason.SIGN_IN_SETUP_REASON_EMAIL;
      case ADMIN_RECOVERY -> SignInSetupReason.SIGN_IN_SETUP_REASON_ADMIN_RECOVERY;
      case RECOVERY_KEY -> SignInSetupReason.SIGN_IN_SETUP_REASON_RECOVERY_KEY;
    };
  }
}
