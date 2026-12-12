package it.chalmers.gamma.adapter.secondary.mail;

import it.chalmers.gamma.app.mail.domain.MailPurpose.Challenge;
import it.chalmers.gamma.app.mail.domain.MailPurpose.Notice;
import it.chalmers.gamma.app.mail.domain.MailService;
import it.chalmers.gamma.app.throttling.ThrottlingService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

@Service
public class GotifyMailService implements MailService {

  private static final Logger LOGGER = LoggerFactory.getLogger(GotifyMailService.class);
  private final MailQueue queue;
  private final ThrottlingService throttlingService;

  public GotifyMailService(MailQueue queue, ThrottlingService throttlingService) {
    this.queue = queue;
    this.throttlingService = throttlingService;
  }

  @Override
  public void sendChallenge(Challenge challenge, String email, String subject, String body) {
    boolean allowed =
        switch (challenge.flow()) {
          case REGISTRATION, SIGN_IN -> true;
          case EMAIL_CHANGE, ACTIVATION, PASSWORD_RESET -> canSendLink();
        };
    if (allowed) this.queue.submit(challenge, email, subject, body);
    else this.queue.cancel(challenge);
  }

  @Override
  public void cancelChallenge(Challenge challenge) {
    this.queue.cancel(challenge);
  }

  private boolean canSendLink() {
    String clientIp = clientIp();
    if (clientIp == null) {
      LOGGER.error("Client IP is unexpectedly null.");
      return false;
    }
    if (!this.throttlingService.canProceed("email:" + clientIp, 5)) {
      LOGGER.warn(
          "Client with IP: {} has exceeded the limit of number of emails that can be sent per day.",
          clientIp);
      return false;
    }
    return true;
  }

  @Override
  public boolean sendSystemMail(String email, String subject, String body) {
    return this.queue.submit(Notice.DAILY_DIGEST, email, subject, body);
  }

  @Override
  public void sendSecurityNotification(String email, String subject, String body) {
    this.queue.submit(Notice.SECURITY, email, subject, body);
  }

  private static String clientIp() {
    return RequestContextHolder.getRequestAttributes()
            instanceof ServletRequestAttributes attributes
        ? attributes.getRequest().getRemoteAddr()
        : null;
  }
}
