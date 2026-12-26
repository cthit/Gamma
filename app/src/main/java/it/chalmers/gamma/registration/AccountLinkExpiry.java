package it.chalmers.gamma.registration;

import it.chalmers.gamma.signin.EmailChangeRepository;
import it.chalmers.gamma.signin.PasswordResetRepository;
import java.util.concurrent.TimeUnit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

@Service
public class AccountLinkExpiry {
  private static final Logger LOGGER = LoggerFactory.getLogger(AccountLinkExpiry.class);

  private final UserActivationRepository activations;
  private final PasswordResetRepository resets;
  private final EmailChangeRepository changes;

  public AccountLinkExpiry(
      UserActivationRepository activations,
      PasswordResetRepository resets,
      EmailChangeRepository changes) {
    this.activations = activations;
    this.resets = resets;
    this.changes = changes;
  }

  @Scheduled(timeUnit = TimeUnit.MINUTES, fixedRate = 15)
  public void expire() {
    int activationCount = activations.removeInvalidActivationCodes();
    int resetCount = resets.removeInvalidPasswordResetTokens();
    int changeCount = changes.removeExpired();
    if (activationCount + resetCount + changeCount > 0) {
      LOGGER.info(
          "Removed {} expired activation codes, {} reset tokens and {} email changes",
          activationCount,
          resetCount,
          changeCount);
    }
  }
}
