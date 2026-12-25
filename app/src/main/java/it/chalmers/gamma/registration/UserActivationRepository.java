package it.chalmers.gamma.registration;

import it.chalmers.gamma.people.Cid;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface UserActivationRepository {

  Optional<UserActivationToken> createActivationToken(Cid cid);

  List<UserActivation> getAll();

  Optional<Instant> validUntil(UserActivationToken token);

  default boolean isTokenValid(UserActivationToken token) {
    return validUntil(token).isPresent();
  }

  Optional<Cid> hold(UserActivationToken token);

  Optional<Cid> useToken(UserActivationToken token);

  void removeActivation(Cid cid) throws CidNotActivatedException;

  int removeInvalidActivationCodes();

  class TokenNotActivatedRuntimeException extends RuntimeException {}

  class CidNotActivatedException extends RuntimeException {}
}
