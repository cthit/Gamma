package it.chalmers.gamma.signin;

import it.chalmers.gamma.access.UserId;
import it.chalmers.gamma.platform.db.Db;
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

/**
 * Where Spring Security keeps passkeys.
 *
 * <p>It saves a passkey when it is added and each time it is used. The first goes through {@link
 * PasskeyRegistration}. The second only updates the use of a passkey that still exists, so that one
 * that is removed at the same moment does not come back.
 */
@Repository
class StoredPasskeys implements UserCredentialRepository {

  private final UserCredentialRepository credentials;
  private final Db db;
  private final PasskeyRegistration registration;

  StoredPasskeys(JdbcOperations jdbc, Db db, PasskeyRegistration registration) {
    this.credentials = new JdbcUserCredentialRepository(jdbc);
    this.db = db;
    this.registration = registration;
  }

  @Override
  public void save(CredentialRecord passkey) {
    boolean isNew = Objects.equals(passkey.getCreated(), passkey.getLastUsed());
    if (isNew) add(passkey);
    else updateExistingPasskeyUsage(passkey);
  }

  private void add(CredentialRecord passkey) {
    Passkey.LABEL.require(passkey.getLabel());
    var owner =
        this.db.get(
            "SELECT name FROM user_entities WHERE id = ?",
            row -> UserId.valueOf(row.text("name")),
            passkey.getUserEntityUserId().toBase64UrlString());
    this.registration.register(owner, () -> this.credentials.save(passkey));
  }

  /** A passkey counts its uses. If the count does not go up, someone may have copied it. */
  private void updateExistingPasskeyUsage(CredentialRecord passkey) {
    int updated =
        this.db.update(
            """
            UPDATE user_credentials SET signature_count = ?, last_used = ?
            WHERE credential_id = ? AND user_entity_user_id = ?
              AND (coalesce(signature_count, 0) < ?
                   OR (coalesce(signature_count, 0) = 0 AND ? = 0))
            """,
            passkey.getSignatureCount(),
            passkey.getLastUsed(),
            passkey.getCredentialId().toBase64UrlString(),
            passkey.getUserEntityUserId().toBase64UrlString(),
            passkey.getSignatureCount(),
            passkey.getSignatureCount());
    if (updated == 1) return;
    if (findByCredentialId(passkey.getCredentialId()) == null) {
      throw new IllegalStateException("The passkey has been removed");
    }
    throw new BadCredentialsException("The passkey's signature counter did not increase");
  }

  @Override
  public void delete(Bytes credentialId) {
    this.credentials.delete(credentialId);
  }

  @Override
  public @Nullable CredentialRecord findByCredentialId(Bytes credentialId) {
    return this.credentials.findByCredentialId(credentialId);
  }

  @Override
  public List<CredentialRecord> findByUserId(Bytes userId) {
    return this.credentials.findByUserId(userId);
  }
}
