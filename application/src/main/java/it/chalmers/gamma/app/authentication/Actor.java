package it.chalmers.gamma.app.authentication;

import it.chalmers.gamma.app.apikey.domain.ApiKeyId;
import it.chalmers.gamma.app.apikey.domain.ApiKeyType;
import it.chalmers.gamma.app.client.domain.ClientUid;
import it.chalmers.gamma.app.user.domain.UserId;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

public interface Actor {
  interface SignedIn extends Actor {
    UserId userId();

    boolean isAdmin();
  }

  interface SigningIn extends Actor {
    UserId userId();
  }

  interface Setup extends Actor {
    UUID userId();

    Instant startedAt();

    long generation();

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
    ApiKeyId keyId();

    ApiKeyType keyType();

    Optional<ClientUid> clientUid();
  }

  interface LocalRunner extends Actor {}
}
