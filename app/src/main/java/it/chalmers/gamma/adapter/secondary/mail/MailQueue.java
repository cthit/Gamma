package it.chalmers.gamma.adapter.secondary.mail;

import it.chalmers.gamma.app.mail.domain.MailPurpose;

interface MailQueue {
  boolean submit(MailPurpose purpose, String email, String subject, String body);

  void cancel(MailPurpose.Challenge challenge);
}
