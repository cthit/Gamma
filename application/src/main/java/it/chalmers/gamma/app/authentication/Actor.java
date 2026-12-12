package it.chalmers.gamma.app.authentication;

import it.chalmers.gamma.app.apikey.domain.ApiKey;
import it.chalmers.gamma.app.client.domain.Client;
import it.chalmers.gamma.app.user.domain.GammaUser;
import it.chalmers.gamma.app.user.domain.UserId;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

public interface Actor {
  interface SignedIn extends Actor {
    GammaUser gammaUser();

    default UserId userId() {
      return gammaUser().id();
    }

    boolean isAdmin();
  }

  interface SigningIn extends Actor {
    GammaUser gammaUser();
  }

  interface Setup extends Actor {
    UUID userId();

    Instant startedAt();

    boolean isExpired();

    Reason setupReason();

    enum Reason {
      NEW_ACCOUNT,
      ADMIN_RECOVERY,
      EMAIL,
      RECOVERY_KEY
    }
  }

  interface Api extends Actor {
    ApiKey get();

    Optional<Client> getClient();
  }

  interface LocalRunner extends Actor {}
}
