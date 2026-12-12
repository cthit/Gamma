package it.chalmers.gamma.adapter.primary.rpc.me;

import it.chalmers.gamma.adapter.primary.rpc.FieldErrors;
import it.chalmers.gamma.adapter.primary.rpc.RpcCode;
import it.chalmers.gamma.adapter.primary.rpc.RpcContext;
import it.chalmers.gamma.adapter.primary.rpc.RpcException;
import it.chalmers.gamma.adapter.secondary.image.ImageFile;
import it.chalmers.gamma.app.common.Email.EmailValidator;
import it.chalmers.gamma.app.directory.GroupSummary;
import it.chalmers.gamma.app.directory.MembershipQueries.Membership;
import it.chalmers.gamma.app.group.domain.GroupYears;
import it.chalmers.gamma.app.image.ImageFacade;
import it.chalmers.gamma.app.image.domain.ImageService;
import it.chalmers.gamma.app.image.domain.ImageUri;
import it.chalmers.gamma.app.user.MeFacade;
import it.chalmers.gamma.app.user.PersonalProfile;
import it.chalmers.gamma.app.user.UserGdprTrainingFacade;
import it.chalmers.gamma.app.user.UserPasswords;
import it.chalmers.gamma.app.user.domain.FirstName.FirstNameValidator;
import it.chalmers.gamma.app.user.domain.Language;
import it.chalmers.gamma.app.user.domain.LastName.LastNameValidator;
import it.chalmers.gamma.app.user.domain.Nick.NickValidator;
import it.chalmers.gamma.app.user.domain.UnencryptedPassword.UnencryptedPasswordValidator;
import it.chalmers.gamma.app.user.emailchange.UserEmailChangeFacade;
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
import it.chalmers.gamma.security.authentication.AuthenticationExtractor;
import it.chalmers.gamma.security.authentication.UserAuthentication;
import it.chalmers.gamma.security.signin.CurrentSignIn;
import it.chalmers.gamma.security.signin.PageRedirects;
import java.util.Comparator;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.util.unit.DataSize;

/**
 * Home: the signed in user's profile, groups and account. Who may call each method is decided in
 * {@code RpcAccessRules.me}, the same as the old pages: changing the password needs a recent
 * sign-in, and changing the email a recent one for accounts without a password.
 */
@Component
public class MeRpc implements MeServiceRpc {

  private static final String CONFIRM_SIGN_IN = "/login/confirm";

  /** Newest group first, by the year it is for, then by when it was made. */
  private static final Comparator<Membership> NEWEST_FIRST =
      Comparator.comparingInt((Membership membership) ->
              GroupYears.yearOf(membership.group().yearStart(), membership.group().createdAt()))
          .thenComparing(membership -> membership.group().createdAt())
          .reversed();

  private final MeFacade meFacade;
  private final UserPasswords passwords;
  private final UserEmailChangeFacade userEmailChangeFacade;
  private final UserGdprTrainingFacade userGdprTrainingFacade;
  private final ImageFacade imageFacade;
  private final CurrentSignIn currentSignIn;
  private final DataSize maxImageSize;

  public MeRpc(
      MeFacade meFacade,
      UserPasswords passwords,
      UserEmailChangeFacade userEmailChangeFacade,
      UserGdprTrainingFacade userGdprTrainingFacade,
      ImageFacade imageFacade,
      CurrentSignIn currentSignIn,
      @Value("${spring.servlet.multipart.max-file-size}") DataSize maxImageSize) {
    this.meFacade = meFacade;
    this.passwords = passwords;
    this.userEmailChangeFacade = userEmailChangeFacade;
    this.userGdprTrainingFacade = userGdprTrainingFacade;
    this.imageFacade = imageFacade;
    this.currentSignIn = currentSignIn;
    this.maxImageSize = maxImageSize;
  }

