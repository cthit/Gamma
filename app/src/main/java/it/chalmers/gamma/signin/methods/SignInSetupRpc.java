package it.chalmers.gamma.signin.methods;

import it.chalmers.gamma.access.SignInSetupAuthentication.Reason;
import it.chalmers.gamma.people.NewPassword;
import it.chalmers.gamma.platform.Refusal;
import it.chalmers.gamma.platform.rpc.Allow;
import it.chalmers.gamma.platform.rpc.RpcContext;
import it.chalmers.gamma.platform.rpc.RpcException;
import it.chalmers.gamma.platform.rpc.Who;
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
import it.chalmers.gamma.signin.SignInSessions;
import it.chalmers.gamma.signin.SignInSetup;
import it.chalmers.gamma.signin.TrustedBrowsers;
import it.chalmers.gamma.signin.methods.PendingRecoveryKey.Purpose;
import java.util.Optional;
import org.springframework.stereotype.Component;

/** The page where someone chooses how to sign in, see {@link SignInSetup}. */
@Component
@Allow(Who.SETTING_UP_SIGN_IN)
class SignInSetupRpc implements SignInSetupServiceRpc {

  private static final String PAGE = SignInSessions.SETUP_PAGE;
  private static final String RECOVERY_KEY = PAGE + "/recovery-key";

  private final SignInSetup setup;
  private final SignInSessions sessions;
  private final TrustedBrowsers trustedBrowsers;

  SignInSetupRpc(SignInSetup setup, SignInSessions sessions, TrustedBrowsers trustedBrowsers) {
    this.setup = setup;
    this.sessions = sessions;
    this.trustedBrowsers = trustedBrowsers;
  }

  @Override
  public GetSignInSetupResponse getSignInSetup(GetSignInSetupRequest request) {
    var page = this.setup.page();
    return GetSignInSetupResponse.newBuilder()
        .setCid(page.cid())
        .setNick(page.nick())
        .setReason(reason(page.reason()))
        .setHasPassword(page.progress().hasPassword())
        .setDone(page.progress().isDone())
        .setCanAddPasskey(page.progress().canAddPasskey())
        .setNeedsRecoveryKey(page.progress().needsRecoveryKey())
        .build();
  }

  @Override
  public SetSignInSetupPasswordResponse setSignInSetupPassword(
      SetSignInSetupPasswordRequest request) {
    SecurityMessages.checkNewPassword(request.getNewPassword(), request.getConfirmPassword());
    this.setup
        .setPassword(new NewPassword(request.getNewPassword()))
        .ifPresent(start ->
            this.trustedBrowsers.trust(RpcContext.request(), RpcContext.response(), start));
    return SetSignInSetupPasswordResponse.getDefaultInstance();
  }

  @Override
  public CreateSignInSetupRecoveryKeyResponse createSignInSetupRecoveryKey(
      CreateSignInSetupRecoveryKeyRequest request) {
    var progress = this.setup.page().progress();
    if (progress.isDone()) throw SignInSetup.alreadyDone();
    if (!progress.needsRecoveryKey()) {
      throw Refusal.notPossible("You already have a recovery key.");
    }
    PendingRecoveryKey.start(Purpose.SIGN_IN_SETUP);
    return CreateSignInSetupRecoveryKeyResponse.newBuilder().setLocation(RECOVERY_KEY).build();
  }

  @Override
  public GetSignInSetupRecoveryKeyResponse getSignInSetupRecoveryKey(
      GetSignInSetupRecoveryKeyRequest request) {
    var response = GetSignInSetupRecoveryKeyResponse.newBuilder();
    pendingRecoveryKey()
        .ifPresentOrElse(
            pending -> response.setRecoveryKey(pending.key().formatted()),
            () -> response.setLocation(PAGE));
    return response.build();
  }

  @Override
  public GetSignInSetupRecoveryKeyConfirmationResponse getSignInSetupRecoveryKeyConfirmation(
      GetSignInSetupRecoveryKeyConfirmationRequest request) {
    var response = GetSignInSetupRecoveryKeyConfirmationResponse.newBuilder();
    if (pendingRecoveryKey().isEmpty()) response.setLocation(PAGE);
    return response.build();
  }

  @Override
  public ConfirmSignInSetupRecoveryKeyResponse confirmSignInSetupRecoveryKey(
      ConfirmSignInSetupRecoveryKeyRequest request) {
    pendingRecoveryKey()
        .ifPresent(pending -> {
          SecurityMessages.checkTypedRecoveryKey(pending, request.getRecoveryKey());
          PendingRecoveryKey.remove();
          this.setup.saveRecoveryKey(pending.key());
        });
    return ConfirmSignInSetupRecoveryKeyResponse.newBuilder().setLocation(PAGE).build();
  }

  @Override
  public CancelSignInSetupRecoveryKeyResponse cancelSignInSetupRecoveryKey(
      CancelSignInSetupRecoveryKeyRequest request) {
    PendingRecoveryKey.remove();
    return CancelSignInSetupRecoveryKeyResponse.newBuilder().setLocation(PAGE).build();
  }

  @Override
  public FinishSignInSetupResponse finishSignInSetup(FinishSignInSetupRequest request) {
    if (!this.setup.page().progress().isDone()) {
      throw Refusal.notPossible("Choose how you sign in first.");
    }
    throw ended("/login?sign-in-ready");
  }

  @Override
  public CancelSignInSetupResponse cancelSignInSetup(CancelSignInSetupRequest request) {
    var page = this.setup.page();
    boolean leavesNewAccount = !page.progress().isDone() && page.reason() == Reason.NEW_ACCOUNT;
    throw ended(leavesNewAccount ? "/login?account-needs-sign-in" : "/login?logout");
  }

  private RpcException ended(String nextPage) {
    this.sessions.end(RpcContext.request(), RpcContext.response());
    return RpcException.sessionEnded(nextPage);
  }

  /** Empty also if it belongs to {@link SignInMethodsRpc}. */
  private static Optional<PendingRecoveryKey> pendingRecoveryKey() {
    return PendingRecoveryKey.find().filter(key -> key.purpose() == Purpose.SIGN_IN_SETUP);
  }

  private static SignInSetupReason reason(Reason reason) {
    return switch (reason) {
      case NEW_ACCOUNT -> SignInSetupReason.SIGN_IN_SETUP_REASON_NEW_ACCOUNT;
      case EMAIL -> SignInSetupReason.SIGN_IN_SETUP_REASON_EMAIL;
      case ADMIN_RECOVERY -> SignInSetupReason.SIGN_IN_SETUP_REASON_ADMIN_RECOVERY;
      case RECOVERY_KEY -> SignInSetupReason.SIGN_IN_SETUP_REASON_RECOVERY_KEY;
    };
  }
}
