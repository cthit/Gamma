package it.chalmers.gamma.app.authentication;

import it.chalmers.gamma.app.apikey.domain.ApiKeyId;
import it.chalmers.gamma.app.client.domain.ClientUid;
import it.chalmers.gamma.app.user.domain.UserId;

public interface ClientOwnership {
  boolean owns(UserId user, ClientUid client);

  boolean ownsKey(UserId user, ApiKeyId key);

  boolean ownsAny(UserId user);
}
