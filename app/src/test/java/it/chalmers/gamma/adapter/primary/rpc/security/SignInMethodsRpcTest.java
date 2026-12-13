package it.chalmers.gamma.adapter.primary.rpc.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import it.chalmers.gamma.adapter.primary.rpc.RpcCode;
import it.chalmers.gamma.adapter.primary.rpc.RpcException;
import it.chalmers.gamma.adapter.primary.rpc.security.PendingRecoveryKey.Purpose;
import it.chalmers.gamma.app.authentication.AccessGuard;
import it.chalmers.gamma.app.common.Email;
import it.chalmers.gamma.app.signin.SignInMethodsFacade;
import it.chalmers.gamma.app.signin.SignInSettings;
import it.chalmers.gamma.app.signin.TotpCodes;
import it.chalmers.gamma.app.signin.domain.Passkey;
import it.chalmers.gamma.app.signin.domain.RecoveryKey;
import it.chalmers.gamma.app.signin.domain.TotpSecret;
import it.chalmers.gamma.app.user.domain.AcceptanceYear;
import it.chalmers.gamma.app.user.domain.Cid;
import it.chalmers.gamma.app.user.domain.FirstName;
import it.chalmers.gamma.app.user.domain.GammaUser;
import it.chalmers.gamma.app.user.domain.Language;
import it.chalmers.gamma.app.user.domain.LastName;
import it.chalmers.gamma.app.user.domain.Nick;
import it.chalmers.gamma.app.user.domain.SessionStart;
import it.chalmers.gamma.app.user.domain.UserExtended;
import it.chalmers.gamma.app.user.domain.UserId;
import it.chalmers.gamma.rpc.v1.CancelTotpSetupRequest;
import it.chalmers.gamma.rpc.v1.ConfirmRecoveryKeyRequest;
import it.chalmers.gamma.rpc.v1.ConfirmTotpRequest;
import it.chalmers.gamma.rpc.v1.FieldViolations;
import it.chalmers.gamma.rpc.v1.GetRecoveryKeyConfirmationRequest;
import it.chalmers.gamma.rpc.v1.GetRecoveryKeyRequest;
import it.chalmers.gamma.rpc.v1.GetTotpSetupRequest;
import it.chalmers.gamma.rpc.v1.Redirect;
import it.chalmers.gamma.rpc.v1.RemovePasskeyRequest;
import it.chalmers.gamma.rpc.v1.ReplaceLastPasskeyRequest;
import it.chalmers.gamma.rpc.v1.StartTotpSetupRequest;
import it.chalmers.gamma.security.authentication.AuthenticationExtractor;
import it.chalmers.gamma.security.authentication.UserAuthentication;
import it.chalmers.gamma.security.signin.CurrentSignIn;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.OptionalLong;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

class SignInMethodsRpcTest {

  private final MockHttpSession session = new MockHttpSession();
  private final FakeFacade facade = new FakeFacade();
  private final List<String> calls = new ArrayList<>();
  private final SignInMethodsRpc rpc =
      new SignInMethodsRpc(
          this.facade,
          new SignInSettings(
              new AccessGuard(new AuthenticationExtractor(), null),
              user ->
                  new SignInSettings.Details(
                      true,
                      List.of(new Passkey("abc", "Phone", Instant.now(), null)),
                      false,
                      true,
                      false,
                      null,
                      false)),
          new CurrentSignIn() {
            @Override
            public void end(HttpServletRequest request, HttpServletResponse response) {
              calls.add("end");
            }

            @Override
            public void addFactor(
                HttpServletRequest request,
                HttpServletResponse response,
                String factor,
                Instant verifiedAt) {
              calls.add("addFactor " + factor);
            }
          },
          null);

  @BeforeEach
  void setUp() {
    MockHttpServletRequest request = new MockHttpServletRequest("POST", "/rpc/x");
    request.setSession(this.session);
    RequestContextHolder.setRequestAttributes(
        new ServletRequestAttributes(request, new MockHttpServletResponse()));
    signInAs(UUID.randomUUID());
  }

  @AfterEach
  void tearDown() {
    RequestContextHolder.resetRequestAttributes();
    SecurityContextHolder.clearContext();
  }

  @Test
  void showsNoAuthenticatorAppSecretUnlessASetupWasStartedInThisSession() {
    var response = this.rpc.getTotpSetup(GetTotpSetupRequest.getDefaultInstance());

    assertEquals("/me/security", response.getLocation());
    assertEquals("", response.getSecret());
    assertFalse(response.hasQrCode());
  }

  @Test
  void showsTheSecretThatWasStartedInTheSession() {
    assertEquals(
        "/me/security/totp",
        this.rpc.startTotpSetup(StartTotpSetupRequest.getDefaultInstance()).getLocation());

    var response = this.rpc.getTotpSetup(GetTotpSetupRequest.getDefaultInstance());

    String secret = PendingTotp.get(this.session).orElseThrow().secret().value();
    assertEquals(secret, response.getSecret().replace(" ", ""));
    assertTrue(response.getQrCode().getSize() > 0);
    assertFalse(response.getQrCode().getPath().isEmpty());
  }

