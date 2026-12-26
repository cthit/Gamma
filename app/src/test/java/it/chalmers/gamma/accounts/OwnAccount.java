package it.chalmers.gamma.accounts;

import com.google.protobuf.ByteString;
import it.chalmers.gamma.rpc.v1.ChangePasswordRequest;
import it.chalmers.gamma.rpc.v1.ConfirmEmailChangeRequest;
import it.chalmers.gamma.rpc.v1.GetEmailChangeRequest;
import it.chalmers.gamma.rpc.v1.GetEmailChangeResponse;
import it.chalmers.gamma.rpc.v1.GetMeRequest;
import it.chalmers.gamma.rpc.v1.GetMeResponse;
import it.chalmers.gamma.rpc.v1.LoadedProfile;
import it.chalmers.gamma.rpc.v1.MeServiceRpc;
import it.chalmers.gamma.rpc.v1.RemoveAvatarRequest;
import it.chalmers.gamma.rpc.v1.RequestEmailChangeRequest;
import it.chalmers.gamma.rpc.v1.SetAvatarRequest;
import it.chalmers.gamma.rpc.v1.UpdateMeRequest;
import it.chalmers.gamma.testing.Browser;
import it.chalmers.gamma.testing.Picture;

/** What people do with their own account. */
record OwnAccount(MeServiceRpc rpc) {

  OwnAccount(Browser browser) {
    this(browser.rpc(MeServiceRpc.class));
  }

  GetMeResponse show() {
    return this.rpc.getMe(GetMeRequest.getDefaultInstance());
  }

  /** Opens the form of the profile. What it shows is sent along when it is saved. */
  UpdateMeRequest.Builder open() {
    var me = show();
    return UpdateMeRequest.newBuilder()
        .setNick(me.getNick())
        .setFirstName(me.getFirstName())
        .setLastName(me.getLastName())
        .setLanguage(me.getLanguage())
        .setLoaded(
            LoadedProfile.newBuilder()
                .setNick(me.getNick())
                .setFirstName(me.getFirstName())
                .setLastName(me.getLastName())
                .setLanguage(me.getLanguage()));
  }

  void save(UpdateMeRequest.Builder form) {
    this.rpc.updateMe(form.build());
  }

  /** Returns the version of the new avatar. */
  String setAvatar(Picture picture) {
    return this.rpc
        .setAvatar(
            SetAvatarRequest.newBuilder().setImage(ByteString.copyFrom(picture.bytes())).build())
        .getAvatarVersion();
  }

  String removeAvatar() {
    return this.rpc.removeAvatar(RemoveAvatarRequest.getDefaultInstance()).getAvatarVersion();
  }

  void changePassword(String current, String next) {
    changePassword(current, next, next);
  }

  void changePassword(String current, String next, String confirmed) {
    this.rpc.changePassword(
        ChangePasswordRequest.newBuilder()
            .setCurrentPassword(current)
            .setNewPassword(next)
            .setConfirmNewPassword(confirmed)
            .build());
  }

  /** Asks for a link that confirms the new email. */
  void changeEmail(String email, String password) {
    this.rpc.requestEmailChange(
        RequestEmailChangeRequest.newBuilder()
            .setNewEmail(email)
            .setCurrentPassword(password)
            .build());
  }

  GetEmailChangeResponse openEmailLink(String token) {
    return this.rpc.getEmailChange(GetEmailChangeRequest.newBuilder().setToken(token).build());
  }

  String confirmEmail(String token) {
    return this.rpc
        .confirmEmailChange(ConfirmEmailChangeRequest.newBuilder().setToken(token).build())
        .getNewEmail();
  }
}
