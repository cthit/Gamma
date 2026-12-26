package it.chalmers.gamma.signin.methods;

import it.chalmers.gamma.access.Caller;
import it.chalmers.gamma.people.NewPassword;
import it.chalmers.gamma.people.Profiles;
import it.chalmers.gamma.people.PublicProfile;
import it.chalmers.gamma.platform.Refusal;
import it.chalmers.gamma.platform.rpc.Allow;
import it.chalmers.gamma.platform.rpc.RpcContext;
import it.chalmers.gamma.platform.rpc.RpcException;
import it.chalmers.gamma.platform.rpc.Who;
import it.chalmers.gamma.rpc.v1.CancelRecoveryKeyRequest;
import it.chalmers.gamma.rpc.v1.CancelRecoveryKeyResponse;
import it.chalmers.gamma.rpc.v1.CancelTotpSetupRequest;
import it.chalmers.gamma.rpc.v1.CancelTotpSetupResponse;
import it.chalmers.gamma.rpc.v1.ConfirmRecoveryKeyRequest;
import it.chalmers.gamma.rpc.v1.ConfirmRecoveryKeyResponse;
import it.chalmers.gamma.rpc.v1.ConfirmTotpRequest;
import it.chalmers.gamma.rpc.v1.ConfirmTotpResponse;
import it.chalmers.gamma.rpc.v1.CreateRecoveryKeyRequest;
import it.chalmers.gamma.rpc.v1.CreateRecoveryKeyResponse;
import it.chalmers.gamma.rpc.v1.DisableEmailRecoveryRequest;
import it.chalmers.gamma.rpc.v1.DisableEmailRecoveryResponse;
import it.chalmers.gamma.rpc.v1.DisableTotpRequest;
import it.chalmers.gamma.rpc.v1.DisableTotpResponse;
import it.chalmers.gamma.rpc.v1.EnableEmailRecoveryRequest;
import it.chalmers.gamma.rpc.v1.EnableEmailRecoveryResponse;
import it.chalmers.gamma.rpc.v1.GetRecoveryKeyConfirmationRequest;
import it.chalmers.gamma.rpc.v1.GetRecoveryKeyConfirmationResponse;
import it.chalmers.gamma.rpc.v1.GetRecoveryKeyRequest;
import it.chalmers.gamma.rpc.v1.GetRecoveryKeyResponse;
import it.chalmers.gamma.rpc.v1.GetReplaceLastPasskeyRequest;
import it.chalmers.gamma.rpc.v1.GetReplaceLastPasskeyResponse;
import it.chalmers.gamma.rpc.v1.GetSignInMethodsRequest;
import it.chalmers.gamma.rpc.v1.GetSignInMethodsResponse;
import it.chalmers.gamma.rpc.v1.GetTotpSetupRequest;
import it.chalmers.gamma.rpc.v1.GetTotpSetupResponse;
import it.chalmers.gamma.rpc.v1.RemovePasskeyRequest;
import it.chalmers.gamma.rpc.v1.RemovePasskeyResponse;
import it.chalmers.gamma.rpc.v1.RemovePasswordRequest;
import it.chalmers.gamma.rpc.v1.RemovePasswordResponse;
import it.chalmers.gamma.rpc.v1.ReplaceLastPasskeyRequest;
import it.chalmers.gamma.rpc.v1.ReplaceLastPasskeyResponse;
import it.chalmers.gamma.rpc.v1.SignInMethodsServiceRpc;
import it.chalmers.gamma.rpc.v1.StartTotpSetupRequest;
import it.chalmers.gamma.rpc.v1.StartTotpSetupResponse;
import it.chalmers.gamma.signin.Factor;
import it.chalmers.gamma.signin.SignInSessions;
import it.chalmers.gamma.signin.SignInSettings;
import it.chalmers.gamma.signin.TotpCodes;
import it.chalmers.gamma.signin.TrustedBrowsers;
import it.chalmers.gamma.signin.methods.PendingRecoveryKey.Purpose;
import java.time.Instant;
import java.util.function.Supplier;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Component;

/**
 * The page where people change how they sign in.
 *
 * <p>Setting up an app takes several pages, and so does everything that needs a new recovery key.
 * What is not finished is in the session, see {@link PendingTotp} and {@link PendingRecoveryKey}.
 * Most answers are the page to go to next.
 */
