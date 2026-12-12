package it.chalmers.gamma.adapter.secondary.mail;

import java.time.Duration;

interface MailQueue {
  enum Kind {
    CODE(Duration.ofMinutes(10)),
    LINK(Duration.ofMinutes(10)),
    ALERT(Duration.ofDays(1)),
    DIGEST(Duration.ofDays(1));
    final Duration lifetime;

    Kind(Duration lifetime) {
      this.lifetime = lifetime;
    }
  }

  boolean submit(Kind kind, String email, String subject, String body);
}
