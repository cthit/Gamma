package it.chalmers.gamma.testing;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.util.Base64;
import java.util.UUID;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import org.springframework.jdbc.core.JdbcTemplate;

interface GivenSignIn {

  String TOTP_SECRET = "JBSWY3DPEHPK3PXPJBSWY3DPEHPK3PXP";

  String RECOVERY_KEY = "0123 4567 89AB CDEF GHJK MNPQ RSTV WXYZ".repeat(2);

  JdbcTemplate db();

  default void noPassword(Person person) {
    db().update("UPDATE g_user SET password=NULL WHERE user_id=?", person.uuid());
  }

  default PasskeyDevice passkey(Person person) {
    var device = new PasskeyDevice();
    byte[] handle = person.id().substring(0, 32).getBytes();
    device.belongsTo(handle);
    String entity = Base64.getUrlEncoder().withoutPadding().encodeToString(handle);
    db().update(
            "INSERT INTO user_entities(id,name,display_name) VALUES(?,?,?) ON CONFLICT DO NOTHING",
            entity,
            person.id(),
            person.cid());
    db().update(
            """
            INSERT INTO user_credentials(credential_id,user_entity_user_id,public_key,signature_count,uv_initialized,
              backup_eligible,authenticator_transports,public_key_credential_type,backup_state,
              attestation_object,attestation_client_data_json,created,last_used,label)
            VALUES(?,?,?,0,true,false,'internal','public-key',false,?,?,now(),now(),?)
            """,
            device.credentialId(),
            entity,
            device.publicKey(),
            device.attestationObject(Browser.HOST),
            device.registeredClientData(),
            "Phone of " + person.cid());
    return device;
  }

  default void authenticatorApp(Person person) {
    authenticatorApp(person, TOTP_SECRET);
  }

  default void authenticatorApp(Person person, String secret) {
    db().update(
            """
            INSERT INTO g_user_totp(user_id,secret,last_used_time_step,created_at) VALUES(?,?,0,now())
            ON CONFLICT(user_id) DO UPDATE SET secret=excluded.secret,last_used_time_step=0
            """,
            person.uuid(),
            encryptedTotpSecret(person, secret));
  }

  private String encryptedTotpSecret(Person person, String secret) {
    String purpose = "Gamma TOTP secret v1";
    byte[] nonce = new byte[12];
    try {
      var cipher = Cipher.getInstance("AES/GCM/NoPadding");
      cipher.init(
          Cipher.ENCRYPT_MODE,
          StoredMasterSecret.of(db()).key(purpose, "AES"),
          new GCMParameterSpec(128, nonce));
      cipher.updateAAD((purpose + person.id()).getBytes(StandardCharsets.UTF_8));
      byte[] encrypted = cipher.doFinal(secret.getBytes(StandardCharsets.UTF_8));
      var stored = ByteBuffer.allocate(nonce.length + encrypted.length).put(nonce).put(encrypted);
      return "v1:" + Base64.getEncoder().encodeToString(stored.array());
    } catch (GeneralSecurityException error) {
      throw new IllegalStateException(error);
    }
  }

  default void recoveryKey(Person person) {
    db().update(
            """
            INSERT INTO g_user_recovery_key(user_id,key_hash,created_at,session_generation)
            SELECT user_id,encode(sha256(?::bytea),'hex'),now(),session_generation FROM g_user WHERE user_id=?
            """,
            RECOVERY_KEY.replace(" ", ""),
            person.uuid());
  }

  default String adminRecoveryLink(Person person) {
    return resetLink(person, true);
  }

  default String passwordResetLink(Person person) {
    return resetLink(person, false);
  }

  private String resetLink(Person person, boolean fromAdmin) {
    String token = newToken();
    db().update(
            """
            INSERT INTO g_password_reset(token,user_id,created_at,admin_recovery,session_generation)
            SELECT encode(sha256(?::bytea),'hex'),user_id,now(),?,session_generation FROM g_user WHERE user_id=?
            """,
            token,
            fromAdmin,
            person.uuid());
    return token;
  }

  default String emailChangeLink(Person person, String newEmail) {
    String token = newToken();
    db().update(
            """
            INSERT INTO g_email_change(user_id,new_email,token_hash,created_at)
            VALUES(?,?,encode(sha256(?::bytea),'hex'),now())
            """,
            person.uuid(),
            newEmail,
            token);
    return token;
  }

  default String activationLink(String cid) {
    String token = newToken();
    allowed(cid);
    db().update(
            "INSERT INTO g_user_activation(cid,token,created_at) VALUES(?,encode(sha256(?::bytea),'hex'),now())",
            cid,
            token);
    return token;
  }

  default void allowed(String cid) {
    db().update("INSERT INTO g_allow_list(cid,created_at) VALUES(?,now())", cid);
  }

  private static String newToken() {
    return "token" + UUID.randomUUID().toString().replace("-", "");
  }
}
