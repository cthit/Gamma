package it.chalmers.gamma.accounts;

import it.chalmers.gamma.access.UserId;
import it.chalmers.gamma.deletion.DataDeletionRecorder;
import it.chalmers.gamma.people.People;
import it.chalmers.gamma.signin.AccountRevocations;
import it.chalmers.gamma.signin.SessionCleanup;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Deletes an account and what must not outlive it. Who may do it is decided before. */
@Service
class AccountRemoval {
  private final People people;
  private final DataDeletionRecorder deletion;
  private final SessionCleanup sessions;
  private final AccountRevocations revocations;

  AccountRemoval(
      People people,
      DataDeletionRecorder deletion,
      SessionCleanup sessions,
      AccountRevocations revocations) {
    this.people = people;
    this.deletion = deletion;
    this.sessions = sessions;
    this.revocations = revocations;
  }

  /** Does nothing if someone else already deleted it. */
  @Transactional(propagation = Propagation.MANDATORY)
  void remove(UserId id) {
    if (this.people.lock(id).isEmpty()) return;
    // The clients to notify are found through approvals that go with the account.
    this.deletion.recordAccountDeletion(id);
    this.people.delete(id);
    this.sessions.queue(id);
    this.revocations.withdrawLinks(id);
  }
}
