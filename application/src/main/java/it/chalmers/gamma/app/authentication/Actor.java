package it.chalmers.gamma.app.authentication;

import it.chalmers.gamma.app.apikey.domain.ApiKeyId;
import it.chalmers.gamma.app.apikey.domain.ApiKeyScope;
import it.chalmers.gamma.app.client.domain.ClientUid;
import it.chalmers.gamma.app.user.domain.UserId;
import java.time.Instant;
import java.util.Optional;
import java.util.Set;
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

    Set<ApiKeyScope> scopes();

    Optional<ClientUid> clientUid();

    default boolean hasScope(ApiKeyScope required) {
      return ApiKeyScope.grants(scopes(), required);
    }

    default boolean hasAllScopes(ApiKeyScope... required) {
      return ApiKeyScope.grantsAll(scopes(), required);
    }
  }

  interface LocalRunner extends Actor {}
}
