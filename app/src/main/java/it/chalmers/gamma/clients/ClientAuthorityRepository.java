package it.chalmers.gamma.clients;

import it.chalmers.gamma.access.ClientUid;
import it.chalmers.gamma.access.UserId;
import java.util.List;
import java.util.Optional;

public interface ClientAuthorityRepository {

  void create(ClientUid clientUid, AuthorityName authorityName)
      throws ClientAuthorityAlreadyExistsException;

  void delete(ClientUid clientUid, AuthorityName authorityName)
      throws ClientAuthorityNotFoundException;

  void save(Authority authority, List<UserId> previousUsers)
      throws ClientAuthorityNotFoundRuntimeException, NotCompleteClientAuthorityException;

  Optional<Authority> lock(ClientUid clientUid, AuthorityName authorityName);

  List<AuthorityName> names(ClientUid clientUid);

  List<Authority> getAllByClient(ClientUid clientUid);

  List<AuthorityName> getAllByUser(ClientUid clientUid, UserId userId);

  Optional<Authority> get(ClientUid clientUid, AuthorityName authorityName);

  class ClientAuthorityAlreadyExistsException extends Exception {
    public ClientAuthorityAlreadyExistsException(String value) {
      super("Authority level: " + value + " already exists");
    }
  }

  class ClientAuthorityNotFoundException extends Exception {}

  class ClientAuthorityNotFoundRuntimeException extends RuntimeException {}

  class NotCompleteClientAuthorityException extends RuntimeException {}
}
