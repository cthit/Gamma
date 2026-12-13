package it.chalmers.gamma.security.signin;

import it.chalmers.gamma.app.signin.PasskeyOwners;
import java.util.List;
import org.springframework.security.authentication.AuthenticationProvider;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.web.webauthn.authentication.WebAuthnAuthenticationProvider;
import org.springframework.security.web.webauthn.authentication.WebAuthnAuthenticationRequestToken;
import org.springframework.security.web.webauthn.management.WebAuthnRelyingPartyOperations;

public record PasskeyAuthenticationProvider(
    WebAuthnRelyingPartyOperations operations, PasskeyOwners owners)
    implements AuthenticationProvider {

  @Override
  public Authentication authenticate(Authentication authentication) {
    var request = ((WebAuthnAuthenticationRequestToken) authentication).getWebAuthnRequest();
    var assertion = request.getPublicKey();
    if (assertion.getRawId() == null || assertion.getResponse() == null) throw invalid();
    var credential = assertion.getRawId().toBase64UrlString();
    var owner = owners.activeOwner(credential).orElseThrow(PasskeyAuthenticationProvider::invalid);
    var handle = assertion.getResponse().getUserHandle();
    var allowed = request.getRequestOptions().getAllowCredentials();
    boolean discoverable = allowed == null || allowed.isEmpty();
    if (handle == null && discoverable) throw invalid();
    if (handle != null && !owner.handle().equals(handle.toBase64UrlString())) throw invalid();

    var provider =
        new WebAuthnAuthenticationProvider(
            operations,
            name -> {
              if (!owner.user().value().toString().equals(name)
                  || owners.activeOwner(credential).filter(owner::equals).isEmpty())
                throw invalid();
              return new User(name, "", List.of(SignInFactors.session(owner.sessionGeneration())));
            });
    return provider.authenticate(authentication);
  }

  private static BadCredentialsException invalid() {
    return new BadCredentialsException("Invalid passkey");
  }

  @Override
  public boolean supports(Class<?> authentication) {
    return WebAuthnAuthenticationRequestToken.class.isAssignableFrom(authentication);
  }
}
