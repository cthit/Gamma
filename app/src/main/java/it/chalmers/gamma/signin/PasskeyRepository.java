package it.chalmers.gamma.signin;

import it.chalmers.gamma.access.UserId;
import java.util.List;

public interface PasskeyRepository {

  List<Passkey> getAll(UserId userId);

  boolean hasAny(UserId userId);

  boolean delete(UserId userId, String credentialId);

  void deleteAll(UserId userId);
}