  @Test
  void cancellingTheSetupForgetsTheSecret() {
    this.rpc.startTotpSetup(StartTotpSetupRequest.getDefaultInstance());
    assertTrue(PendingTotp.get(this.session).isPresent());

    assertEquals(
        "/me/security",
        this.rpc.cancelTotpSetup(CancelTotpSetupRequest.getDefaultInstance()).getLocation());

    assertTrue(PendingTotp.get(this.session).isEmpty());
    var response = this.rpc.getTotpSetup(GetTotpSetupRequest.getDefaultInstance());
    assertEquals("/me/security", response.getLocation());
    assertEquals("", response.getSecret());
  }

  @Test
  void ignoresASetupThatAnotherUserStartedInTheSession() {
    this.rpc.startTotpSetup(StartTotpSetupRequest.getDefaultInstance());
    signInAs(UUID.randomUUID());

    var response = this.rpc.getTotpSetup(GetTotpSetupRequest.getDefaultInstance());

    assertEquals("/me/security", response.getLocation());
    assertTrue(PendingTotp.get(this.session).isEmpty());
  }

  @Test
  void aWrongCodeIsAnErrorOfTheCodeField() {
    this.rpc.startTotpSetup(StartTotpSetupRequest.getDefaultInstance());

    RpcException error =
        assertThrows(
            RpcException.class,
            () -> this.rpc.confirmTotp(ConfirmTotpRequest.newBuilder().setCode("000000").build()));

    assertEquals(RpcCode.INVALID_ARGUMENT, error.code());
    assertEquals(
        "code", ((FieldViolations) error.details().getFirst()).getViolations(0).getField());
    assertFalse(PendingTotp.get(this.session).orElseThrow().confirmed());
  }

  @Test
  void aConfirmedCodeAsksForARecoveryKeyFirstWhenThereIsNone() {
    this.rpc.startTotpSetup(StartTotpSetupRequest.getDefaultInstance());
    this.facade.needsRecoveryKey = true;

    var response = this.rpc.confirmTotp(ConfirmTotpRequest.newBuilder().setCode("123456").build());

    assertEquals("/me/security/recovery-key", response.getLocation());
    assertTrue(PendingTotp.get(this.session).orElseThrow().confirmed());
    assertEquals(Purpose.ENABLE_TOTP, PendingRecoveryKey.get(this.session).orElseThrow().purpose());
    assertNull(this.facade.enabledTotp);
  }

  @Test
  void aConfirmedCodeEnablesTheSecretOfTheSessionAndAddsTheFactor() {
    this.rpc.startTotpSetup(StartTotpSetupRequest.getDefaultInstance());
    TotpSecret secret = PendingTotp.get(this.session).orElseThrow().secret();

    var response = this.rpc.confirmTotp(ConfirmTotpRequest.newBuilder().setCode("123456").build());

    assertEquals("/me/security?done=totp-enabled", response.getLocation());
    assertEquals(secret, this.facade.enabledTotp);
    assertTrue(PendingTotp.get(this.session).isEmpty());
    assertEquals(List.of("addFactor FACTOR_TOTP"), this.calls);
  }

  @Test
  void aSetupThatIsNoLongerAllowedIsDropped() {
    this.rpc.startTotpSetup(StartTotpSetupRequest.getDefaultInstance());
    this.facade.canUseTotp = false;

    var response = this.rpc.confirmTotp(ConfirmTotpRequest.newBuilder().setCode("123456").build());

    assertEquals("/me/security?error=totp-unavailable", response.getLocation());
    assertTrue(PendingTotp.get(this.session).isEmpty());
    assertNull(this.facade.enabledTotp);
  }

  @Test
  void savesOnlyTheRecoveryKeyOfTheSessionOnceTypedBack() {
    PendingRecoveryKey pending = PendingRecoveryKey.start(this.session, Purpose.REPLACE);
    RecoveryKey other = RecoveryKey.generate();

    RpcException error =
        assertThrows(
            RpcException.class,
            () ->
                this.rpc.confirmRecoveryKey(
                    ConfirmRecoveryKeyRequest.newBuilder()
                        .setRecoveryKey(other.formatted())
                        .build()));
    assertEquals(
        "recoveryKey", ((FieldViolations) error.details().getFirst()).getViolations(0).getField());
    assertNull(this.facade.savedRecoveryKey);

    var response =
        this.rpc.confirmRecoveryKey(
            ConfirmRecoveryKeyRequest.newBuilder()
                .setRecoveryKey(pending.key().formatted().toLowerCase())
                .build());

    assertEquals("/me/security?done=recovery-key-replaced", response.getLocation());
    assertEquals(pending.key(), this.facade.savedRecoveryKey);
    assertTrue(PendingRecoveryKey.get(this.session).isEmpty());
  }

  @Test
  void aRecoveryKeyOfSettingUpSignInIsNotShownHere() {
    PendingRecoveryKey.start(this.session, Purpose.SIGN_IN_SETUP);

    assertEquals(
        "/me/security",
        this.rpc.getRecoveryKey(GetRecoveryKeyRequest.getDefaultInstance()).getLocation());
    assertEquals(
        "/me/security",
        this.rpc
            .getRecoveryKeyConfirmation(GetRecoveryKeyConfirmationRequest.getDefaultInstance())
            .getLocation());
  }

