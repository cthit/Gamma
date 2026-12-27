package it.chalmers.gamma.platform.db;

import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

public enum Lock {
  ADMINS(7102463),
  GDPR_TRAINED(7102464),
  CLIENT_CASCADES(7102469),
  SUPER_GROUPS(7102466),
  POSTS(7102468),
  MAIL(7102467);

  enum Mode {
    SHARED,
    EXCLUSIVE
  }

  private final int number;

  Lock(int number) {
    this.number = number;
  }

  int number() {
    return this.number;
  }

  private record Held(Lock lock, Mode mode) implements TransactionSynchronization {}

  void registerInOrder(Mode requested) {
    if (!TransactionSynchronizationManager.isActualTransactionActive()) {
      throw new IllegalStateException("Taking " + this + " requires a transaction");
    }
    var held = TransactionSynchronizationManager.getSynchronizations();
    var next = new Held(this, requested);
    if (held.contains(next) || held.contains(new Held(this, Mode.EXCLUSIVE))) return;
    for (var registration : held) {
      if (!(registration instanceof Held(var previous, _))) continue;
      if (previous == this) {
        throw new IllegalStateException("Cannot upgrade a shared lock on " + this);
      }
      if (previous.compareTo(this) > 0) {
        throw new IllegalStateException("Take " + this + " before " + previous);
      }
    }
    TransactionSynchronizationManager.registerSynchronization(next);
  }
}
