package it.chalmers.gamma.app.user.activation.domain;

import it.chalmers.gamma.app.user.domain.Cid;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

public interface UserActivationRepository {

  Optional<UserActivationToken> createActivationToken(Cid cid);

  List<UserActivation> getAll();

  boolean isTokenValid(UserActivationToken token);

  Optional<Instant> expiresAt(UserActivationToken token);

  Cid useToken(UserActivationToken token);

  void removeActivation(Cid cid) throws CidNotActivatedException;

  int removeInvalidActivationCodes();

  class TokenNotActivatedRuntimeException extends RuntimeException {}

  class CidNotActivatedException extends RuntimeException {}
}
