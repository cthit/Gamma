package it.chalmers.gamma.adapter.primary.rpc.security;

import it.chalmers.gamma.adapter.primary.rpc.RpcContext;
import it.chalmers.gamma.adapter.primary.rpc.RpcException;
import it.chalmers.gamma.adapter.primary.rpc.security.PendingRecoveryKey.Purpose;
import it.chalmers.gamma.app.signin.SignInMethodsFacade;
import it.chalmers.gamma.app.signin.SignInMethodsFacade.LastSignInMethodException;
import it.chalmers.gamma.app.signin.SignInMethodsFacade.NotLastPasskeyException;
import it.chalmers.gamma.app.signin.SignInMethodsFacade.PasswordUnavailableException;
import it.chalmers.gamma.app.signin.SignInMethodsFacade.RecoveryEmailUnverifiedException;
import it.chalmers.gamma.app.signin.SignInMethodsFacade.RecoveryKeyRequiredException;
import it.chalmers.gamma.app.signin.SignInMethodsFacade.RecoveryKeyUnavailableException;
import it.chalmers.gamma.app.signin.SignInMethodsFacade.TotpUnavailableException;
import it.chalmers.gamma.app.signin.SignInSettings;
import it.chalmers.gamma.app.signin.TotpCodes;
import it.chalmers.gamma.app.signin.domain.TotpSecret;
import it.chalmers.gamma.app.user.PublicProfile;
import it.chalmers.gamma.app.user.PublicProfiles;
import it.chalmers.gamma.app.user.domain.SessionStart;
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
import it.chalmers.gamma.security.authentication.AuthenticationExtractor;
import it.chalmers.gamma.security.authentication.UserAuthentication;
import it.chalmers.gamma.security.signin.CurrentSignIn;
import it.chalmers.gamma.security.signin.SignInFactors;
import it.chalmers.gamma.security.signin.TrustedBrowsers;
import jakarta.servlet.http.HttpSession;
import java.time.Instant;
import java.util.Optional;
import java.util.OptionalLong;
import org.springframework.stereotype.Component;

@Component
public class SignInMethodsRpc implements SignInMethodsServiceRpc {

  static final String PAGE = "/me/security";
  static final String REPLACE_LAST_PASSKEY = PAGE + "/passkeys/replace-with-password";
  static final String TOTP = PAGE + "/totp";
  static final String RECOVERY_KEY = PAGE + "/recovery-key";
  static final String SIGNED_OUT = "/login?security-changed";

  static final String TOTP_UNAVAILABLE = PAGE + "?error=totp-unavailable";
  static final String RECOVERY_KEY_UNAVAILABLE = PAGE + "?error=recovery-key-unavailable";

  private final SignInSettings settings;
  private final SignInMethodsFacade signInMethodsFacade;
  private final CurrentSignIn currentSignIn;
  private final TrustedBrowsers trustedBrowsers;
  private final PublicProfiles profiles;

  public SignInMethodsRpc(
      SignInMethodsFacade signInMethodsFacade,
      SignInSettings settings,
      CurrentSignIn currentSignIn,
      TrustedBrowsers trustedBrowsers,
      PublicProfiles profiles) {
    this.signInMethodsFacade = signInMethodsFacade;
    this.settings = settings;
    this.currentSignIn = currentSignIn;
    this.trustedBrowsers = trustedBrowsers;
    this.profiles = profiles;
  }

  private String cid() {
    return signedInUser()
        .flatMap(user -> this.profiles.publicProfile(user.userId()))
        .map(PublicProfile::cid)
        .orElse("");
  }

  @Override
  public GetSignInMethodsResponse getSignInMethods(GetSignInMethodsRequest request) {
    var methods = settings.mine();
    return GetSignInMethodsResponse.newBuilder()
        .setAdmin(methods.isAdmin())
        .setHasPassword(methods.hasPassword())
        .addAllPasskeys(methods.passkeys().stream().map(SecurityMessages::passkey).toList())
        .setTotpEnabled(methods.totpEnabled())
        .setEmailRecovery(methods.emailRecovery())
        .setRecoveryEmailUnverified(methods.recoveryEmailUnverified())
        .setHasRecoveryKey(methods.hasRecoveryKey())
        .setRecoveryKeyCreated(
            SecurityMessages.date(methods.recoveryKeyCreatedAt(), SecurityMessages.DATE))
        .build();
  }

