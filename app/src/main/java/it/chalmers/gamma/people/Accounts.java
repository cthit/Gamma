package it.chalmers.gamma.people;

import it.chalmers.gamma.access.UserId;
import java.util.Optional;

public interface Accounts {
  Optional<GammaUser> get(UserId userId);
}
