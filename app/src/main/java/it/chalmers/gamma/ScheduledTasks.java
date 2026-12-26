package it.chalmers.gamma;

import it.chalmers.gamma.deletion.DataDeletionDigestService;
import it.chalmers.gamma.oauth.Grants;
import it.chalmers.gamma.registration.AccountLinkExpiry;
import it.chalmers.gamma.signin.SessionCleanup;
import java.util.concurrent.TimeUnit;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class ScheduledTasks {

  private final SessionCleanup sessions;
  private final AccountLinkExpiry links;
  private final Grants grants;
  private final DataDeletionDigestService dataDeletionDigestService;

  public ScheduledTasks(
      SessionCleanup sessions,
      AccountLinkExpiry links,
      Grants grants,
      DataDeletionDigestService dataDeletionDigestService) {
    this.sessions = sessions;
    this.links = links;
    this.grants = grants;
    this.dataDeletionDigestService = dataDeletionDigestService;
  }

  @Scheduled(fixedDelay = 1000, scheduler = "sessionCleanupScheduler")
  public void removeDeletedAccountSessions() {
    sessions.drain();
  }

  @Scheduled(timeUnit = TimeUnit.MINUTES, fixedDelay = 1)
  public void clearExpiredAuthorizations() {
    grants.removeExpired();
  }

  @Scheduled(timeUnit = TimeUnit.MINUTES, fixedRate = 15)
  public void clearExpiredAccountLinks() {
    links.expire();
  }

  @Scheduled(
      cron = "${application.data-deletion.digest-cron}",
      zone = "${application.data-deletion.digest-zone}")
  public void sendDataDeletionDigest() {
    dataDeletionDigestService.sendDigest();
  }

  @Scheduled(cron = "0 0 3 * * *", zone = "Europe/Stockholm")
  public void removeOldClearedDataDeletionRequests() {
    dataDeletionDigestService.removeOldClearedRequests();
  }
}
