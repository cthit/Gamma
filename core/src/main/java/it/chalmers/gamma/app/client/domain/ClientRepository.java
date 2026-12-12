package it.chalmers.gamma.app.client.domain;

import it.chalmers.gamma.app.apikey.domain.ApiKeyId;
import it.chalmers.gamma.app.apikey.domain.ApiKeyToken;
import it.chalmers.gamma.app.common.Email;
import it.chalmers.gamma.app.user.domain.UserId;
import java.util.List;
import java.util.Optional;

public interface ClientRepository {

  void create(Client client)
      throws AuthorityNotFoundRuntimeException,
          UserNotFoundRuntimeException,
          ClientIdAlreadyExistsRuntimeException;

  void rotateSecret(ClientUid id, ClientSecret secret);

  void delete(ClientUid clientId) throws ClientNotFoundException;

  List<Client> getAll();

  List<Client> getAllUserClients(UserId userId);

  Optional<Client> get(ClientUid clientUid);

  Optional<Client> get(ClientId clientId);

  List<Client> getAllByIds(List<ClientUid> ids);

  Optional<Email> getUserOwnerEmail(ClientUid clientUid);

  boolean isUserOwnerLocked(ClientUid clientUid);

  /** Holds a shared row lock until issuance commits, excluding concurrent client deletion. */
  boolean lockForAuthorization(ClientUid clientUid);

  Optional<Client> getByApiKey(ApiKeyToken apiKeyToken);

  Optional<Client> getByApiKey(ApiKeyId apiKeyId);

  class ClientNotFoundException extends Exception {}

  class ClientIdAlreadyExistsRuntimeException extends RuntimeException {}

  class AuthorityNotFoundRuntimeException extends RuntimeException {}

  class UserNotFoundRuntimeException extends RuntimeException {}
}
