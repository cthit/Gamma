package it.chalmers.gamma.app.user.domain;

import it.chalmers.gamma.app.common.Email;
import java.util.Optional;

public interface AccountLookup {
  Optional<UserId> findId(Cid cid);

  Optional<UserId> findId(Email email);
}
