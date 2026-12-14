package it.chalmers.gamma;

import it.chalmers.gamma.app.datadeletion.DataDeletionDigestService;
import it.chalmers.gamma.app.oauth2.AuthorizationExpiry;
import it.chalmers.gamma.app.user.AccountLinkExpiry;
import it.chalmers.gamma.app.user.SessionCleanup;
import java.util.concurrent.TimeUnit;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Component
public class ScheduledTasks {

  private final SessionCleanup sessions;
  private final AccountLinkExpiry links;
  private final AuthorizationExpiry authorizations;
  private final DataDeletionDigestService dataDeletionDigestService;

  public ScheduledTasks(
      SessionCleanup sessions,
      AccountLinkExpiry links,
      AuthorizationExpiry authorizations,
      DataDeletionDigestService dataDeletionDigestService) {
    this.sessions = sessions;
    this.links = links;
    this.authorizations = authorizations;
    this.dataDeletionDigestService = dataDeletionDigestService;
  }

  @Scheduled(fixedDelay = 1000, scheduler = "sessionCleanupScheduler")
  public void removeDeletedAccountSessions() {
    sessions.drain();
  }

  @Scheduled(timeUnit = TimeUnit.MINUTES, fixedDelay = 1)
  public void clearExpiredAuthorizations() {
    authorizations.expire();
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
