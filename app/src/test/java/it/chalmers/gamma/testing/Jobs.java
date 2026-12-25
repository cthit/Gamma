package it.chalmers.gamma.testing;

import it.chalmers.gamma.ScheduledTasks;
import it.chalmers.gamma.adapter.secondary.image.ImageRemovalJob;
import org.springframework.context.ApplicationContext;
import org.springframework.test.util.ReflectionTestUtils;

/** The scheduled jobs. In tests they run only when a test says so. */
public final class Jobs {

  private final ApplicationContext gamma;

  Jobs(ApplicationContext gamma) {
    this.gamma = gamma;
  }

  public void deliverMail() {
    ReflectionTestUtils.invokeMethod(this.gamma.getBean("notificationDelivery"), "drain");
  }

  public void forgetExpiredMail() {
    ReflectionTestUtils.invokeMethod(this.gamma.getBean("notificationDelivery"), "expire");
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
    this.gamma.getBean(ImageRemovalJob.class).removeQueuedImages();
  }

  public void queueOrphanedImages() {
    this.gamma.getBean(ImageRemovalJob.class).queueLegacyOrphanImages();
  }
}