  @Override
  public RemovePasskeyResponse removePasskey(RemovePasskeyRequest request) {
    try {
      this.signInMethodsFacade.removePasskey(request.getCredentialId());
    } catch (LastSignInMethodException e) {
      return RemovePasskeyResponse.newBuilder().setLocation(REPLACE_LAST_PASSKEY).build();
    }
    throw signedOutAfterChange();
  }

  @Override
  public GetReplaceLastPasskeyResponse getReplaceLastPasskey(GetReplaceLastPasskeyRequest request) {
    var methods = settings.mine();
    if (methods.isAdmin() || methods.passkeys().size() != 1) {
      return GetReplaceLastPasskeyResponse.newBuilder().setLocation(PAGE).build();
    }
    return GetReplaceLastPasskeyResponse.newBuilder()
        .setPasskey(SecurityMessages.passkey(methods.passkeys().getFirst()))
        .setCid(cid())
        .build();
  }

  @Override
  public ReplaceLastPasskeyResponse replaceLastPasskey(ReplaceLastPasskeyRequest request) {
    SecurityMessages.checkNewPassword(request.getNewPassword(), request.getConfirmPassword());
    signedInUser().orElseThrow(() -> RpcException.permissionDenied("Sign in first."));
    SessionStart replacement;
    try {
      replacement =
          this.signInMethodsFacade.replaceLastPasskeyWithPassword(
              request.getCredentialId(), request.getNewPassword());
    } catch (NotLastPasskeyException | PasswordUnavailableException e) {
      return ReplaceLastPasskeyResponse.newBuilder().setLocation(PAGE).build();
    }

    this.trustedBrowsers.trust(RpcContext.request(), RpcContext.response(), replacement);
    throw signedOutAfterChange();
  }

  @Override
  public RemovePasswordResponse removePassword(RemovePasswordRequest request) {
    try {
      this.signInMethodsFacade.removePassword();
    } catch (LastSignInMethodException e) {
      return RemovePasswordResponse.newBuilder().setLocation(PAGE + "?error=no-passkey").build();
    }
    throw signedOutAfterChange();
  }

  @Override
  public StartTotpSetupResponse startTotpSetup(StartTotpSetupRequest request) {
    HttpSession session = session();
    TotpSecret secret;
    try {
      secret = this.signInMethodsFacade.startTotpSetup();
    } catch (TotpUnavailableException e) {
      return StartTotpSetupResponse.newBuilder().setLocation(totpUnavailable(session)).build();
    }
    PendingTotp.save(session, new PendingTotp(secret, -1));
    PendingRecoveryKey.clear(session);
    return StartTotpSetupResponse.newBuilder().setLocation(TOTP).build();
  }

  @Override
  public GetTotpSetupResponse getTotpSetup(GetTotpSetupRequest request) {
    HttpSession session = session();
    Optional<PendingTotp> pending = PendingTotp.get(session);
    if (pending.isEmpty()) {
      return GetTotpSetupResponse.newBuilder().setLocation(PAGE).build();
    }
    if (!this.signInMethodsFacade.canUseTotp()) {
      return GetTotpSetupResponse.newBuilder().setLocation(totpUnavailable(session)).build();
    }

    String cid = cid();
    TotpSecret secret = pending.get().secret();
    return GetTotpSetupResponse.newBuilder()
        .setSecret(SecurityMessages.groupsOfFour(secret.value()))
        .setQrCode(QrCodes.of(TotpCodes.otpauthUri(secret, cid)))
        .build();
  }

  @Override
  public ConfirmTotpResponse confirmTotp(ConfirmTotpRequest request) {
    HttpSession session = session();
    Optional<PendingTotp> pending = PendingTotp.get(session);
    if (pending.isEmpty()) {
      return ConfirmTotpResponse.newBuilder().setLocation(PAGE).build();
    }
    if (!this.signInMethodsFacade.canUseTotp()) {
      return ConfirmTotpResponse.newBuilder().setLocation(totpUnavailable(session)).build();
    }

    OptionalLong timeStep =
        this.signInMethodsFacade.checkTotpCode(pending.get().secret(), request.getCode());
    if (timeStep.isEmpty()) {
      throw RpcException.invalidField(
          "code",
          "That code wasn't right. Check that the app shows Gamma, wait for a new code and try"
              + " again.");
    }

    PendingTotp confirmed = new PendingTotp(pending.get().secret(), timeStep.getAsLong());
    if (this.signInMethodsFacade.totpSetupNeedsRecoveryKey()) {
      PendingTotp.save(session, confirmed);
      PendingRecoveryKey.start(session, Purpose.ENABLE_TOTP);
      return ConfirmTotpResponse.newBuilder().setLocation(RECOVERY_KEY).build();
    }

    return ConfirmTotpResponse.newBuilder()
        .setLocation(enableTotp(confirmed, null, session))
        .build();
  }

