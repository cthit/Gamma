package it.chalmers.gamma.app.client.domain;

import it.chalmers.gamma.app.apikey.domain.ApiKey;
import it.chalmers.gamma.app.common.Email;
import it.chalmers.gamma.app.user.domain.UserId;
import java.util.List;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Optional;

public interface ClientRepository {

  void create(Client client)
      throws AuthorityNotFoundRuntimeException,
          UserNotFoundRuntimeException,
          SuperGroupNotFoundRuntimeException,
          ClientIdAlreadyExistsRuntimeException;

  void rotateSecret(ClientUid id, ClientSecret secret) throws ClientNotFoundException;

  void delete(ClientUid clientId) throws ClientNotFoundException;

  List<Client> getAll();

  List<Client> getAllUserClients(UserId userId);

  Optional<Client> get(ClientUid clientUid);

  Optional<Client> get(ClientId clientId);

  Optional<Email> getUserOwnerEmail(ClientUid clientUid);

  Map<ClientUid, Email> getUserOwnerEmails();

  boolean isUserOwnerLocked(ClientUid clientUid);

  Optional<Client> lockForAuthorization(ClientUid clientUid);

  Optional<Client> getByApiKey(ApiKey key);

  class ClientNotFoundException extends Exception {}

  class ClientIdAlreadyExistsRuntimeException extends RuntimeException {}

  class AuthorityNotFoundRuntimeException extends RuntimeException {}

  class UserNotFoundRuntimeException extends RuntimeException {}

  class SuperGroupNotFoundRuntimeException extends NoSuchElementException {}
}
