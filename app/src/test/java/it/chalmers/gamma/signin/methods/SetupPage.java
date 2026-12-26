package it.chalmers.gamma.signin.methods;

import it.chalmers.gamma.rpc.v1.CancelSignInSetupRecoveryKeyRequest;
import it.chalmers.gamma.rpc.v1.CancelSignInSetupRequest;
import it.chalmers.gamma.rpc.v1.ConfirmSignInSetupRecoveryKeyRequest;
import it.chalmers.gamma.rpc.v1.CreateSignInSetupRecoveryKeyRequest;
import it.chalmers.gamma.rpc.v1.FinishSignInSetupRequest;
import it.chalmers.gamma.rpc.v1.GetSignInSetupRecoveryKeyConfirmationRequest;
import it.chalmers.gamma.rpc.v1.GetSignInSetupRecoveryKeyRequest;
import it.chalmers.gamma.rpc.v1.GetSignInSetupRecoveryKeyResponse;
import it.chalmers.gamma.rpc.v1.GetSignInSetupRequest;
import it.chalmers.gamma.rpc.v1.GetSignInSetupResponse;
import it.chalmers.gamma.rpc.v1.SetSignInSetupPasswordRequest;
import it.chalmers.gamma.rpc.v1.SignInSetupServiceRpc;
import it.chalmers.gamma.testing.Browser;

/** What the buttons of {@code /sign-in-setup} do. */
record SetupPage(Browser browser, SignInSetupServiceRpc rpc) {

  static final String PASSWORD = "a brand new password";

  /** Opens the page, which gets the CSRF token that every button sends. */
  SetupPage(Browser browser) {
    this(browser, browser.rpc(SignInSetupServiceRpc.class));
    browser.csrf();
  }

  GetSignInSetupResponse show() {
    return this.rpc.getSignInSetup(GetSignInSetupRequest.getDefaultInstance());
  }

  void setPassword() {
    setPassword(PASSWORD, PASSWORD);
  }

  void setPassword(String password, String again) {
    this.rpc.setSignInSetupPassword(
        SetSignInSetupPasswordRequest.newBuilder()
            .setNewPassword(password)
            .setConfirmPassword(again)
            .build());
  }

  String startRecoveryKey() {
    return this.rpc
        .createSignInSetupRecoveryKey(CreateSignInSetupRecoveryKeyRequest.getDefaultInstance())
        .getLocation();
  }

  GetSignInSetupRecoveryKeyResponse showRecoveryKey() {
    return this.rpc.getSignInSetupRecoveryKey(
        GetSignInSetupRecoveryKeyRequest.getDefaultInstance());
  }

  String askForRecoveryKey() {
    return this.rpc
        .getSignInSetupRecoveryKeyConfirmation(
            GetSignInSetupRecoveryKeyConfirmationRequest.getDefaultInstance())
        .getLocation();
  }

  String confirmRecoveryKey(String typed) {
    return this.rpc
        .confirmSignInSetupRecoveryKey(
            ConfirmSignInSetupRecoveryKeyRequest.newBuilder().setRecoveryKey(typed).build())
        .getLocation();
  }

  /** Creates and saves a recovery key, and returns it. */
  String saveRecoveryKey() {
    startRecoveryKey();
    String key = showRecoveryKey().getRecoveryKey();
    confirmRecoveryKey(key);
    return key;
  }

  String cancelRecoveryKey() {
    return this.rpc
        .cancelSignInSetupRecoveryKey(CancelSignInSetupRecoveryKeyRequest.getDefaultInstance())
        .getLocation();
  }

  void finish() {
    this.rpc.finishSignInSetup(FinishSignInSetupRequest.getDefaultInstance());
  }

  void cancel() {
    this.rpc.cancelSignInSetup(CancelSignInSetupRequest.getDefaultInstance());
  }
}
