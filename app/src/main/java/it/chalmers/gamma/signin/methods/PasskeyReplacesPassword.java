package it.chalmers.gamma.signin.methods;

import it.chalmers.gamma.access.UserId;
import it.chalmers.gamma.people.Admins;
import it.chalmers.gamma.signin.Credentials;
import it.chalmers.gamma.signin.RecoveryKeyRepository;
import it.chalmers.gamma.signin.SignInNotices;
import it.chalmers.gamma.signin.TotpRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PasskeyReplacesPassword {

  private static final Logger LOGGER = LoggerFactory.getLogger(PasskeyReplacesPassword.class);

  private final Credentials credentials;
  private final Credentials recoverySettings;
  private final Admins adminRepository;
  private final TotpRepository totpRepository;
  private final RecoveryKeyRepository recoveryKeyRepository;
  private final SignInNotices notices;

  public PasskeyReplacesPassword(
      Credentials credentials,
      Credentials recoverySettings,
      Admins adminRepository,
      TotpRepository totpRepository,
      RecoveryKeyRepository recoveryKeyRepository,
      SignInNotices notices) {
    this.credentials = credentials;
    this.recoverySettings = recoverySettings;
    this.adminRepository = adminRepository;
    this.totpRepository = totpRepository;
    this.recoveryKeyRepository = recoveryKeyRepository;
    this.notices = notices;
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
    this.notices.changed(userId, "A passkey was added to your account.");
  }
}
