package it.chalmers.gamma.mail;

import it.chalmers.gamma.platform.Email;
import java.time.Duration;

public interface MailService {

  void sendChallenge(
      MailPurpose.Challenge challenge,
      String email,
      String subject,
      String body,
      Duration usableFor);

  void cancelChallenge(MailPurpose.Challenge challenge);

  /** At most one a day to each address. False if today's is already sent. */
  boolean enqueueDigest(Email recipient, String subject, String body);

  void sendSecurityNotification(String email, String subject, String body);
}
