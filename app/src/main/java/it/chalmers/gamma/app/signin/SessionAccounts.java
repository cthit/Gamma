package it.chalmers.gamma.app.signin;

import it.chalmers.gamma.app.user.domain.GammaUser;
import it.chalmers.gamma.app.user.domain.SessionState;
import it.chalmers.gamma.app.user.domain.UserId;
import java.util.Optional;

public interface SessionAccounts {
  record Owner(GammaUser user, boolean locked, SessionState sessions) {}

  record Credentials(UserId user, String password, boolean locked, long generation) {
    @Override
    public String toString() {
      return "Credentials[redacted]";
    }
  }

  Optional<Owner> find(UserId user);

  Optional<Credentials> credentials(String identifier);
}
