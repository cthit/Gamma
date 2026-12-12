package it.chalmers.gamma.app.user.allowlist;

import it.chalmers.gamma.app.user.domain.Cid;
import java.util.List;

public interface AllowListRepository {

  void allow(Cid cid) throws AlreadyAllowedException;

  /** Removes a cid from the allow list, unless it has an activation code. */
  void remove(Cid cid) throws NotOnAllowListException, HasActivationCodeException;

  boolean isAllowed(Cid cid);

  List<Cid> getAllowList();

  class AlreadyAllowedException extends Exception {
    public AlreadyAllowedException() {
      super("Cid already allowed");
    }
  }

  class NotOnAllowListException extends RuntimeException {}

  /** The cid has an activation code, which needs the cid to stay allowed. */
  class HasActivationCodeException extends Exception {}
}