@Component
@Allow(Who.RECENT_MEMBER)
class SignInMethodsRpc implements SignInMethodsServiceRpc {

  private static final String PAGE = "/me/security";
  private static final String REPLACE_LAST_PASSKEY = PAGE + "/passkeys/replace-with-password";
  private static final String TOTP = PAGE + "/totp";
  private static final String RECOVERY_KEY = PAGE + "/recovery-key";
  private static final String TOTP_UNAVAILABLE = PAGE + "?error=totp-unavailable";
  private static final String RECOVERY_KEY_UNAVAILABLE = PAGE + "?error=recovery-key-unavailable";

  private final MySignIn mySignIn;
  private final SignInSettings settings;
  private final SignInSessions sessions;
  private final TrustedBrowsers trustedBrowsers;
  private final Profiles profiles;

  SignInMethodsRpc(
      MySignIn mySignIn,
      SignInSettings settings,
      SignInSessions sessions,
      TrustedBrowsers trustedBrowsers,
      Profiles profiles) {
    this.mySignIn = mySignIn;
    this.settings = settings;
    this.sessions = sessions;
    this.trustedBrowsers = trustedBrowsers;
    this.profiles = profiles;
  }

  @Override
  public GetSignInMethodsResponse getSignInMethods(GetSignInMethodsRequest request) {
    var mine = this.settings.of(Caller.me());
    return GetSignInMethodsResponse.newBuilder()
        .setAdmin(mine.isAdmin())
        .setHasPassword(mine.hasPassword())
        .addAllPasskeys(mine.passkeys().stream().map(SecurityMessages::passkey).toList())
        .setTotpEnabled(mine.hasTotp())
        .setEmailRecovery(mine.emailRecovery())
        .setRecoveryEmailUnverified(mine.recoveryEmailUnverified())
        .setHasRecoveryKey(mine.hasRecoveryKey())
        .setRecoveryKeyCreated(SecurityMessages.date(mine.recoveryKeyCreated()))
        .build();
  }

  // Passkeys and the password

  @Override
  public RemovePasskeyResponse removePasskey(RemovePasskeyRequest request) {
    if (this.mySignIn.removePasskey(request.getCredentialId())) throw signedOut();
    return RemovePasskeyResponse.newBuilder().setLocation(REPLACE_LAST_PASSKEY).build();
  }

  @Override
  public GetReplaceLastPasskeyResponse getReplaceLastPasskey(GetReplaceLastPasskeyRequest request) {
    var mine = this.settings.of(Caller.me());
    if (mine.isAdmin() || mine.passkeys().size() != 1) {
      return GetReplaceLastPasskeyResponse.newBuilder().setLocation(PAGE).build();
    }
    return GetReplaceLastPasskeyResponse.newBuilder()
        .setPasskey(SecurityMessages.passkey(mine.passkeys().getFirst()))
        .setCid(cid())
        .build();
  }

  @Override
  public ReplaceLastPasskeyResponse replaceLastPasskey(ReplaceLastPasskeyRequest request) {
    SecurityMessages.checkNewPassword(request.getNewPassword(), request.getConfirmPassword());
    var password = new NewPassword(request.getNewPassword());
    var start = this.mySignIn.replaceLastPasskey(request.getCredentialId(), password);
    if (start.isEmpty()) return ReplaceLastPasskeyResponse.newBuilder().setLocation(PAGE).build();
    // Otherwise they would be mailed a code as soon as they sign in with the new password.
    this.trustedBrowsers.trust(RpcContext.request(), RpcContext.response(), start.get());
    throw signedOut();
  }

  @Override
  public RemovePasswordResponse removePassword(RemovePasswordRequest request) {
    if (this.mySignIn.removePassword()) throw signedOut();
    return RemovePasswordResponse.newBuilder().setLocation(PAGE + "?error=no-passkey").build();
  }

  // The authenticator app

  @Override
  public StartTotpSetupResponse startTotpSetup(StartTotpSetupRequest request) {
    String next =
        ifTotpIsAllowed(() -> {
          new PendingTotp(TotpCodes.generateSecret(), -1).save();
          PendingRecoveryKey.remove();
          return TOTP;
        });
    return StartTotpSetupResponse.newBuilder().setLocation(next).build();
  }

