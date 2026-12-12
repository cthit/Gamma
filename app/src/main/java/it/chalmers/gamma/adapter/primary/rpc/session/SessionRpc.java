package it.chalmers.gamma.adapter.primary.rpc.session;

import it.chalmers.gamma.adapter.primary.rpc.RpcContext;
import it.chalmers.gamma.app.datadeletion.DataDeletionFacade;
import it.chalmers.gamma.app.image.ImageFacade;
import it.chalmers.gamma.app.image.domain.ImageUri;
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
  private final ImageFacade imageFacade;
  private final DataDeletionFacade dataDeletionFacade;
  private final DataSize maxImageSize;

  public SessionRpc(
      UserPasswords passwords,
      ImageFacade imageFacade,
      DataDeletionFacade dataDeletionFacade,
      @Value("${spring.servlet.multipart.max-file-size}") DataSize maxImageSize) {
    this.passwords = passwords;
    this.imageFacade = imageFacade;
    this.dataDeletionFacade = dataDeletionFacade;
    this.maxImageSize = maxImageSize;
  }

  @Override
  public GetSessionResponse getSession(GetSessionRequest request) {
    GetSessionResponse.Builder session =
        GetSessionResponse.newBuilder()
            .setDefaultUserAvatarVersion(ImageUri.userAvatarVersion(null))
            .setDefaultGroupBannerVersion(ImageUri.defaultGroupBanner().version())
            .setImageUploadLimitBytes(this.maxImageSize.toBytes())
            .setImageUploadLimitText(this.maxImageSize.toMegabytes() + "MB");

    // Set by Spring Security's CsrfFilter for every request. The token is masked differently each
    // time, so that it can't be guessed from compressed responses (BREACH).
    if (RpcContext.request().getAttribute(CsrfToken.class.getName()) instanceof CsrfToken csrf) {
      session.setCsrfToken(csrf.getToken());
    }

    if (AuthenticationExtractor.getAuthentication() instanceof UserAuthentication signedIn) {
      var user = signedIn.gammaUser();
      session.setUser(
          SessionUser.newBuilder()
              .setId(user.id().value().toString())
              .setNick(user.nick().value())
              .setCid(user.cid().value())
              .setAdmin(signedIn.isAdmin())
              .setHasPassword(this.passwords.hasPassword())
              .setAvatarVersion(this.imageFacade.getAvatarVersion(user.id().value())));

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
