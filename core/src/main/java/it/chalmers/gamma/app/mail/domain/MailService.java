package it.chalmers.gamma.app.mail.domain;

public interface MailService {

  void sendMail(String email, String subject, String body);

  void sendSecurityNotification(String email, String subject, String body);

  void sendCode(String email, String subject, String body);

  boolean sendSystemMail(String email, String subject, String body);
}