  @Override
  public CancelTotpSetupResponse cancelTotpSetup(CancelTotpSetupRequest request) {
    HttpSession session = session();
    PendingTotp.clear(session);
    if (PendingRecoveryKey.get(session)
        .filter(pending -> pending.purpose() == Purpose.ENABLE_TOTP)
        .isPresent()) {
      PendingRecoveryKey.clear(session);
    }
    return CancelTotpSetupResponse.newBuilder().setLocation(PAGE).build();
  }

  @Override
  public DisableTotpResponse disableTotp(DisableTotpRequest request) {
    this.signInMethodsFacade.disableTotp();
    throw signedOutAfterChange();
  }

  @Override
  public CreateRecoveryKeyResponse createRecoveryKey(CreateRecoveryKeyRequest request) {
    return CreateRecoveryKeyResponse.newBuilder()
        .setLocation(startRecoveryKey(Purpose.REPLACE))
        .build();
  }

  @Override
  public DisableEmailRecoveryResponse disableEmailRecovery(DisableEmailRecoveryRequest request) {
    return DisableEmailRecoveryResponse.newBuilder()
        .setLocation(startRecoveryKey(Purpose.DISABLE_EMAIL_RECOVERY))
        .build();
  }

  @Override
  public EnableEmailRecoveryResponse enableEmailRecovery(EnableEmailRecoveryRequest request) {
    String location;
    try {
      this.signInMethodsFacade.enableEmailRecovery();
      location = PAGE + "?done=email-recovery-enabled";
    } catch (RecoveryEmailUnverifiedException e) {
      location = PAGE + "?error=recovery-email-unverified";
    }
    return EnableEmailRecoveryResponse.newBuilder().setLocation(location).build();
  }

  @Override
  public GetRecoveryKeyResponse getRecoveryKey(GetRecoveryKeyRequest request) {
    HttpSession session = session();
    Optional<PendingRecoveryKey> pending = pendingRecoveryKey(session);
    if (pending.isEmpty()) {
      return GetRecoveryKeyResponse.newBuilder().setLocation(PAGE).build();
    }
    if (!allowed(pending.get().purpose())) {
      return GetRecoveryKeyResponse.newBuilder()
          .setLocation(unavailable(session, pending.get().purpose()))
          .build();
    }
    return GetRecoveryKeyResponse.newBuilder()
        .setRecoveryKey(pending.get().key().formatted())
        .setPurpose(SecurityMessages.purpose(pending.get().purpose()))
        .build();
  }

  @Override
  public GetRecoveryKeyConfirmationResponse getRecoveryKeyConfirmation(
      GetRecoveryKeyConfirmationRequest request) {
    HttpSession session = session();
    Optional<PendingRecoveryKey> pending = pendingRecoveryKey(session);
    if (pending.isEmpty()) {
      return GetRecoveryKeyConfirmationResponse.newBuilder().setLocation(PAGE).build();
    }
    if (!allowed(pending.get().purpose())) {
      return GetRecoveryKeyConfirmationResponse.newBuilder()
          .setLocation(unavailable(session, pending.get().purpose()))
          .build();
    }
    return GetRecoveryKeyConfirmationResponse.getDefaultInstance();
  }

