package it.chalmers.gamma.signin.methods;

import it.chalmers.gamma.access.UserId;
import it.chalmers.gamma.people.AdminRepository;
import it.chalmers.gamma.signin.CredentialRepository;
import it.chalmers.gamma.signin.RecoveryKeyRepository;
import it.chalmers.gamma.signin.RecoverySettings;
import it.chalmers.gamma.signin.SignInChanged;
import it.chalmers.gamma.signin.TotpRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PasskeyReplacesPassword {

  private static final Logger LOGGER = LoggerFactory.getLogger(PasskeyReplacesPassword.class);

  private final CredentialRepository credentials;
  private final RecoverySettings recoverySettings;
  private final AdminRepository adminRepository;
  private final TotpRepository totpRepository;
  private final RecoveryKeyRepository recoveryKeyRepository;
  private final ApplicationEventPublisher events;

  public PasskeyReplacesPassword(
      CredentialRepository credentials,
      RecoverySettings recoverySettings,
      AdminRepository adminRepository,
      TotpRepository totpRepository,
      RecoveryKeyRepository recoveryKeyRepository,
      ApplicationEventPublisher events) {
    this.credentials = credentials;
    this.recoverySettings = recoverySettings;
    this.adminRepository = adminRepository;
    this.totpRepository = totpRepository;
    this.recoveryKeyRepository = recoveryKeyRepository;
    this.events = events;
  }

  @Transactional(propagation = org.springframework.transaction.annotation.Propagation.MANDATORY)
  public void passkeyAdded(UserId userId) {
    if (this.credentials.hasPassword(userId)) {
      this.credentials.removePassword(userId);
      LOGGER.info("User {} added a passkey, which replaced their password", userId.value());
    }

    this.totpRepository.delete(userId);
    if (adminRepository.isAdmin(userId) || recoverySettings.isEmailRecoveryEnabled(userId)) {
      this.recoveryKeyRepository.delete(userId);
    }
    this.events.publishEvent(new SignInChanged(userId, "A passkey was added to your account."));
  }
}