  @Test
  void anAdminIsToldTheyCantUseARecoveryKey() {
    PendingRecoveryKey.start(this.session, Purpose.REPLACE);
    this.facade.canUseRecoveryKey = false;

    var response = this.rpc.getRecoveryKey(GetRecoveryKeyRequest.getDefaultInstance());

    assertEquals("/me/security?error=recovery-key-unavailable", response.getLocation());
    assertEquals("", response.getRecoveryKey());
    assertTrue(PendingRecoveryKey.get(this.session).isEmpty());
  }

  @Test
  void removingAPasskeySignsOut() {
    RpcException error =
        assertThrows(
            RpcException.class,
            () ->
                this.rpc.removePasskey(
                    RemovePasskeyRequest.newBuilder().setCredentialId("abc").build()));

    Redirect redirect = (Redirect) error.details().getFirst();
    assertEquals("/login?security-changed", redirect.getLocation());
    assertTrue(redirect.getSessionEnded());
    assertEquals(List.of("end"), this.calls);
  }

  @Test
  void theLastPasskeyIsReplacedWithAPasswordInstead() {
    this.facade.lastSignInMethod = true;

    var response =
        this.rpc.removePasskey(RemovePasskeyRequest.newBuilder().setCredentialId("abc").build());

    assertEquals("/me/security/passkeys/replace-with-password", response.getLocation());
    assertTrue(this.calls.isEmpty());
  }

  @Test
  void theNewPasswordMustBeLongEnoughAndConfirmed() {
    RpcException tooShort =
        assertThrows(
            RpcException.class,
            () ->
                this.rpc.replaceLastPasskey(
                    ReplaceLastPasskeyRequest.newBuilder()
                        .setCredentialId("abc")
                        .setNewPassword("short")
                        .setConfirmPassword("short")
                        .build()));
    assertEquals(
        "newPassword",
        ((FieldViolations) tooShort.details().getFirst()).getViolations(0).getField());

    RpcException different =
        assertThrows(
            RpcException.class,
            () ->
                this.rpc.replaceLastPasskey(
                    ReplaceLastPasskeyRequest.newBuilder()
                        .setCredentialId("abc")
                        .setNewPassword("Long-enough-password")
                        .setConfirmPassword("Something-else-1234")
                        .build()));
    assertEquals(
        "confirmPassword",
        ((FieldViolations) different.details().getFirst()).getViolations(0).getField());
    assertNull(this.facade.replacedWith);
  }

  private static void signInAs(UUID id) {
    GammaUser user =
        new GammaUser(
            new UserId(id),
            new Cid("jhalpert"),
            new Nick("Jim"),
            new FirstName("Jim"),
            new LastName("Halpert"),
            new AcceptanceYear(2020),
            Language.EN,
            new UserExtended(new Email("jim@example.com"), 1, false, null));
    var token = UsernamePasswordAuthenticationToken.authenticated(id.toString(), null, List.of());
    token.setDetails(new UserAuthentication(user, false));
    SecurityContextHolder.getContext().setAuthentication(token);
  }

  private static class FakeFacade extends SignInMethodsFacade {

    boolean canUseTotp = true;
    boolean canUseRecoveryKey = true;
    boolean needsRecoveryKey = false;
    boolean lastSignInMethod = false;
    TotpSecret enabledTotp;
    RecoveryKey savedRecoveryKey;
    String replacedWith;

    FakeFacade() {
      super(null, null, null, null, null, null, null, null, null, null, null);
    }

    @Override
    public TotpSecret startTotpSetup() {
      return TotpCodes.generateSecret();
    }

    @Override
    public boolean canUseTotp() {
      return this.canUseTotp;
    }

    @Override
    public boolean canUseRecoveryKey() {
      return this.canUseRecoveryKey;
    }

    @Override
    public OptionalLong checkTotpCode(TotpSecret secret, String code) {
      return "123456".equals(code)
          ? OptionalLong.of(TotpCodes.timeStep(Instant.now()))
          : OptionalLong.empty();
    }

    @Override
    public boolean totpSetupNeedsRecoveryKey() {
      return this.needsRecoveryKey;
    }

    @Override
    public boolean enableTotp(TotpSecret secret, long usedTimeStep, RecoveryKey newRecoveryKey) {
      this.enabledTotp = secret;
      return false;
    }

    @Override
    public void removePasskey(String credentialId) throws LastSignInMethodException {
      if (this.lastSignInMethod) {
        throw new LastSignInMethodException();
      }
    }

    @Override
    public SessionStart replaceLastPasskeyWithPassword(String credentialId, String newPassword) {
      this.replacedWith = newPassword;
      return SessionStart.newAccount(UserId.generate());
    }

    @Override
    public void replaceRecoveryKey(RecoveryKey key) {
      this.savedRecoveryKey = key;
    }
  }
}
