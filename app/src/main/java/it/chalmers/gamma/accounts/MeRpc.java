package it.chalmers.gamma.accounts;

import it.chalmers.gamma.access.Caller;
import it.chalmers.gamma.groups.GroupSummary;
import it.chalmers.gamma.groups.GroupYears;
import it.chalmers.gamma.groups.MembershipQueries;
import it.chalmers.gamma.groups.MembershipQueries.Membership;
import it.chalmers.gamma.images.ImageFile;
import it.chalmers.gamma.images.ImageService;
import it.chalmers.gamma.images.ImageUri;
import it.chalmers.gamma.people.Language;
import it.chalmers.gamma.people.NewPassword;
import it.chalmers.gamma.people.Person;
import it.chalmers.gamma.people.PersonRules;
import it.chalmers.gamma.platform.Email;
import it.chalmers.gamma.platform.FieldErrors;
import it.chalmers.gamma.platform.Refusal;
import it.chalmers.gamma.platform.rpc.Allow;
import it.chalmers.gamma.platform.rpc.RpcContext;
import it.chalmers.gamma.platform.rpc.Who;
import it.chalmers.gamma.rpc.v1.ChangePasswordRequest;
import it.chalmers.gamma.rpc.v1.ChangePasswordResponse;
import it.chalmers.gamma.rpc.v1.ConfirmEmailChangeRequest;
import it.chalmers.gamma.rpc.v1.ConfirmEmailChangeResponse;
import it.chalmers.gamma.rpc.v1.GetEmailChangeRequest;
import it.chalmers.gamma.rpc.v1.GetEmailChangeResponse;
import it.chalmers.gamma.rpc.v1.GetMeRequest;
import it.chalmers.gamma.rpc.v1.GetMeResponse;
import it.chalmers.gamma.rpc.v1.MeServiceRpc;
import it.chalmers.gamma.rpc.v1.MyMembership;
import it.chalmers.gamma.rpc.v1.PrepareChangePasswordRequest;
import it.chalmers.gamma.rpc.v1.PrepareChangePasswordResponse;
import it.chalmers.gamma.rpc.v1.PrepareEmailChangeRequest;
import it.chalmers.gamma.rpc.v1.PrepareEmailChangeResponse;
import it.chalmers.gamma.rpc.v1.RemoveAvatarRequest;
import it.chalmers.gamma.rpc.v1.RemoveAvatarResponse;
import it.chalmers.gamma.rpc.v1.RequestEmailChangeRequest;
import it.chalmers.gamma.rpc.v1.RequestEmailChangeResponse;
import it.chalmers.gamma.rpc.v1.SetAvatarRequest;
import it.chalmers.gamma.rpc.v1.SetAvatarResponse;
import it.chalmers.gamma.rpc.v1.UpdateMeRequest;
import it.chalmers.gamma.rpc.v1.UpdateMeResponse;
import it.chalmers.gamma.signin.Credentials;
import it.chalmers.gamma.signin.CurrentSignIn;
import it.chalmers.gamma.signin.EmailChangeToken;
import java.util.Comparator;
import java.util.Optional;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.util.unit.DataSize;

@Component
public class MeRpc implements MeServiceRpc {

  private static final Comparator<Membership> NEWEST_FIRST =
      Comparator.comparingInt((Membership membership) ->
              GroupYears.yearOf(membership.group().yearStart(), membership.group().createdAt()))
          .thenComparing(membership -> membership.group().createdAt())
          .reversed();

  private final Me me;
  private final PasswordChange passwordChange;
  private final EmailChange emailChange;
  private final MembershipQueries memberships;
  private final GdprTraining gdprTraining;
  private final Credentials credentials;
  private final CurrentSignIn currentSignIn;
  private final DataSize maxImageSize;

  MeRpc(
      Me me,
      PasswordChange passwordChange,
      EmailChange emailChange,
      MembershipQueries memberships,
      GdprTraining gdprTraining,
      Credentials credentials,
      CurrentSignIn currentSignIn,
      @Value("${spring.servlet.multipart.max-file-size}") DataSize maxImageSize) {
    this.me = me;
    this.passwordChange = passwordChange;
    this.emailChange = emailChange;
    this.memberships = memberships;
    this.gdprTraining = gdprTraining;
    this.credentials = credentials;
    this.currentSignIn = currentSignIn;
    this.maxImageSize = maxImageSize;
  }

  @Override
  @Allow(Who.MEMBER)
  public GetMeResponse getMe(GetMeRequest request) {
    var me = this.me.get();
    var response =
        GetMeResponse.newBuilder()
            .setId(me.id().value().toString())
            .setNick(me.profile().nick())
            .setFirstName(me.profile().firstName())
            .setLastName(me.profile().lastName())
            .setCid(me.cid().value())
            .setEmail(me.email().value())
            .setAcceptanceYear(me.acceptanceYear())
            .setLanguage(me.profile().language().name())
            .setAdmin(Caller.isAdmin())
            .setGdprTrained(this.gdprTraining.has(me.id()))
            .setRecoveryEmailUnverified(this.credentials.emailRecoveryRequiresVerification(me.id()))
            .setHasAvatar(!me.avatarVersion().equals(ImageUri.userAvatarVersion(null)));
    this.memberships.memberships(me.id()).stream()
        .sorted(NEWEST_FIRST)
        .forEach(membership -> {
          GroupSummary group = membership.group();
          response.addMemberships(
              MyMembership.newBuilder()
                  .setGroupId(group.id().toString())
                  .setGroupName(group.prettyName())
                  .setSuperGroupId(group.superGroup().id().toString())
                  .setAlumni("alumni".equalsIgnoreCase(group.superGroup().type()))
                  .setBannerVersion(group.bannerVersion())
                  .setGroupVersion(group.version())
                  .setPostId(membership.post().id().toString())
                  .setPostName(membership.post().enName())
                  .setOwnPostName(
                      membership.unofficialPostName() == null
                          ? ""
                          : membership.unofficialPostName()));
        });

    return response.build();
  }

