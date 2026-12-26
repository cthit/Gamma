package it.chalmers.gamma.accounts;

import it.chalmers.gamma.access.UserId;
import it.chalmers.gamma.deletion.DeletionRequests;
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
  private final DeletionRequests deletion;
  private final SessionCleanup sessions;
  private final AccountRevocations revocations;

  AccountRemoval(
      People people,
      DeletionRequests deletion,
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
    this.deletion.recordBeforeAccountDeletion(id);
    this.people.delete(id);
    this.sessions.queueDeletedAccount(id);
    this.revocations.withdrawMail(id);
  }
}
