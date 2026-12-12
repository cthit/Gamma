package it.chalmers.gamma.app.mail.domain;

public interface MailService {

  void sendChallenge(MailPurpose.Challenge challenge, String email, String subject, String body);

  void cancelChallenge(MailPurpose.Challenge challenge);

  void sendSecurityNotification(String email, String subject, String body);

  boolean sendSystemMail(String email, String subject, String body);
}
