package it.chalmers.gamma.testing;

import it.chalmers.gamma.deletion.DeletionMail;
import it.chalmers.gamma.deletion.DeletionRequests;
import it.chalmers.gamma.images.ImageRemovalJob;
import it.chalmers.gamma.mail.Mail;
import it.chalmers.gamma.oauth.AuthorizationExpiry;
import it.chalmers.gamma.registration.AccountLinkExpiry;
import it.chalmers.gamma.signin.SessionCleanup;
import org.springframework.context.ApplicationContext;

/** The scheduled jobs. In tests they run only when a test says so. */
public final class Jobs {

  private final ApplicationContext gamma;

  Jobs(ApplicationContext gamma) {
    this.gamma = gamma;
  }

  public void deliverMail() {
    this.gamma.getBean(Mail.class).deliverWaiting();
  }

  public void forgetExpiredMail() {
    this.gamma.getBean(Mail.class).removeExpired();
  }

  public void removeSessionsOfDeletedAccounts() {
    this.gamma.getBean(SessionCleanup.class).drain();
  }

  public void removeExpiredGrants() {
    this.gamma.getBean(AuthorizationExpiry.class).expire();
  }

  public void removeExpiredLinks() {
    this.gamma.getBean(AccountLinkExpiry.class).expire();
  }

  public void sendDataDeletionDigest() {
    this.gamma.getBean(DeletionMail.class).send();
  }

  public void removeOldDataDeletionRequests() {
    this.gamma.getBean(DeletionRequests.class).removeOldCleared();
  }

  public void removeQueuedImages() {
    this.gamma.getBean(ImageRemovalJob.class).removeQueued();
  }

  public void queueOrphanedImages() {
    this.gamma.getBean(ImageRemovalJob.class).queueOrphans();
  }
}
