package it.chalmers.gamma.signin.methods;

import it.chalmers.gamma.signin.RecoveryKey;
import java.io.Serializable;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Optional;

/**
 * A new recovery key that someone is asked to write down.
 *
 * <p>It is saved for the account, and what it is for is done, once they have typed it back.
 */
record PendingRecoveryKey(RecoveryKey key, Purpose purpose) implements Serializable {

  enum Purpose {
    REPLACE,
    DISABLE_EMAIL_RECOVERY,
    ENABLE_TOTP,
    SIGN_IN_SETUP
  }

  private static final String ATTRIBUTE =
      "it.chalmers.gamma.adapter.primary.rpc.security.PendingRecoveryKey";

  static void start(Purpose purpose) {
    SessionOwned.save(ATTRIBUTE, new PendingRecoveryKey(RecoveryKey.generate(), purpose));
  }

  static Optional<PendingRecoveryKey> find() {
    return SessionOwned.find(ATTRIBUTE, PendingRecoveryKey.class);
  }

  static void remove() {
    SessionOwned.remove(ATTRIBUTE);
  }

  boolean matches(String typed) {
    return MessageDigest.isEqual(
        RecoveryKey.parse(typed).value().getBytes(StandardCharsets.UTF_8),
        this.key.value().getBytes(StandardCharsets.UTF_8));
  }
}
