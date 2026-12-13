package it.chalmers.gamma.security.signin;

import it.chalmers.gamma.app.signin.SessionAccounts;
import it.chalmers.gamma.app.user.domain.UserId;
import java.net.URI;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.webauthn.api.AuthenticatorSelectionCriteria;
import org.springframework.security.web.webauthn.api.ImmutablePublicKeyCredentialUserEntity;
import org.springframework.security.web.webauthn.api.PublicKeyCredentialRpEntity;
import org.springframework.security.web.webauthn.api.PublicKeyCredentialUserEntity;
import org.springframework.security.web.webauthn.api.ResidentKeyRequirement;
import org.springframework.security.web.webauthn.api.UserVerificationRequirement;
import org.springframework.security.web.webauthn.management.PublicKeyCredentialUserEntityRepository;
import org.springframework.security.web.webauthn.management.UserCredentialRepository;
import org.springframework.security.web.webauthn.management.WebAuthnRelyingPartyOperations;
import org.springframework.security.web.webauthn.management.Webauthn4JRelyingPartyOperations;

@Configuration
public class PasskeyConfig {

  @Bean
  public WebAuthnRelyingPartyOperations webAuthnRelyingPartyOperations(
      PublicKeyCredentialUserEntityRepository userEntities,
      UserCredentialRepository userCredentials,
      SessionAccounts accounts,
      @Value("${application.base-url}") String baseUrl) {
    URI base = URI.create(baseUrl);
    Webauthn4JRelyingPartyOperations operations =
        new Webauthn4JRelyingPartyOperations(
            userEntities,
            userCredentials,
            PublicKeyCredentialRpEntity.builder().id(base.getHost()).name("Gamma").build(),
            Set.of(originOf(base)));

    operations.setCustomizeCreationOptions(options -> {
      options.authenticatorSelection(
          AuthenticatorSelectionCriteria.builder()
              .residentKey(ResidentKeyRequirement.REQUIRED)
              .userVerification(UserVerificationRequirement.REQUIRED)
              .build());

      PublicKeyCredentialUserEntity shownUser =
          shownUser(userEntities, accounts, SecurityContextHolder.getContext().getAuthentication());
      if (shownUser != null) {
        options.user(shownUser);
      }
    });
    operations.setCustomizeRequestOptions(
        options -> options.userVerification(UserVerificationRequirement.REQUIRED));

    return operations;
  }

  static String originOf(URI base) {
    String scheme = base.getScheme().toLowerCase(Locale.ROOT);
    String host = base.getHost().toLowerCase(Locale.ROOT);
    int port = base.getPort();
    boolean defaultPort =
        port == -1
            || ("https".equals(scheme) && port == 443)
            || ("http".equals(scheme) && port == 80);
    return scheme + "://" + host + (defaultPort ? "" : ":" + port);
  }

  private static PublicKeyCredentialUserEntity shownUser(
      PublicKeyCredentialUserEntityRepository userEntities,
      SessionAccounts accounts,
      Authentication authentication) {
    if (authentication == null) {
      return null;
    }

    PublicKeyCredentialUserEntity userEntity =
        userEntities.findByUsername(authentication.getName());
    if (userEntity == null) {
      return null;
    }

    UUID userId;
    try {
      userId = UUID.fromString(authentication.getName());
    } catch (IllegalArgumentException e) {
      return null;
    }

    return accounts
        .find(new UserId(userId))
        .map(SessionAccounts.Owner::user)
        .map(user ->
            (PublicKeyCredentialUserEntity)
                ImmutablePublicKeyCredentialUserEntity.builder()
                    .id(userEntity.getId())
                    .name(user.cid().value())
                    .displayName(
                        user.firstName().value()
                            + " '"
                            + user.nick().value()
                            + "' "
                            + user.lastName().value())
                    .build())
        .orElse(null);
  }
}