  @Override
  @Allow(Who.MEMBER)
  public UpdateMeResponse updateMe(UpdateMeRequest request) {
    new FieldErrors()
        .check("nick", PersonRules.NAME, request.getNick())
        .check("firstName", PersonRules.NAME, request.getFirstName())
        .check("lastName", PersonRules.NAME, request.getLastName())
        .check("language", PersonRules.LANGUAGE, request.getLanguage())
        .throwIfAny();
    var loaded = request.getLoaded();
    this.me.change(
        new Person.Profile(
            request.getNick(),
            request.getFirstName(),
            request.getLastName(),
            Language.orNull(request.getLanguage())),
        request.hasLoaded()
            ? Optional.of(
                new Person.Profile(
                    loaded.getNick(),
                    loaded.getFirstName(),
                    loaded.getLastName(),
                    Language.orNull(loaded.getLanguage())))
            : Optional.empty());
    return UpdateMeResponse.getDefaultInstance();
  }

  @Override
  @Allow(Who.MEMBER)
  public SetAvatarResponse setAvatar(SetAvatarRequest request) {
    var image = new ImageFile(request.getImage().toByteArray());
    if (image.bytes().length > this.maxImageSize.toBytes() || image.type().isEmpty()) {
      throw avatarFailed();
    }
    try {
      return SetAvatarResponse.newBuilder()
          .setAvatarVersion(this.me.setAvatar(image).version())
          .build();
    } catch (ImageService.ImageCouldNotBeSavedException e) {
      throw avatarFailed();
    }
  }

  private Refusal avatarFailed() {
    return Refusal.field(
        "avatar",
        "Failed to upload avatar. Is it a JPG, GIF or PNG of at most "
            + this.maxImageSize.toMegabytes()
            + "MB?");
  }

  @Override
  @Allow(Who.MEMBER)
  public RemoveAvatarResponse removeAvatar(RemoveAvatarRequest request) {
    this.me.removeAvatar();
    return RemoveAvatarResponse.newBuilder()
        .setAvatarVersion(ImageUri.userAvatarVersion(null))
        .build();
  }

  @Override
  @Allow(Who.RECENT_MEMBER)
  public PrepareChangePasswordResponse prepareChangePassword(PrepareChangePasswordRequest request) {
    return PrepareChangePasswordResponse.getDefaultInstance();
  }

  @Override
  @Allow(Who.RECENT_MEMBER)
  public ChangePasswordResponse changePassword(ChangePasswordRequest request) {
    new FieldErrors()
        .check("newPassword", NewPassword.RULE, request.getNewPassword())
        .check("confirmNewPassword", NewPassword.RULE, request.getConfirmNewPassword())
        .throwIfAny();
    if (!request.getNewPassword().equals(request.getConfirmNewPassword())) {
      throw Refusal.field("confirmNewPassword", "Passwords were not the same");
    }
    this.passwordChange.change(
        request.getCurrentPassword(), new NewPassword(request.getNewPassword()));
    this.currentSignIn.end(RpcContext.request(), RpcContext.response());
    return ChangePasswordResponse.getDefaultInstance();
  }

  @Override
  @Allow(Who.RECENT_MEMBER_IF_PASSWORDLESS)
  public PrepareEmailChangeResponse prepareEmailChange(PrepareEmailChangeRequest request) {
    return PrepareEmailChangeResponse.getDefaultInstance();
  }

  @Override
  @Allow(Who.RECENT_MEMBER_IF_PASSWORDLESS)
  public RequestEmailChangeResponse requestEmailChange(RequestEmailChangeRequest request) {
    new FieldErrors().check("newEmail", Email.RULE, request.getNewEmail()).throwIfAny();
    this.emailChange.request(new Email(request.getNewEmail()), request.getCurrentPassword());
    return RequestEmailChangeResponse.getDefaultInstance();
  }

  @Override
  @Allow(Who.MEMBER)
  public GetEmailChangeResponse getEmailChange(GetEmailChangeRequest request) {
    return this.emailChange
        .requested(new EmailChangeToken(request.getToken()))
        .map(email -> GetEmailChangeResponse.newBuilder().setValid(true).setNewEmail(email.value()))
        .orElseGet(GetEmailChangeResponse::newBuilder)
        .build();
  }

  @Override
  @Allow(Who.MEMBER)
  public ConfirmEmailChangeResponse confirmEmailChange(ConfirmEmailChangeRequest request) {
    var newEmail = this.emailChange.confirm(new EmailChangeToken(request.getToken()));
    return ConfirmEmailChangeResponse.newBuilder().setNewEmail(newEmail.value()).build();
  }
}
