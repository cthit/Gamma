package it.chalmers.gamma.adapter.primary.rpc.session;

import it.chalmers.gamma.adapter.primary.rpc.RpcContext;
import it.chalmers.gamma.app.datadeletion.DataDeletionFacade;
import it.chalmers.gamma.app.image.domain.ImageUri;
import it.chalmers.gamma.app.user.PublicProfile;
import it.chalmers.gamma.app.user.PublicProfiles;
import it.chalmers.gamma.app.user.UserPasswords;
import it.chalmers.gamma.rpc.v1.DataDeletionActionRequired;
import it.chalmers.gamma.rpc.v1.GetSessionRequest;
import it.chalmers.gamma.rpc.v1.GetSessionResponse;
import it.chalmers.gamma.rpc.v1.SessionServiceRpc;
import it.chalmers.gamma.rpc.v1.SessionUser;
import it.chalmers.gamma.security.authentication.AuthenticationExtractor;
import it.chalmers.gamma.security.authentication.UserAuthentication;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.stereotype.Component;
import org.springframework.util.unit.DataSize;

@Component
public class SessionRpc implements SessionServiceRpc {

  private final UserPasswords passwords;
  private final PublicProfiles profiles;
  private final DataDeletionFacade dataDeletionFacade;
  private final DataSize maxImageSize;

  public SessionRpc(
      UserPasswords passwords,
      PublicProfiles profiles,
      DataDeletionFacade dataDeletionFacade,
      @Value("${spring.servlet.multipart.max-file-size}") DataSize maxImageSize) {
    this.passwords = passwords;
    this.profiles = profiles;
    this.dataDeletionFacade = dataDeletionFacade;
    this.maxImageSize = maxImageSize;
  }

  @Override
  public GetSessionResponse getSession(GetSessionRequest request) {
    GetSessionResponse.Builder session =
        GetSessionResponse.newBuilder()
            .setDefaultUserAvatarVersion(ImageUri.userAvatarVersion(null))
            .setDefaultGroupBannerVersion(ImageUri.defaultGroupBanner().version())
            .setDefaultGroupAvatarVersion(ImageUri.defaultGroupAvatar().version())
            .setImageUploadLimitBytes(this.maxImageSize.toBytes())
            .setImageUploadLimitText(this.maxImageSize.toMegabytes() + "MB");

    if (RpcContext.request().getAttribute(CsrfToken.class.getName()) instanceof CsrfToken csrf) {
      session.setCsrfToken(csrf.getToken());
    }

    if (AuthenticationExtractor.getAuthentication() instanceof UserAuthentication signedIn
        && this.profiles.publicProfile(signedIn.userId()).orElse(null)
            instanceof PublicProfile user) {
      session.setUser(
          SessionUser.newBuilder()
              .setId(user.id().toString())
              .setNick(user.nick())
              .setCid(user.cid())
              .setAdmin(signedIn.isAdmin())
              .setHasPassword(this.passwords.hasPassword())
              .setAvatarVersion(user.avatarVersion()));

      if (signedIn.isAdmin()) {
        this.dataDeletionFacade
            .getActionRequired()
            .ifPresent(required ->
                session.setDataDeletionActionRequired(
                    DataDeletionActionRequired.newBuilder()
                        .setOpen(required.open())
                        .setOverdue((int) required.overdue())
                        .setNoRecipients(required.noRecipients())));
      }
    }

    return session.build();
  }
}