  @Override
  public GetTotpSetupResponse getTotpSetup(GetTotpSetupRequest request) {
    var response = GetTotpSetupResponse.newBuilder();
    var pending = PendingTotp.find();
    if (pending.isEmpty()) return response.setLocation(PAGE).build();
    if (!this.mySignIn.mayUseTotp()) return response.setLocation(totpUnavailable()).build();
    var secret = pending.get().secret();
    return response
        .setSecret(SecurityMessages.groupsOfFour(secret.value()))
        .setQrCode(QrCodes.of(TotpCodes.otpauthUri(secret, cid())))
        .build();
  }

  @Override
  public ConfirmTotpResponse confirmTotp(ConfirmTotpRequest request) {
    var pending = PendingTotp.find();
    String next =
        pending.isEmpty()
            ? PAGE
            : ifTotpIsAllowed(() -> confirmTotp(pending.get(), request.getCode()));
    return ConfirmTotpResponse.newBuilder().setLocation(next).build();
  }

  private String confirmTotp(PendingTotp pending, String code) {
    var timeStep = TotpCodes.matchingTimeStep(pending.secret(), code, Instant.now());
    if (timeStep.isEmpty()) {
      throw Refusal.field(
          "code",
          "That code wasn't right. Check that the app shows Gamma, wait for a new code and try"
              + " again.");
    }
    var confirmed = new PendingTotp(pending.secret(), timeStep.getAsLong());
    return this.mySignIn.hasRecoveryKey()
        ? enableTotp(confirmed, null)
        : askForRecoveryKeyFirst(confirmed);
  }

  private String enableTotp(PendingTotp totp, @Nullable PendingRecoveryKey newKey) {
    var shownAt = Instant.now();
    var result =
        this.mySignIn.enableTotp(
            totp.secret(), totp.usedTimeStep(), newKey == null ? null : newKey.key());
    return switch (result) {
      case ENABLED -> {
        PendingTotp.remove();
        this.sessions.addFactor(Factor.TOTP, shownAt, RpcContext.request(), RpcContext.response());
        yield PAGE + "?done=totp-enabled";
      }
      case REPLACED -> {
        PendingTotp.remove();
        throw signedOut();
      }
      case NEEDS_RECOVERY_KEY -> askForRecoveryKeyFirst(totp);
      case NOT_ALLOWED -> totpUnavailable();
    };
  }

  private static String askForRecoveryKeyFirst(PendingTotp totp) {
    totp.save();
    PendingRecoveryKey.start(Purpose.ENABLE_TOTP);
    return RECOVERY_KEY;
  }

  @Override
  public CancelTotpSetupResponse cancelTotpSetup(CancelTotpSetupRequest request) {
    PendingTotp.remove();
    return CancelTotpSetupResponse.newBuilder().setLocation(PAGE).build();
  }

  @Override
  public DisableTotpResponse disableTotp(DisableTotpRequest request) {
    this.mySignIn.disableTotp();
    throw signedOut();
  }

  private String ifTotpIsAllowed(Supplier<String> next) {
    return this.mySignIn.mayUseTotp() ? next.get() : totpUnavailable();
  }

  private static String totpUnavailable() {
    PendingTotp.remove();
    return TOTP_UNAVAILABLE;
  }

  // Email recovery and the recovery key

  @Override
  public EnableEmailRecoveryResponse enableEmailRecovery(EnableEmailRecoveryRequest request) {
    String result =
        this.mySignIn.enableEmailRecovery()
            ? "?done=email-recovery-enabled"
            : "?error=recovery-email-unverified";
    return EnableEmailRecoveryResponse.newBuilder().setLocation(PAGE + result).build();
  }

  @Override
  public DisableEmailRecoveryResponse disableEmailRecovery(DisableEmailRecoveryRequest request) {
    String next = startRecoveryKey(Purpose.DISABLE_EMAIL_RECOVERY);
    return DisableEmailRecoveryResponse.newBuilder().setLocation(next).build();
  }

