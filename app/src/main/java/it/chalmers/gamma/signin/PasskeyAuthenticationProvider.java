package it.chalmers.gamma.signin;

import java.util.List;
import java.util.Optional;
import org.springframework.security.authentication.AuthenticationProvider;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.web.webauthn.authentication.WebAuthnAuthenticationProvider;
import org.springframework.security.web.webauthn.authentication.WebAuthnAuthenticationRequestToken;
import org.springframework.security.web.webauthn.management.WebAuthnRelyingPartyOperations;

/**
 * Signs in the owner of a passkey. Spring Security checks the signature.
 *
 * <p>The device also says whose passkey it is, in the user handle. That must be the owner, and may
 * only be missing if the browser was asked for that passkey in particular.
 */
class PasskeyAuthenticationProvider implements AuthenticationProvider {

  private final WebAuthnRelyingPartyOperations signatures;
  private final Passkeys passkeys;

  PasskeyAuthenticationProvider(WebAuthnRelyingPartyOperations signatures, Passkeys passkeys) {
    this.signatures = signatures;
    this.passkeys = passkeys;
  }

  @Override
  public Authentication authenticate(Authentication authentication) {
    var request = ((WebAuthnAuthenticationRequestToken) authentication).getWebAuthnRequest();
    var answer = request.getPublicKey();
    if (answer.getRawId() == null || answer.getResponse() == null) throw invalid();
    var credentialId = answer.getRawId().toBase64UrlString();
    var owner =
        this.passkeys.owner(credentialId).orElseThrow(PasskeyAuthenticationProvider::invalid);
    var handle = answer.getResponse().getUserHandle();
    var askedFor = request.getRequestOptions().getAllowCredentials();
    boolean askedForAny = askedFor == null || askedFor.isEmpty();
    if (handle == null && askedForAny) throw invalid();
    if (handle != null && !owner.idOnDevices().equals(handle.toBase64UrlString())) throw invalid();
    return new WebAuthnAuthenticationProvider(
            this.signatures, name -> stillOwner(owner, name, credentialId))
        .authenticate(authentication);
  }

  /**
   * Asked once the signature is right. The passkey may have been removed meanwhile, or the sessions
   * of its owner revoked.
   */
  private UserDetails stillOwner(Passkeys.Owner owner, String name, String credentialId) {
    if (!owner.user().value().toString().equals(name)
        || !this.passkeys.owner(credentialId).equals(Optional.of(owner))) {
      throw invalid();
    }
    return new User(name, "", List.of(SessionGeneration.of(owner.generation())));
  }

  private static BadCredentialsException invalid() {
    return new BadCredentialsException("Invalid passkey");
  }

  @Override
  public boolean supports(Class<?> authentication) {
    return WebAuthnAuthenticationRequestToken.class.isAssignableFrom(authentication);
  }
}
