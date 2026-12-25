package it.chalmers.gamma.people;

import it.chalmers.gamma.access.UserId;
import it.chalmers.gamma.platform.Email;
import java.util.Optional;

public interface AccountLookup {
  Optional<UserId> findId(Cid cid);

  Optional<UserId> findId(Email email);
}
