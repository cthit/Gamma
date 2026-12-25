package it.chalmers.gamma.signin;

import it.chalmers.gamma.access.UserId;
import java.util.Optional;

public interface TotpRepository {

  Optional<Totp> get(UserId userId);

  boolean isEnabled(UserId userId);

  void save(UserId userId, TotpSecret secret, long usedTimeStep);

  boolean useTimeStep(UserId userId, TotpSecret secret, long timeStep);

  void delete(UserId userId);
}
