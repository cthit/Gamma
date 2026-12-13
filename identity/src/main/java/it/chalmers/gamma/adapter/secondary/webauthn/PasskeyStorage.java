package it.chalmers.gamma.adapter.secondary.webauthn;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcOperations;
import org.springframework.security.web.webauthn.management.JdbcPublicKeyCredentialUserEntityRepository;
import org.springframework.security.web.webauthn.management.PublicKeyCredentialUserEntityRepository;

@Configuration(proxyBeanMethods = false)
class PasskeyStorage {
  @Bean
  PublicKeyCredentialUserEntityRepository publicKeyCredentialUserEntityRepository(
      JdbcOperations db) {
    return new JdbcPublicKeyCredentialUserEntityRepository(db);
  }
}
