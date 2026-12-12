package it.chalmers.gamma.security.authentication;

import it.chalmers.gamma.app.apikey.domain.ApiKey;
import it.chalmers.gamma.app.apikey.domain.ApiKeyId;
import it.chalmers.gamma.app.apikey.domain.ApiKeyType;
import it.chalmers.gamma.app.authentication.Actor;
import it.chalmers.gamma.app.client.domain.Client;
import it.chalmers.gamma.app.client.domain.ClientUid;
import java.util.Optional;

public non-sealed interface ApiAuthentication extends GammaAuthentication, Actor.Api {
  ApiKey get();

  Optional<Client> getClient();

  @Override
  default ApiKeyId keyId() {
    return get().id();
  }

  @Override
  default ApiKeyType keyType() {
    return get().keyType();
  }

  @Override
  default Optional<ClientUid> clientUid() {
    return getClient().map(Client::clientUid);
  }
}
