package it.chalmers.gamma.app.user;

import it.chalmers.gamma.app.user.activation.domain.UserActivationRepository;
import it.chalmers.gamma.app.user.emailchange.domain.EmailChangeRepository;
import it.chalmers.gamma.app.user.passwordreset.domain.PasswordResetRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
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