  @Override
  public ConfirmRecoveryKeyResponse confirmRecoveryKey(ConfirmRecoveryKeyRequest request) {
    HttpSession session = session();
    Optional<PendingRecoveryKey> pending = pendingRecoveryKey(session);
    if (pending.isEmpty()) {
      return confirmed(PAGE);
    }
    PendingRecoveryKey key = pending.get();
    if (!allowed(key.purpose())) {
      return confirmed(unavailable(session, key.purpose()));
    }
    if (!key.matches(request.getRecoveryKey())) {
      throw RpcException.invalidField(
          "recoveryKey",
          "That isn't the recovery key. Check what you saved, or go back to see it again.");
    }

    PendingRecoveryKey.clear(session);
    return confirmed(
        switch (key.purpose()) {
          case REPLACE -> {
            try {
              this.signInMethodsFacade.replaceRecoveryKey(key.key());
            } catch (RecoveryKeyUnavailableException e) {
              yield unavailable(session, key.purpose());
            }
            yield PAGE + "?done=recovery-key-replaced";
          }
          case DISABLE_EMAIL_RECOVERY -> {
            try {
              this.signInMethodsFacade.disableEmailRecovery(key.key());
            } catch (RecoveryKeyUnavailableException e) {
              yield unavailable(session, key.purpose());
            }
            yield PAGE + "?done=email-recovery-disabled";
          }
          case ENABLE_TOTP -> {
            Optional<PendingTotp> totp = PendingTotp.get(session).filter(PendingTotp::confirmed);
            if (totp.isEmpty()) {
              yield PAGE;
            }
            yield enableTotp(totp.get(), key, session);
          }
          case SIGN_IN_SETUP -> PAGE;
        });
  }

  @Override
  public CancelRecoveryKeyResponse cancelRecoveryKey(CancelRecoveryKeyRequest request) {
    HttpSession session = session();
    PendingRecoveryKey.clear(session);
    PendingTotp.clear(session);
    return CancelRecoveryKeyResponse.newBuilder().setLocation(PAGE).build();
  }

  private static ConfirmRecoveryKeyResponse confirmed(String location) {
    return ConfirmRecoveryKeyResponse.newBuilder().setLocation(location).build();
  }

  private String startRecoveryKey(Purpose purpose) {
    HttpSession session = session();
    if (!this.signInMethodsFacade.canUseRecoveryKey()) {
      return unavailable(session, purpose);
    }
    PendingRecoveryKey.start(session, purpose);
    return RECOVERY_KEY;
  }

  private String enableTotp(PendingTotp totp, PendingRecoveryKey key, HttpSession session) {
    Instant verifiedAt = Instant.now();
    boolean replaced;
    try {
      replaced =
          this.signInMethodsFacade.enableTotp(
              totp.secret(), totp.usedTimeStep(), key == null ? null : key.key());
    } catch (RecoveryKeyRequiredException e) {
      PendingTotp.save(session, totp);
      PendingRecoveryKey.start(session, Purpose.ENABLE_TOTP);
      return RECOVERY_KEY;
    } catch (TotpUnavailableException e) {
      return totpUnavailable(session);
    }
    PendingTotp.clear(session);

    if (replaced) {
      throw signedOutAfterChange();
    }

    this.currentSignIn.addFactor(
        RpcContext.request(), RpcContext.response(), SignInFactors.TOTP, verifiedAt);
    return PAGE + "?done=totp-enabled";
  }

  private static Optional<PendingRecoveryKey> pendingRecoveryKey(HttpSession session) {
    return PendingRecoveryKey.get(session).filter(key -> key.purpose() != Purpose.SIGN_IN_SETUP);
  }

  private boolean allowed(Purpose purpose) {
    return switch (purpose) {
      case REPLACE, DISABLE_EMAIL_RECOVERY -> this.signInMethodsFacade.canUseRecoveryKey();
      case ENABLE_TOTP -> this.signInMethodsFacade.canUseTotp();
      case SIGN_IN_SETUP -> false;
    };
  }

  private static String unavailable(HttpSession session, Purpose purpose) {
    if (purpose == Purpose.ENABLE_TOTP) {
      return totpUnavailable(session);
    }
    PendingRecoveryKey.clear(session);
    return RECOVERY_KEY_UNAVAILABLE;
  }

  private static String totpUnavailable(HttpSession session) {
    PendingTotp.clear(session);
    if (PendingRecoveryKey.get(session)
        .filter(pending -> pending.purpose() == Purpose.ENABLE_TOTP)
        .isPresent()) {
      PendingRecoveryKey.clear(session);
    }
    return TOTP_UNAVAILABLE;
  }

  private RpcException signedOutAfterChange() {
    this.currentSignIn.end(RpcContext.request(), RpcContext.response());
    return RpcException.sessionEnded(SIGNED_OUT);
  }

  private static HttpSession session() {
    return RpcContext.request().getSession();
  }

  private static Optional<UserAuthentication> signedInUser() {
    return AuthenticationExtractor.getAuthentication() instanceof UserAuthentication user
        ? Optional.of(user)
        : Optional.empty();
  }
}
