package it.chalmers.gamma.security.signin;

import it.chalmers.gamma.app.signin.PasskeyReplacesPassword;
import it.chalmers.gamma.app.signin.SignInSetupRecoveryKey;
import it.chalmers.gamma.app.user.domain.UserId;
import it.chalmers.gamma.app.user.domain.UserRepository;
import java.util.UUID;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PasskeyRegistrationGuard {

  private final UserRepository userRepository;
  private final SignInAuthorizationManagers signInAuthorizationManagers;
  private final PasskeyReplacesPassword passkeyReplacesPassword;
  private final SignInSetupRecoveryKey setupRecoveryKey;

  public PasskeyRegistrationGuard(
      UserRepository userRepository,
      SignInAuthorizationManagers signInAuthorizationManagers,
      PasskeyReplacesPassword passkeyReplacesPassword,
      SignInSetupRecoveryKey setupRecoveryKey) {
    this.userRepository = userRepository;
    this.signInAuthorizationManagers = signInAuthorizationManagers;
    this.passkeyReplacesPassword = passkeyReplacesPassword;
    this.setupRecoveryKey = setupRecoveryKey;
  }

  @Transactional
  public void register(Runnable save) {
    Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
    if (authentication == null || !authentication.isAuthenticated()) {
      throw new IllegalStateException("Only signed in users add passkeys");
    }

    UserId userId = new UserId(UUID.fromString(authentication.getName()));
    this.userRepository.lockSignInMethods(userId);
    if (!this.signInAuthorizationManagers.mayAddPasskeyNow(authentication)) {
      throw new IllegalStateException("Not allowed to add a passkey");
    }

    save.run();
    this.passkeyReplacesPassword.passkeyAdded(userId);
    if (authentication instanceof SignInSetupAuthenticationToken setup) {
      this.setupRecoveryKey.retireUsedKey(setup.getPrincipal());
    }
  }
}
