package it.chalmers.gamma.signin.methods;

import it.chalmers.gamma.signin.TotpSecret;
import java.io.Serializable;
import java.util.Optional;

/**
 * An authenticator app that is being set up.
 *
 * @param usedTimeStep of the code that showed that the app works, or -1 until there is one
 */
record PendingTotp(TotpSecret secret, long usedTimeStep) implements Serializable {

  private static final String ATTRIBUTE =
      "it.chalmers.gamma.adapter.primary.rpc.security.PendingTotp";

  static Optional<PendingTotp> find() {
    return SessionOwned.find(ATTRIBUTE, PendingTotp.class);
  }

  void save() {
    SessionOwned.save(ATTRIBUTE, this);
  }

  /** Also forgets the recovery key that would have been saved with the app. */
  static void remove() {
    SessionOwned.remove(ATTRIBUTE);
    PendingRecoveryKey.find()
        .filter(key -> key.purpose() == PendingRecoveryKey.Purpose.ENABLE_TOTP)
        .ifPresent(key -> PendingRecoveryKey.remove());
  }

  boolean isConfirmed() {
    return this.usedTimeStep >= 0;
  }
}