  @Override
  public CreateRecoveryKeyResponse createRecoveryKey(CreateRecoveryKeyRequest request) {
    String next = startRecoveryKey(Purpose.REPLACE);
    return CreateRecoveryKeyResponse.newBuilder().setLocation(next).build();
  }

  private String startRecoveryKey(Purpose purpose) {
    if (!this.mySignIn.mayUseRecoveryKey()) return recoveryKeyUnavailable();
    PendingRecoveryKey.start(purpose);
    return RECOVERY_KEY;
  }

  @Override
  public GetRecoveryKeyResponse getRecoveryKey(GetRecoveryKeyRequest request) {
    var response = GetRecoveryKeyResponse.newBuilder();
    var pending = pendingRecoveryKey();
    if (pending == null) return response.setLocation(PAGE).build();
    String instead = insteadOf(pending.purpose());
    if (instead != null) return response.setLocation(instead).build();
    return response
        .setRecoveryKey(pending.key().formatted())
        .setPurpose(SecurityMessages.purpose(pending.purpose()))
        .build();
  }

  @Override
  public GetRecoveryKeyConfirmationResponse getRecoveryKeyConfirmation(
      GetRecoveryKeyConfirmationRequest request) {
    var response = GetRecoveryKeyConfirmationResponse.newBuilder();
    var pending = pendingRecoveryKey();
    if (pending == null) return response.setLocation(PAGE).build();
    String instead = insteadOf(pending.purpose());
    if (instead != null) response.setLocation(instead);
    return response.build();
  }

  @Override
  public ConfirmRecoveryKeyResponse confirmRecoveryKey(ConfirmRecoveryKeyRequest request) {
    String next = confirmRecoveryKey(request.getRecoveryKey());
    return ConfirmRecoveryKeyResponse.newBuilder().setLocation(next).build();
  }

  private String confirmRecoveryKey(String typed) {
    var pending = pendingRecoveryKey();
    if (pending == null) return PAGE;
    String instead = insteadOf(pending.purpose());
    if (instead != null) return instead;
    SecurityMessages.checkTypedRecoveryKey(pending, typed);
    PendingRecoveryKey.remove();
    return switch (pending.purpose()) {
      case REPLACE ->
          this.mySignIn.replaceRecoveryKey(pending.key())
              ? PAGE + "?done=recovery-key-replaced"
              : recoveryKeyUnavailable();
      case DISABLE_EMAIL_RECOVERY ->
          this.mySignIn.disableEmailRecovery(pending.key())
              ? PAGE + "?done=email-recovery-disabled"
              : recoveryKeyUnavailable();
      case ENABLE_TOTP ->
          PendingTotp.find()
              .filter(PendingTotp::isConfirmed)
              .map(totp -> enableTotp(totp, pending))
              .orElse(PAGE);
      case SIGN_IN_SETUP -> PAGE;
    };
  }

  @Override
  public CancelRecoveryKeyResponse cancelRecoveryKey(CancelRecoveryKeyRequest request) {
    PendingRecoveryKey.remove();
    PendingTotp.remove();
    return CancelRecoveryKeyResponse.newBuilder().setLocation(PAGE).build();
  }

  /** Null if there is none, or if it belongs to {@link SignInSetupRpc}. */
  private static @Nullable PendingRecoveryKey pendingRecoveryKey() {
    return PendingRecoveryKey.find()
        .filter(key -> key.purpose() != Purpose.SIGN_IN_SETUP)
        .orElse(null);
  }

  /** Where to go if they may no longer do what the key is for, or null. */
  private @Nullable String insteadOf(Purpose purpose) {
    if (purpose == Purpose.ENABLE_TOTP) {
      return this.mySignIn.mayUseTotp() ? null : totpUnavailable();
    }
    return this.mySignIn.mayUseRecoveryKey() ? null : recoveryKeyUnavailable();
  }

  private static String recoveryKeyUnavailable() {
    PendingRecoveryKey.remove();
    return RECOVERY_KEY_UNAVAILABLE;
  }

  private String cid() {
    return this.profiles.find(Caller.me()).map(PublicProfile::cid).orElse("");
  }

  private RpcException signedOut() {
    this.sessions.end(RpcContext.request(), RpcContext.response());
    return RpcException.sessionEnded("/login?security-changed");
  }
}
