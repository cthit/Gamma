package it.chalmers.gamma.adapter.primary.rpc.security;

import it.chalmers.gamma.app.signin.domain.RecoveryKey;
import jakarta.servlet.http.HttpSession;
import java.io.Serializable;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Optional;

record PendingRecoveryKey(RecoveryKey key, Purpose purpose) implements Serializable {

  private static final String ATTRIBUTE =
      "it.chalmers.gamma.adapter.primary.rpc.security.PendingRecoveryKey";

  enum Purpose {
    REPLACE,
    DISABLE_EMAIL_RECOVERY,
    ENABLE_TOTP,
    SIGN_IN_SETUP
  }

  static PendingRecoveryKey start(HttpSession session, Purpose purpose) {
    PendingRecoveryKey pending = new PendingRecoveryKey(RecoveryKey.generate(), purpose);
    session.setAttribute(ATTRIBUTE, new SessionOwned<>(SessionOwned.currentOwner(), pending));
    return pending;
  }

  static Optional<PendingRecoveryKey> get(HttpSession session) {
    return SessionOwned.get(session, ATTRIBUTE, PendingRecoveryKey.class);
  }

  static void clear(HttpSession session) {
    session.removeAttribute(ATTRIBUTE);
  }

  boolean matches(String typed) {
    RecoveryKey candidate = RecoveryKey.parse(typed == null ? "" : typed);
    return MessageDigest.isEqual(
        candidate.value().getBytes(StandardCharsets.UTF_8),
        this.key.value().getBytes(StandardCharsets.UTF_8));
  }
}
