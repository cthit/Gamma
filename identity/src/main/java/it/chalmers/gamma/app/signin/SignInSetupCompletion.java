package it.chalmers.gamma.app.signin;

import it.chalmers.gamma.app.authentication.Actor;
import it.chalmers.gamma.app.signin.domain.Passkey;
import it.chalmers.gamma.app.signin.domain.PasskeyRepository;
import it.chalmers.gamma.app.user.domain.UserId;
import it.chalmers.gamma.app.user.domain.UserRepository;
import org.springframework.stereotype.Service;

@Service
public class SignInSetupCompletion {

  private final UserRepository userRepository;
  private final PasskeyRepository passkeyRepository;

  public SignInSetupCompletion(UserRepository userRepository, PasskeyRepository passkeyRepository) {
    this.userRepository = userRepository;
    this.passkeyRepository = passkeyRepository;
  }

  public boolean isDone(Actor.Setup setup) {
    UserId userId = new UserId(setup.userId());
    return this.userRepository.hasPassword(userId) || addedPasskey(setup);
  }

  private boolean addedPasskey(Actor.Setup setup) {
    return this.passkeyRepository.getAll(new UserId(setup.userId())).stream()
        .map(Passkey::created)
        .anyMatch(created -> created != null && !created.isBefore(setup.startedAt()));
  }
}
