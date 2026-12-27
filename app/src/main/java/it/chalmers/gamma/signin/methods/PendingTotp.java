package it.chalmers.gamma.signin.methods;

import it.chalmers.gamma.signin.TotpSecret;
import java.io.Serializable;
import java.util.Optional;

record PendingTotp(TotpSecret secret, long usedTimeStep) implements Serializable {

  private static final String ATTRIBUTE =
      "it.chalmers.gamma.adapter.primary.rpc.security.PendingTotp";

  static Optional<PendingTotp> find() {
    return SessionOwned.find(ATTRIBUTE, PendingTotp.class);
  }

  void save() {
    SessionOwned.save(ATTRIBUTE, this);
  }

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
