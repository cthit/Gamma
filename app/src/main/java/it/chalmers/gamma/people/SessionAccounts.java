package it.chalmers.gamma.people;

import it.chalmers.gamma.access.UserId;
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
