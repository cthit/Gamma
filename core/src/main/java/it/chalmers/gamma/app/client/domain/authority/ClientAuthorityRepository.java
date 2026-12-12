package it.chalmers.gamma.app.client.domain.authority;

import it.chalmers.gamma.app.client.domain.ClientUid;
import it.chalmers.gamma.app.user.domain.UserId;
import java.util.List;
import java.util.Optional;

public interface ClientAuthorityRepository {

  void create(ClientUid clientUid, AuthorityName authorityName)
      throws ClientAuthorityAlreadyExistsException;

  void delete(ClientUid clientUid, AuthorityName authorityName)
      throws ClientAuthorityNotFoundException;

  void save(Authority authority)
      throws ClientAuthorityNotFoundRuntimeException, NotCompleteClientAuthorityException;

  /** Waits for other changes of who has an authority, until the transaction ends. */
  void lockChanges();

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

  /**
   * Can be avoided if you check that supergroups and users actually exists. It happens when linking
   * an authority level with one of the above, and it is not found in database.
   */
  class NotCompleteClientAuthorityException extends RuntimeException {}
}
