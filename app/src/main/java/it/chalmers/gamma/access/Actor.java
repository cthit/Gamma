package it.chalmers.gamma.access;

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
