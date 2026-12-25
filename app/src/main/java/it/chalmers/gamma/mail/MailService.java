package it.chalmers.gamma.mail;

import java.time.Duration;

public interface MailService {

  void sendChallenge(
      MailPurpose.Challenge challenge,
      String email,
      String subject,
      String body,
      Duration usableFor);

  void cancelChallenge(MailPurpose.Challenge challenge);

  void sendSecurityNotification(String email, String subject, String body);
}
