package it.chalmers.gamma.adapter.secondary.webauthn;

import it.chalmers.gamma.app.signin.PasskeyRegistration;
import it.chalmers.gamma.app.signin.domain.PasskeyLabel;
import it.chalmers.gamma.app.user.domain.UserId;
import java.sql.Timestamp;
import java.util.List;
import java.util.Objects;
import org.jspecify.annotations.Nullable;
import org.springframework.jdbc.core.JdbcOperations;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.web.webauthn.api.Bytes;
import org.springframework.security.web.webauthn.api.CredentialRecord;
import org.springframework.security.web.webauthn.management.JdbcUserCredentialRepository;
import org.springframework.security.web.webauthn.management.UserCredentialRepository;
import org.springframework.stereotype.Repository;

@Repository
public class PasskeyCredentialRepository implements UserCredentialRepository {

  private static final String UPDATE_USAGE_SQL =
      "UPDATE user_credentials SET signature_count = ?, last_used = ?"
          + " WHERE credential_id = ? AND user_entity_user_id = ? AND (COALESCE(signature_count, 0) < ?"
          + " OR (COALESCE(signature_count, 0) = 0 AND ? = 0))";

  private final JdbcUserCredentialRepository delegate;
  private final JdbcOperations jdbcOperations;
  private final PasskeyRegistration registration;

  public PasskeyCredentialRepository(
      JdbcOperations jdbcOperations, PasskeyRegistration registration) {
    this.delegate = new JdbcUserCredentialRepository(jdbcOperations);
    this.jdbcOperations = jdbcOperations;
    this.registration = registration;
  }

  @Override
  public void save(CredentialRecord record) {
    if (Objects.equals(record.getCreated(), record.getLastUsed())) {
      if (!PasskeyLabel.isValid(record.getLabel())) {
        throw new IllegalArgumentException("Invalid passkey label");
      }
      var owner =
          jdbcOperations.queryForObject(
              "SELECT name FROM user_entities WHERE id=?",
              String.class,
              record.getUserEntityUserId().toBase64UrlString());
      registration.register(UserId.valueOf(owner), () -> this.delegate.save(record));
      return;
    }

    int updated =
        this.jdbcOperations.update(
            UPDATE_USAGE_SQL,
            record.getSignatureCount(),
            Timestamp.from(record.getLastUsed()),
            record.getCredentialId().toBase64UrlString(),
            record.getUserEntityUserId().toBase64UrlString(),
            record.getSignatureCount(),
            record.getSignatureCount());
    if (updated == 0) {
      if (this.delegate.findByCredentialId(record.getCredentialId()) == null) {
        throw new IllegalStateException("The passkey has been removed");
      }
      throw new BadCredentialsException("The passkey's signature counter did not increase");
    }
  }

  @Override
  public void delete(Bytes credentialId) {
    this.delegate.delete(credentialId);
  }

  @Override
  public @Nullable CredentialRecord findByCredentialId(Bytes credentialId) {
    return this.delegate.findByCredentialId(credentialId);
  }

  @Override
  public List<CredentialRecord> findByUserId(Bytes userId) {
    return this.delegate.findByUserId(userId);
  }
}
