package it.chalmers.gamma.access;

import it.chalmers.gamma.clients.ApiKey;
import it.chalmers.gamma.clients.Client;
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
