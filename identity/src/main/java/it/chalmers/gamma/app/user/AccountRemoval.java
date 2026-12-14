package it.chalmers.gamma.app.user;

import it.chalmers.gamma.app.datadeletion.DataDeletionRecorder;
import it.chalmers.gamma.app.user.domain.UserId;
import it.chalmers.gamma.app.user.domain.UserRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
class AccountRemoval {
  private final UserRepository accounts;
  private final DataDeletionRecorder deletion;
  private final SessionCleanupQueue sessions;
  private final AccountRevocations revocations;

  AccountRemoval(
      UserRepository accounts,
      DataDeletionRecorder deletion,
      SessionCleanupQueue sessions,
      AccountRevocations revocations) {
    this.accounts = accounts;
    this.deletion = deletion;
    this.sessions = sessions;
    this.revocations = revocations;
  }

  @Transactional(propagation = Propagation.MANDATORY)
  public void remove(UserId id) {
    accounts
        .lockForChange(id)
        .ifPresent(account -> {
          deletion.recordAccountDeletion(id);
          accounts.delete(id);
          sessions.enqueue(id);
          revocations.withdrawLinks(id);
        });
  }
}
