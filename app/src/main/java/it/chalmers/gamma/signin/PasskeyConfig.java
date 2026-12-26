package it.chalmers.gamma.signin;

import it.chalmers.gamma.access.UserId;
import it.chalmers.gamma.people.People;
import it.chalmers.gamma.platform.rpc.RpcOriginFilter;
import java.net.URI;
import java.util.Optional;
import java.util.Set;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcOperations;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.webauthn.api.AuthenticatorSelectionCriteria;
import org.springframework.security.web.webauthn.api.ImmutablePublicKeyCredentialUserEntity;
import org.springframework.security.web.webauthn.api.PublicKeyCredentialRpEntity;
import org.springframework.security.web.webauthn.api.PublicKeyCredentialUserEntity;
import org.springframework.security.web.webauthn.api.ResidentKeyRequirement;
import org.springframework.security.web.webauthn.api.UserVerificationRequirement;
import org.springframework.security.web.webauthn.management.JdbcPublicKeyCredentialUserEntityRepository;
import org.springframework.security.web.webauthn.management.PublicKeyCredentialUserEntityRepository;
import org.springframework.security.web.webauthn.management.UserCredentialRepository;
import org.springframework.security.web.webauthn.management.WebAuthnRelyingPartyOperations;
import org.springframework.security.web.webauthn.management.Webauthn4JRelyingPartyOperations;

/**
 * What Gamma asks of a passkey.
 *
 * <p>It must be stored on the device, so that nobody has to type who they are, and the device must
 * check that it is its owner, for example with a fingerprint. It then counts as two factors.
 */
@Configuration
class PasskeyConfig {

  @Bean
  PublicKeyCredentialUserEntityRepository passkeyUsers(JdbcOperations jdbc) {
    return new JdbcPublicKeyCredentialUserEntityRepository(jdbc);
  }

  @Bean
  WebAuthnRelyingPartyOperations webAuthnRelyingPartyOperations(
      PublicKeyCredentialUserEntityRepository passkeyUsers,
      UserCredentialRepository passkeys,
      People people,
      @Value("${application.base-url}") String baseUrl) {
    var operations =
        new Webauthn4JRelyingPartyOperations(
            passkeyUsers,
            passkeys,
            PublicKeyCredentialRpEntity.builder()
                .id(URI.create(baseUrl).getHost())
                .name("Gamma")
                .build(),
            Set.of(RpcOriginFilter.originOf(baseUrl)));
    operations.setCustomizeCreationOptions(options -> {
      options.authenticatorSelection(
          AuthenticatorSelectionCriteria.builder()
              .residentKey(ResidentKeyRequirement.REQUIRED)
              .userVerification(UserVerificationRequirement.REQUIRED)
              .build());
      readableUser(passkeyUsers, people).ifPresent(options::user);
    });
    operations.setCustomizeRequestOptions(
        options -> options.userVerification(UserVerificationRequirement.REQUIRED));
    return operations;
  }

  /** Devices show whose passkey it is. By default that would be the id of the account. */
  private static Optional<PublicKeyCredentialUserEntity> readableUser(
      PublicKeyCredentialUserEntityRepository passkeyUsers, People people) {
    var session = SecurityContextHolder.getContext().getAuthentication();
    if (session == null) return Optional.empty();
    var user = passkeyUsers.findByUsername(session.getName());
    if (user == null) return Optional.empty();
    return people
        .find(UserId.valueOf(session.getName()))
        .map(person ->
            ImmutablePublicKeyCredentialUserEntity.builder()
                .id(user.getId())
                .name(person.cid().value())
                .displayName(person.fullName())
                .build());
  }
}
