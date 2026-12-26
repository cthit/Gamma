package it.chalmers.gamma.registration;

import it.chalmers.gamma.signin.EmailChanges;
import it.chalmers.gamma.signin.PasswordResets;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

/** Tidies up. A mailed link that is too old does not work, whether or not it is removed. */
@Service
public class ExpiredLinks {
  private static final Logger LOGGER = LoggerFactory.getLogger(ExpiredLinks.class);

  private final ActivationLinks activationLinks;
  private final PasswordResets passwordResets;
  private final EmailChanges emailChanges;

  ExpiredLinks(
      ActivationLinks activationLinks, PasswordResets passwordResets, EmailChanges emailChanges) {
    this.activationLinks = activationLinks;
    this.passwordResets = passwordResets;
    this.emailChanges = emailChanges;
  }

  @Scheduled(timeUnit = TimeUnit.MINUTES, fixedRate = 15)
  public void remove() {
    int activations = this.activationLinks.removeExpired();
    int resets = this.passwordResets.removeExpired();
    int changes = this.emailChanges.removeExpired();
    if (activations + resets + changes > 0) {
      LOGGER.info(
          "Removed {} expired activation codes, {} reset tokens and {} email changes",
          activations,
          resets,
          changes);
    }
  }
}
