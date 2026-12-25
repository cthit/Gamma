package it.chalmers.gamma.signin;

import static it.chalmers.gamma.access.AccessGuard.isAdmin;

import it.chalmers.gamma.access.AccessGuard;
import it.chalmers.gamma.access.UserId;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;

@Service
public class SignInSettings {
  @FunctionalInterface
  public interface Queries {
    Details get(UserId user);
  }

  public record Details(
      boolean hasPassword,
      List<Passkey> passkeys,
      boolean totpEnabled,
      boolean emailRecovery,
      boolean recoveryEmailUnverified,
      Instant recoveryKeyCreatedAt,
      boolean isAdmin) {
    public Details {
      passkeys = List.copyOf(passkeys);
    }

    public boolean hasRecoveryKey() {
      return recoveryKeyCreatedAt != null;
    }
  }

  private final AccessGuard access;
  private final Queries queries;

  public SignInSettings(AccessGuard access, Queries queries) {
    this.access = access;
    this.queries = queries;
  }

  public Details mine() {
    return queries.get(access.requireUser().userId());
  }

  public Details forUser(UUID id) {
    access.require(isAdmin());
    return queries.get(new UserId(id));
  }
}
