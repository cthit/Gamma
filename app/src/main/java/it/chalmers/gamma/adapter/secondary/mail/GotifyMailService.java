package it.chalmers.gamma.adapter.secondary.mail;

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
  public void sendMail(String email, String subject, String body) {
    String clientIp = clientIp();
    if (clientIp == null) {
      LOGGER.error("Client IP is unexpectedly null.");
      return;
    }
    if (!this.throttlingService.canProceed("email:" + clientIp, 5)) {
      LOGGER.warn(
          "Client with IP: {} has exceeded the limit of number of emails that can be sent per day.",
          clientIp);
      return;
    }

    this.queue.submit(MailQueue.Kind.LINK, email, subject, body);
  }

  @Override
  public void sendCode(String email, String subject, String body) {
    this.queue.submit(MailQueue.Kind.CODE, email, subject, body);
  }

  @Override
  public boolean sendSystemMail(String email, String subject, String body) {
    return this.queue.submit(MailQueue.Kind.DIGEST, email, subject, body);
  }

  @Override
  public void sendSecurityNotification(String email, String subject, String body) {
    this.queue.submit(MailQueue.Kind.ALERT, email, subject, body);
  }

  private static String clientIp() {
    // Read the address from the request rather than the authentication details, since signed in
    // users get their details replaced with a UserAuthentication by UpdateUserPrincipalFilter.
    return RequestContextHolder.getRequestAttributes()
            instanceof ServletRequestAttributes attributes
        ? attributes.getRequest().getRemoteAddr()
        : null;
  }
}
