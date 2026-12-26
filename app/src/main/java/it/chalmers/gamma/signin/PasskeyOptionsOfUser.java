package it.chalmers.gamma.signin;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.jspecify.annotations.Nullable;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.webauthn.api.PublicKeyCredentialCreationOptions;
import org.springframework.security.web.webauthn.management.PublicKeyCredentialUserEntityRepository;
import org.springframework.security.web.webauthn.registration.HttpSessionPublicKeyCredentialCreationOptionsRepository;
import org.springframework.security.web.webauthn.registration.PublicKeyCredentialCreationOptionsRepository;

/**
 * Remembers in the session which passkey is being added.
 *
 * <p>If someone else signs in to the session meanwhile, they can't finish it. It would be added to
 * the account of the one who started.
 */
class PasskeyOptionsOfUser implements PublicKeyCredentialCreationOptionsRepository {

  private final PublicKeyCredentialCreationOptionsRepository inSession =
      new HttpSessionPublicKeyCredentialCreationOptionsRepository();
  private final PublicKeyCredentialUserEntityRepository passkeyUsers;

  PasskeyOptionsOfUser(PublicKeyCredentialUserEntityRepository passkeyUsers) {
    this.passkeyUsers = passkeyUsers;
  }

  @Override
  public void save(
      HttpServletRequest request,
      HttpServletResponse response,
      @Nullable PublicKeyCredentialCreationOptions options) {
    this.inSession.save(request, response, options);
  }

  @Override
  public @Nullable PublicKeyCredentialCreationOptions load(HttpServletRequest request) {
    var options = this.inSession.load(request);
    var session = SecurityContextHolder.getContext().getAuthentication();
    if (options == null || session == null || !session.isAuthenticated()) return null;
    var user = this.passkeyUsers.findByUsername(session.getName());
    return user != null && user.getId().equals(options.getUser().getId()) ? options : null;
  }
}
