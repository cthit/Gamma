package it.chalmers.gamma.testing;

import it.chalmers.gamma.ScheduledTasks;
import it.chalmers.gamma.images.ImageRemovalJob;
import it.chalmers.gamma.mail.Mail;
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
    this.gamma.getBean(ScheduledTasks.class).removeDeletedAccountSessions();
  }

  public void removeExpiredGrants() {
    this.gamma.getBean(ScheduledTasks.class).clearExpiredAuthorizations();
  }

  public void removeExpiredLinks() {
    this.gamma.getBean(ScheduledTasks.class).clearExpiredAccountLinks();
  }

  public void sendDataDeletionDigest() {
    this.gamma.getBean(ScheduledTasks.class).sendDataDeletionDigest();
  }

  public void removeOldDataDeletionRequests() {
    this.gamma.getBean(ScheduledTasks.class).removeOldClearedDataDeletionRequests();
  }

  public void removeQueuedImages() {
    this.gamma.getBean(ImageRemovalJob.class).removeQueued();
  }

  public void queueOrphanedImages() {
    this.gamma.getBean(ImageRemovalJob.class).queueOrphans();
  }
}
