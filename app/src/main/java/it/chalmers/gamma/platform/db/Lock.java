package it.chalmers.gamma.platform.db;

import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;

public enum Lock {
  ADMINS(7102463),
  GDPR_TRAINED(7102464),
  SUPER_GROUPS(7102466),
  POSTS(7102468),
  ACCOUNT_AND_CLIENT_DELETION(7102469),
  MAIL(7102467);

  private final int number;

  Lock(int number) {
    this.number = number;
  }

  int number() {
    return this.number;
  }

  private record Held(Lock lock) implements TransactionSynchronization {}

  void registerInOrder() {
    if (!TransactionSynchronizationManager.isActualTransactionActive()) {
      throw new IllegalStateException("Taking " + this + " requires a transaction");
    }
    var held = TransactionSynchronizationManager.getSynchronizations();
    var next = new Held(this);
    if (held.contains(next)) return;
    for (var registration : held) {
      if (registration instanceof Held(var previous) && previous.compareTo(this) > 0) {
        throw new IllegalStateException("Take " + this + " before " + previous);
      }
    }
    TransactionSynchronizationManager.registerSynchronization(next);
  }
}
