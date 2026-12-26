package it.chalmers.gamma.signin.methods;

import it.chalmers.gamma.rpc.v1.CancelRecoveryKeyRequest;
import it.chalmers.gamma.rpc.v1.CancelTotpSetupRequest;
import it.chalmers.gamma.rpc.v1.ConfirmRecoveryKeyRequest;
import it.chalmers.gamma.rpc.v1.ConfirmTotpRequest;
import it.chalmers.gamma.rpc.v1.CreateRecoveryKeyRequest;
import it.chalmers.gamma.rpc.v1.DisableEmailRecoveryRequest;
import it.chalmers.gamma.rpc.v1.DisableTotpRequest;
import it.chalmers.gamma.rpc.v1.EnableEmailRecoveryRequest;
import it.chalmers.gamma.rpc.v1.GetRecoveryKeyConfirmationRequest;
import it.chalmers.gamma.rpc.v1.GetRecoveryKeyRequest;
import it.chalmers.gamma.rpc.v1.GetRecoveryKeyResponse;
import it.chalmers.gamma.rpc.v1.GetReplaceLastPasskeyRequest;
import it.chalmers.gamma.rpc.v1.GetReplaceLastPasskeyResponse;
import it.chalmers.gamma.rpc.v1.GetSignInMethodsRequest;
import it.chalmers.gamma.rpc.v1.GetSignInMethodsResponse;
import it.chalmers.gamma.rpc.v1.GetTotpSetupRequest;
import it.chalmers.gamma.rpc.v1.GetTotpSetupResponse;
import it.chalmers.gamma.rpc.v1.RemovePasskeyRequest;
import it.chalmers.gamma.rpc.v1.RemovePasswordRequest;
import it.chalmers.gamma.rpc.v1.ReplaceLastPasskeyRequest;
import it.chalmers.gamma.rpc.v1.SignInMethodsServiceRpc;
import it.chalmers.gamma.rpc.v1.StartTotpSetupRequest;
import it.chalmers.gamma.testing.Browser;

/** What the buttons of {@code /me/security} do. Most answer with the page to go to. */
record SecurityPage(SignInMethodsServiceRpc rpc) {

  SecurityPage(Browser browser) {
    this(browser.rpc(SignInMethodsServiceRpc.class));
  }

  GetSignInMethodsResponse show() {
    return this.rpc.getSignInMethods(GetSignInMethodsRequest.getDefaultInstance());
  }

  String removePasskey(String credentialId) {
    return this.rpc
        .removePasskey(RemovePasskeyRequest.newBuilder().setCredentialId(credentialId).build())
        .getLocation();
  }

  GetReplaceLastPasskeyResponse showReplaceLastPasskey() {
    return this.rpc.getReplaceLastPasskey(GetReplaceLastPasskeyRequest.getDefaultInstance());
  }

  String replaceLastPasskey(String credentialId, String password) {
    return replaceLastPasskey(credentialId, password, password);
  }

  String replaceLastPasskey(String credentialId, String password, String again) {
    return this.rpc
        .replaceLastPasskey(
            ReplaceLastPasskeyRequest.newBuilder()
                .setCredentialId(credentialId)
                .setNewPassword(password)
                .setConfirmPassword(again)
                .build())
        .getLocation();
  }

  String removePassword() {
    return this.rpc.removePassword(RemovePasswordRequest.getDefaultInstance()).getLocation();
  }

  String startApp() {
    return this.rpc.startTotpSetup(StartTotpSetupRequest.getDefaultInstance()).getLocation();
  }

  GetTotpSetupResponse showApp() {
    return this.rpc.getTotpSetup(GetTotpSetupRequest.getDefaultInstance());
  }

  /** The key that the user types in, or scans with, the app. */
  String newAppSecret() {
    startApp();
    return showApp().getSecret();
  }

  String confirmApp(String code) {
    return this.rpc
        .confirmTotp(ConfirmTotpRequest.newBuilder().setCode(code).build())
        .getLocation();
  }

  String cancelApp() {
    return this.rpc.cancelTotpSetup(CancelTotpSetupRequest.getDefaultInstance()).getLocation();
  }

  void removeApp() {
    this.rpc.disableTotp(DisableTotpRequest.getDefaultInstance());
  }

  String startRecoveryKey() {
    return this.rpc.createRecoveryKey(CreateRecoveryKeyRequest.getDefaultInstance()).getLocation();
  }

  String turnOffEmailRecovery() {
    return this.rpc
        .disableEmailRecovery(DisableEmailRecoveryRequest.getDefaultInstance())
        .getLocation();
  }

  String turnOnEmailRecovery() {
    return this.rpc
        .enableEmailRecovery(EnableEmailRecoveryRequest.getDefaultInstance())
        .getLocation();
  }

  GetRecoveryKeyResponse showRecoveryKey() {
    return this.rpc.getRecoveryKey(GetRecoveryKeyRequest.getDefaultInstance());
  }

  /** Where the page that asks for the key sends the user, or nothing when it may be shown. */
  String askForRecoveryKey() {
    return this.rpc
        .getRecoveryKeyConfirmation(GetRecoveryKeyConfirmationRequest.getDefaultInstance())
        .getLocation();
  }

  String confirmRecoveryKey(String typed) {
    return this.rpc
        .confirmRecoveryKey(ConfirmRecoveryKeyRequest.newBuilder().setRecoveryKey(typed).build())
        .getLocation();
  }

  String cancelRecoveryKey() {
    return this.rpc.cancelRecoveryKey(CancelRecoveryKeyRequest.getDefaultInstance()).getLocation();
  }
}