  @Override
  public GetMeResponse getMe(GetMeRequest request) {
    PersonalProfile me = this.meFacade.getMe();
    String avatarVersion = this.imageFacade.getAvatarVersion(me.id());

    GetMeResponse.Builder response =
        GetMeResponse.newBuilder()
            .setId(me.id().toString())
            .setNick(me.nick())
            .setFirstName(me.firstName())
            .setLastName(me.lastName())
            .setCid(me.cid())
            .setEmail(me.email())
            .setAcceptanceYear(me.acceptanceYear())
            .setLanguage(me.language())
            .setAdmin(me.isAdmin())
            .setGdprTrained(this.userGdprTrainingFacade.hasGdprTraining(me.id()))
            .setRecoveryEmailUnverified(me.recoveryEmailUnverified())
            .setHasAvatar(!avatarVersion.equals(ImageUri.defaultUserAvatar().version()));

    me.groups().stream()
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
  public UpdateMeResponse updateMe(UpdateMeRequest request) {
    FieldErrors errors =
        new FieldErrors()
            .check("nick", new NickValidator(), request.getNick())
            .check("firstName", new FirstNameValidator(), request.getFirstName())
            .check("lastName", new LastNameValidator(), request.getLastName());
    if (!Language.isLanguage(request.getLanguage())) {
      errors.add("language", "Choose Swedish or English");
    }
    errors.throwIfAny();

    this.meFacade.updateMe(
        new MeFacade.UpdateMe(
            request.getNick(),
            request.getFirstName(),
            request.getLastName(),
            request.getLanguage()));
    return UpdateMeResponse.getDefaultInstance();
  }

  @Override
  public SetAvatarResponse setAvatar(SetAvatarRequest request) {
    ImageFile image = new ImageFile(request.getImage().toByteArray());
    if (image.bytes().length > this.maxImageSize.toBytes() || image.type().isEmpty()) {
      throw avatarFailed();
    }
    String avatarVersion;
    try {
      avatarVersion = this.meFacade.setAvatar(image);
    } catch (ImageService.ImageCouldNotBeSavedException e) {
      throw avatarFailed();
    }
    // The avatar the change set, never read again: another change may have come since.
    return SetAvatarResponse.newBuilder().setAvatarVersion(avatarVersion).build();
  }

  private RpcException avatarFailed() {
    return RpcException.invalidField(
        "avatar",
        "Failed to upload avatar. Is it a JPG, GIF or PNG of at most "
            + this.maxImageSize.toMegabytes()
            + "MB?");
  }

  @Override
  public RemoveAvatarResponse removeAvatar(RemoveAvatarRequest request) {
    String avatarVersion;
    try {
      avatarVersion = this.meFacade.deleteAvatar();
    } catch (ImageService.ImageCouldNotBeRemovedException e) {
      throw new RpcException(RpcCode.INTERNAL, "Your avatar could not be removed. Try again.");
    }
    return RemoveAvatarResponse.newBuilder().setAvatarVersion(avatarVersion).build();
  }

  @Override
  public PrepareChangePasswordResponse prepareChangePassword(PrepareChangePasswordRequest request) {
    // The sign-in that this needs was checked by its access rule.
    return PrepareChangePasswordResponse.getDefaultInstance();
  }

  @Override
  public ChangePasswordResponse changePassword(ChangePasswordRequest request) {
    new FieldErrors()
        .check("newPassword", new UnencryptedPasswordValidator(), request.getNewPassword())
        .check(
            "confirmNewPassword",
            new UnencryptedPasswordValidator(),
            request.getConfirmNewPassword())
        .throwIfAny();

    try {
      this.passwords.updatePassword(
          new UserPasswords.UpdatePassword(
              request.getCurrentPassword(),
              request.getNewPassword(),
              request.getConfirmNewPassword()));
    } catch (IllegalArgumentException e) {
      throw RpcException.invalidField("newPassword", e.getMessage());
    } catch (UserPasswords.NewPasswordNotConfirmedException e) {
      throw RpcException.invalidField("confirmNewPassword", "Passwords were not the same");
    } catch (UserPasswords.PasswordIncorrectException e) {
      throw RpcException.invalidField("currentPassword", "Passwords not correct");
    }

    // Every session of the user was revoked, this one included.
    this.currentSignIn.end(RpcContext.request(), RpcContext.response());
    return ChangePasswordResponse.getDefaultInstance();
  }

  @Override
  public PrepareEmailChangeResponse prepareEmailChange(PrepareEmailChangeRequest request) {
    // The sign-in that this needs was checked by its access rule.
    return PrepareEmailChangeResponse.getDefaultInstance();
  }

  @Override
  public RequestEmailChangeResponse requestEmailChange(RequestEmailChangeRequest request) {
    new FieldErrors().check("newEmail", new EmailValidator(), request.getNewEmail()).throwIfAny();

    try {
      this.userEmailChangeFacade.requestEmailChange(
          request.getNewEmail(), request.getCurrentPassword());
    } catch (UserEmailChangeFacade.ConfirmationExpiredException e) {
      throw confirmSignIn();
    } catch (UserEmailChangeFacade.PasswordIncorrectException e) {
      throw RpcException.invalidField("currentPassword", "Password is not correct");
    } catch (UserEmailChangeFacade.EmailUnchangedException e) {
      throw RpcException.invalidField("newEmail", "This is already your email");
    } catch (UserEmailChangeFacade.EmailAlreadyInUseException e) {
      throw RpcException.invalidField("newEmail", "Another account already uses this email");
    } catch (UserEmailChangeFacade.TooManyRequestsException e) {
      throw RpcException.invalidField(
          "newEmail", "Too many email change requests, please try again tomorrow");
    }
    return RequestEmailChangeResponse.getDefaultInstance();
  }

  /** Confirming the sign-in again, then back to the page that the call was made from. */
  static RpcException confirmSignIn() {
    return RpcException.redirect(PageRedirects.stepForRpc(RpcContext.request(), CONFIRM_SIGN_IN));
  }

  @Override
  public GetEmailChangeResponse getEmailChange(GetEmailChangeRequest request) {
    return this.userEmailChangeFacade
        .getPendingEmail(request.getToken())
        .map(email -> GetEmailChangeResponse.newBuilder().setValid(true).setNewEmail(email))
        .orElseGet(GetEmailChangeResponse::newBuilder)
        .build();
  }

  @Override
  public ConfirmEmailChangeResponse confirmEmailChange(ConfirmEmailChangeRequest request) {
    try {
      return ConfirmEmailChangeResponse.newBuilder()
          .setNewEmail(this.userEmailChangeFacade.confirmEmailChange(request.getToken()))
          .build();
    } catch (UserEmailChangeFacade.InvalidTokenException e) {
      throw RpcException.failedPrecondition(
          "The confirmation link is invalid, has expired or has already been used. Make sure you"
              + " are signed in to the account that asked for the change, or ask for a new link"
              + " from your account page.");
    } catch (UserEmailChangeFacade.EmailAlreadyInUseException e) {
      throw RpcException.failedPrecondition(
          "Another account started using this email, so it could not be changed.");
    }
  }

  /** Only called by signed in users, as every method needs a sign-in (see RpcAccessRules). */
  static UUID signedInUserId() {
    if (AuthenticationExtractor.getAuthentication() instanceof UserAuthentication signedIn) {
      return signedIn.gammaUser().id().value();
    }
    throw new IllegalCallerException("Can only be called by signed in users");
  }

  static UUID uuid(String value) {
    try {
      return UUID.fromString(value);
    } catch (IllegalArgumentException e) {
      throw RpcException.notFound("Not found");
    }
  }
}
