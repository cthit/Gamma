package it.chalmers.gamma.web;

import it.chalmers.gamma.access.Caller;
import it.chalmers.gamma.deletion.DeletionMail;
import it.chalmers.gamma.images.ImageUri;
import it.chalmers.gamma.people.Profiles;
import it.chalmers.gamma.people.Profiles.SessionProfile;
import it.chalmers.gamma.platform.rpc.Allow;
import it.chalmers.gamma.platform.rpc.RpcContext;
import it.chalmers.gamma.platform.rpc.Who;
import it.chalmers.gamma.rpc.v1.DataDeletionActionRequired;
import it.chalmers.gamma.rpc.v1.GetSessionRequest;
import it.chalmers.gamma.rpc.v1.GetSessionResponse;
import it.chalmers.gamma.rpc.v1.SessionServiceRpc;
import it.chalmers.gamma.rpc.v1.SessionUser;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.stereotype.Component;
import org.springframework.util.unit.DataSize;

@Component
@Allow(Who.ANYONE)
class SessionRpc implements SessionServiceRpc {

  private final Profiles profiles;
  private final DeletionMail deletionMail;
  private final DataSize maxImageSize;

  SessionRpc(
      Profiles profiles,
      DeletionMail deletionMail,
      @Value("${spring.servlet.multipart.max-file-size}") DataSize maxImageSize) {
    this.profiles = profiles;
    this.deletionMail = deletionMail;
    this.maxImageSize = maxImageSize;
  }

  @Override
  public GetSessionResponse getSession(GetSessionRequest request) {
    var session =
        GetSessionResponse.newBuilder()
            .setDefaultUserAvatarVersion(ImageUri.userAvatarVersion(null))
            .setDefaultGroupBannerVersion(ImageUri.DEFAULT_GROUP_BANNER.version())
            .setDefaultGroupAvatarVersion(ImageUri.DEFAULT_GROUP_AVATAR.version())
            .setImageUploadLimitBytes(this.maxImageSize.toBytes())
            .setImageUploadLimitText(this.maxImageSize.toMegabytes() + "MB");

    if (RpcContext.request().getAttribute(CsrfToken.class.getName()) instanceof CsrfToken csrf) {
      session.setCsrfToken(csrf.getToken());
    }

    if (Caller.current() instanceof Caller.Member signedIn
        && this.profiles.forSession().orElse(null) instanceof SessionProfile user) {
      session.setUser(
          SessionUser.newBuilder()
              .setId(signedIn.userId().value().toString())
              .setNick(user.nick())
              .setCid(user.cid())
              .setAdmin(signedIn.isAdmin())
              .setHasPassword(user.hasPassword())
              .setAvatarVersion(user.avatarVersion()));

      if (signedIn.isAdmin()) {
        this.deletionMail
            .actionRequired()
            .ifPresent(required ->
                session.setDataDeletionActionRequired(
                    DataDeletionActionRequired.newBuilder()
                        .setOpen(required.open())
                        .setOverdue(required.overdue())
                        .setNoRecipients(required.noRecipients())));
      }
    }

    return session.build();
  }
}
