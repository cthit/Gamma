package it.chalmers.gamma.app.user.domain;

import java.util.Optional;

public interface Accounts {
  Optional<GammaUser> get(UserId userId);
}
